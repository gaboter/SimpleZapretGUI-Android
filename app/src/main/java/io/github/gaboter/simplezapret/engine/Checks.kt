package io.github.gaboter.simplezapret.engine

import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.core.Target
import io.github.gaboter.simplezapret.data.Journal
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

/** Проверка одной стратегии: со страницы стратегии или своей строки. */
data class Trial(val id: String, val running: Boolean, val scores: Map<String, Score> = emptyMap(), val error: String? = null)

/** Все проверки сайтов: подбор, детектор, доступность на главной. Идут мимо туннеля. */
class Checks(private val app: App) {
    // проверки ждут сеть, а не процессор, поэтому потоков много
    private val io = Executors.newCachedThreadPool { Thread(it, "check").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val probe = Probe()
    // в подборе тысячи проверок, и медленный ответ там тоже неудача
    private val quick = Probe(3000)
    // цепочке нужно время перебрать запасные стратегии
    private val patient = Probe(8000)

    private val detectState = MutableStateFlow<List<Detection>>(emptyList())
    val detections: StateFlow<List<Detection>> = detectState
    private var detectJob: Job? = null

    /** Сервис → открывается ли. null — ещё не проверяли или проверка идёт. */
    private val healthState = MutableStateFlow<Map<String, Boolean?>>(emptyMap())
    val health: StateFlow<Map<String, Boolean?>> = healthState
    private var healthJob: Job? = null

    private val versions = if (Probe.hasTls13) listOf(Probe.TLS13, Probe.TLS12) else listOf(Probe.TLS12, Probe.TLS12)
    private val resolve: suspend (String) -> List<InetAddress> = { withContext(io) { app.resolver.all(it) } }
    private fun check(p: Probe): suspend (Target, InetAddress, Int, String?) -> Code = { t, ip, port, tls ->
        withContext(io) { p.https(t.host, ip, port, tls, if (t.heavy) Probe.PAGE else 0) }
    }

    private val trialState = MutableStateFlow<Trial?>(null)
    val trial: StateFlow<Trial?> = trialState
    private var trialJob: Job? = null

    /** Четыре круга одной стратегией по всем включённым сервисам. */
    fun tryRecipe(r: Recipe) {
        trialJob?.cancel()
        trialState.value = Trial(r.id, true)
        trialJob = app.scope.launch {
            val network = Bypass.network(app)
            val s = app.settings.value
            val services = Services.enabled(s.disabledServices, s.mySites)
            try {
                val ips = addresses(services, resolve)
                val meter = Meter(::withProxy, check(quick), ips)
                val list = cases(services, versions)
                var tried = Tried(r)
                repeat(4) { tried += meter.run(r, list, it) }
                val sum = tried.byService
                if (r.id != Recipes.CUSTOM_ID) app.settings.update { it.checked(network, r.id, sum) }
                trialState.value = Trial(r.id, false, sum)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trialState.value = Trial(r.id, false, error = e.message ?: "Не удалось проверить")
            }
        }
    }

    fun search(services: List<Service>, ready: List<Recipe>, previous: Map<String, List<Recipe>>, minutes: Int, saved: List<Tried>, spent: Long,
               onSave: (List<Tried>, Long) -> Unit) =
        Search(services, ready, previous, minutes, versions, resolve, ::withProxy, check(quick), check(patient),
            { withContext(io) { probe.tcpOpen(it) } }, saved, spent, onSave)

    private suspend fun withProxy(recipe: Recipe, block: suspend (Int) -> Unit) {
        val port = ProxyProcess.freePort()
        val p = withContext(io) { ProxyProcess.start(app, port, CommandLine.single(port, recipe)) }
        try {
            block(port)
        } finally {
            withContext(NonCancellable + io) { p.stop() }
        }
    }

    // ------------------------------------------------------------ детектор
    private val speedLock = Any()
    private var control: Pair<Long, Double?>? = null

    fun detect(hosts: List<String>) {
        detectJob?.cancel()
        detectState.value = hosts.map { Detection(it) }
        detectJob = app.scope.launch {
            val gate = Semaphore(4)
            hosts.map { h ->
                async {
                    gate.acquire()
                    try {
                        val d = try {
                            withContext(io) { Detector(net).detect(h) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Detection(h, Kind.UNKNOWN)
                        }
                        put(d)
                        if (d.kind?.bypass == true) put(d.copy(withBypass = opensWithBypass(h)))
                    } finally {
                        gate.release()
                    }
                }
            }.awaitAll()
        }
    }

    fun stopDetect() {
        detectJob?.cancel()
        detectState.update { list -> list.filter { it.kind != null }.map { it.copy(stopped = it.withBypass == null) } }
    }

    private fun put(d: Detection) = detectState.update { list -> list.map { if (it.host == d.host) d else it } }

    /** Пробует сайт через стратегии, которые победили в подборе. */
    private suspend fun opensWithBypass(host: String): Boolean {
        val ips = withContext(io) { app.resolver.best(host) }
        if (ips.isEmpty()) return false
        val best = Launcher.choices(app.settings.value, Bypass.network(app)).flatMap { it.order }
        for (r in (best + Launcher.DEFAULT).distinct().take(4)) {
            var ok = false
            withProxy(r) { port -> ok = withContext(io) { probe.https(host, ips.first(), port, body = Probe.PAGE) } == Code.OK }
            if (ok) return true
        }
        return false
    }

    private val net = object : Detector.Net {
        override fun systemIps(host: String) = app.resolver.systemIps(host)
        override fun dohIps(host: String) = app.resolver.ips(host)
        override fun tcpOpen(ip: InetAddress) = probe.tcpOpen(ip)
        override fun https(host: String, ip: InetAddress, body: Int) = probe.https(host, ip, null, body = body)
        override fun httpRedirect(host: String, ip: InetAddress) = probe.httpRedirect(host, ip)

        // замеры по одному: параллельные делили бы канал и врали
        override fun speed(host: String, ip: InetAddress) = synchronized(speedLock) { probe.speed(host, ip) }
        override fun controlRate(): Double? = synchronized(speedLock) {
            control?.takeIf { System.nanoTime() - it.first < 120_000_000_000L }?.let { return it.second }
            val ip = app.resolver.best(CONTROL).firstOrNull()
            val rate = ip?.let { probe.speed(CONTROL, it, "/__down?bytes=400000") }?.takeIf { it.bytes >= 20 * 1024 }?.rate
            control = System.nanoTime() to rate
            rate
        }
    }

    // ------------------------------------------------------------ доступность
    /** Открываются ли сервисы так, как их сейчас видят приложения: с обходом, если он включён. */
    fun checkHealth() {
        healthJob?.cancel()
        val s = app.settings.value
        val services = listOf(Services.discord, Services.youtube).filter { it.id !in s.disabledServices }
        healthState.value = services.associate { it.id to null }
        healthJob = app.scope.launch {
            val on = Bypass.state.value is BypassState.On
            suspend fun all(port: Int?) = coroutineScope {
                services.map { service ->
                    async {
                        val t = service.targets.first()
                        val ok = withContext(io) {
                            app.resolver.best(t.host).take(2).any { probe.https(t.host, it, port, body = Probe.PAGE) == Code.OK }
                        }
                        healthState.update { it + (service.id to ok) }
                    }
                }.awaitAll()
            }
            if (!on) {
                all(null)
            } else {
                val port = ProxyProcess.freePort()
                val p = withContext(io) {
                    ProxyProcess.start(app, port, Launcher.command(s, Bypass.network(app), port, app.filesDir))
                }
                try { all(port) } finally { withContext(NonCancellable + io) { p.stop() } }
            }
        }
    }

    private companion object { const val CONTROL = "speed.cloudflare.com" }
}
