package io.github.gaboter.simplezapret.engine

import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.core.AutoTest
import io.github.gaboter.simplezapret.core.Builder
import io.github.gaboter.simplezapret.core.Meter
import io.github.gaboter.simplezapret.core.Code
import io.github.gaboter.simplezapret.core.CommandLine
import io.github.gaboter.simplezapret.core.Detection
import io.github.gaboter.simplezapret.core.Detector
import io.github.gaboter.simplezapret.core.Kind
import io.github.gaboter.simplezapret.core.Probe
import io.github.gaboter.simplezapret.core.Progress
import io.github.gaboter.simplezapret.core.Recipe
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.Score
import io.github.gaboter.simplezapret.core.Service
import io.github.gaboter.simplezapret.core.Services
import io.github.gaboter.simplezapret.core.Stage
import io.github.gaboter.simplezapret.core.Target
import io.github.gaboter.simplezapret.core.TestReport
import io.github.gaboter.simplezapret.core.addresses
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.data.Settings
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

data class TestRun(
    val running: Boolean = false,
    val progress: Progress? = null,
    val scores: Map<String, Map<String, Score>> = emptyMap(),
    val error: String? = null,
    /** Остановлен человеком: лучшие из проверенных можно включить. */
    val stopped: Boolean = false,
    /** Закончен, итог ещё не закрыли. */
    val finished: Boolean = false,
    /** Какие сервисы проверяли. */
    val services: Set<String> = emptySet(),
)

/** Проверка одной стратегии: со страницы стратегии или своей строки. */
data class Trial(val id: String, val running: Boolean, val scores: Map<String, Score> = emptyMap(), val error: String? = null)

/** Все проверки сайтов: автотест, детектор, доступность на главной. Идут мимо туннеля. */
class Checks(private val app: App) {
    // проверки ждут сеть, а не процессор, поэтому потоков много
    private val io = Executors.newCachedThreadPool { Thread(it, "check").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val probe = Probe()
    // в автотесте сотни проверок, и медленный ответ там тоже неудача
    private val quick = Probe(3000)

    private val testState = MutableStateFlow(TestRun())
    val test: StateFlow<TestRun> = testState
    private var testJob: Job? = null

    private val detectState = MutableStateFlow<List<Detection>>(emptyList())
    val detections: StateFlow<List<Detection>> = detectState
    private var detectJob: Job? = null

    /** Сервис → открывается ли. null — ещё не проверяли или проверка идёт. */
    private val healthState = MutableStateFlow<Map<String, Boolean?>>(emptyMap())
    val health: StateFlow<Map<String, Boolean?>> = healthState
    private var healthJob: Job? = null

    private val versions = if (Probe.hasTls13) listOf(Probe.TLS13, Probe.TLS12) else listOf(Probe.TLS12, Probe.TLS12)
    private val resolve: suspend (String) -> List<InetAddress> = { withContext(io) { app.resolver.all(it) } }
    private val check: suspend (Target, InetAddress, Int, String?) -> Code = { t, ip, port, tls ->
        withContext(io) { quick.https(t.host, ip, port, tls, if (t.heavy) Probe.PAGE else 0) }
    }

    fun startTest(ids: Set<String>) {
        if (testJob?.isActive == true || app.builds.busy) return
        testState.value = TestRun(running = true, services = ids)
        testJob = app.scope.launch {
            val network = Bypass.network(app)
            val s = app.settings.value
            Journal.add("Автотест начат, ${network.title}")
            try {
                val report = AutoTest(
                    recipes = Recipes.ALL + s.mine.filter { it.network == network }.map { it.recipe },
                    services = Services.enabled(s.disabledServices, s.mySites).filter { it.id in ids },
                    resolve = resolve, withProxy = ::withProxy, check = check, versions = versions,
                ).run { p, scores -> testState.value = TestRun(true, p, scores, services = ids) }
                keep(network, report)
                testState.value = TestRun(scores = report.scores, finished = true, services = ids)
                Journal.add("Автотест готов: " + report.picks.entries.joinToString { (id, p) -> "$id — ${p.order.joinToString()}" })
            } catch (e: CancellationException) {
                testState.update { TestRun(progress = it.progress, scores = it.scores, stopped = it.scores.isNotEmpty(), services = ids) }
                Journal.add("Автотест остановлен")
                throw e
            } catch (e: Exception) {
                testState.value = TestRun(error = e.message ?: "Автотест не удался")
                Journal.add("Автотест не удался: ${e.message}")
                if (e !is AutoTest.NoNetwork) app.reports.record("Автотест не удался", e)
            }
        }
    }

    fun stopTest() { testJob?.cancel() }

    /** Человек закрыл итог. */
    fun closeTest() { if (testJob?.isActive != true) testState.value = TestRun() }

    private fun keep(network: Network, report: TestReport) {
        // ничего не помогло: прежняя стратегия остаётся
        app.settings.update {
            it.copy(reports = it.reports + (network to report.over(it.reports[network])), strategy = if (report.picks.isEmpty()) it.strategy else Settings.AUTO)
        }
        if (report.picks.isNotEmpty()) Bypass.reload(app)
    }

    /** Автотест остановили, но лучшие из проверенных уже лучше, чем ничего. */
    fun enableBest() {
        val run = testState.value
        val s = app.settings.value
        val services = Services.enabled(s.disabledServices, s.mySites).filter { it.id in run.services }
        val tested = (listOf(Recipes.NONE) + Recipes.ALL + s.mine.map { it.recipe }).filter { it.id in run.scores }
        keep(Bypass.network(app), TestReport(System.currentTimeMillis(), run.scores, AutoTest.pick(services, run.scores) { tested }))
        closeTest()
    }

    private val trialState = MutableStateFlow<Trial?>(null)
    val trial: StateFlow<Trial?> = trialState
    private var trialJob: Job? = null

    /** Два круга одной стратегией по всем включённым сервисам. */
    fun tryRecipe(r: Recipe) {
        trialJob?.cancel()
        trialState.value = Trial(r.id, true)
        trialJob = app.scope.launch {
            val network = Bypass.network(app)
            val s = app.settings.value
            val services = Services.enabled(s.disabledServices, s.mySites)
            try {
                val ips = addresses(services, resolve)
                val meter = Meter(::withProxy, check, versions)
                val sum = HashMap<String, Score>()
                for (turn in 0..1) meter.services(r, services, ips, turn).forEach { (id, x) -> sum.merge(id, x, Score::plus) }
                if (r.id != Recipes.CUSTOM_ID) app.settings.update { it.checked(network, r.id, sum) }
                trialState.value = Trial(r.id, false, sum)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trialState.value = Trial(r.id, false, error = e.message ?: "Не удалось проверить")
            }
        }
    }

    /** Автоподбор с теми же замерами, что и автотест. */
    fun builder(services: List<Service>, previous: Map<String, Recipe>, known: Set<List<String>>, saved: Map<String, Map<String, Score>>,
                onSave: (Stage, String, Map<String, Score>) -> Unit) =
        Builder(services, previous, known, resolve, ::withProxy, check, { withContext(io) { probe.tcpOpen(it) } }, versions, saved, onSave)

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

    /** Пробует сайт через стратегии, которые победили в автотесте. */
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
