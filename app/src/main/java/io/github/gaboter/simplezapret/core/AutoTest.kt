package io.github.gaboter.simplezapret.core

import java.net.InetAddress
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable

@Serializable
data class Score(val ok: Int = 0, val total: Int = 0) {
    val rate: Double get() = if (total == 0) 0.0 else ok.toDouble() / total
    operator fun plus(o: Score) = Score(ok + o.ok, total + o.total)
}

/** Итог автотеста: оценка каждой стратегии по каждому сервису и выбранные пары. */
@Serializable
data class TestReport(
    val time: Long,
    val scores: Map<String, Map<String, Score>>,
    val picks: Map<String, Pick>,
) {
    @Serializable
    /** Стратегии сервиса от лучшей к запасным. */
    data class Pick(val order: List<String>) {
        constructor(vararg ids: String) : this(ids.toList())
        val main: String get() = order.first()
    }

    fun total(recipe: String): Score = scores[recipe].orEmpty().values.fold(Score()) { a, b -> a + b }
}

data class Progress(val done: Int, val total: Int, val title: String, val final: Boolean)

/**
 * Подбор стратегии. Сначала быстрый круг по всем, потом лучшие для каждого сервиса проверяются ещё четырежды:
 * один удачный проход бывает случайным, а нужна стратегия, которая работает всегда.
 *
 * @param withProxy запускает ByeDPI со стратегией, отдаёт порт и останавливает после блока
 * @param check одна проверка сайта через порт
 */
class AutoTest(
    private val recipes: List<Recipe>,
    private val services: List<Service>,
    private val resolve: suspend (String) -> List<InetAddress>,
    private val withProxy: suspend (Recipe, suspend (Int) -> Unit) -> Unit,
    private val check: suspend (Target, InetAddress, Int, String?) -> Code,
    private val clock: () -> Long = System::currentTimeMillis,
    private val parallel: Int = 4,
    /** Версии TLS для двух проверок каждого сайта. */
    private val versions: List<String> = listOf(Probe.TLS13, Probe.TLS12),
) {
    suspend fun run(onUpdate: (Progress, Map<String, Map<String, Score>>) -> Unit): TestReport = coroutineScope {
        val all = listOf(Recipes.NONE) + recipes
        val ips = services.flatMap { it.targets }.map { it.host }.distinct()
            .map { h -> async { h to resolve(h) } }.awaitAll().toMap()
        if (ips.values.all { it.isEmpty() }) throw NoNetwork()

        val scores = HashMap<String, MutableMap<String, Score>>()
        val lock = Any()
        var done = 0
        var total = all.size + services.size * FINALISTS * EXTRA_ROUNDS
        val gate = Semaphore(parallel)

        suspend fun round(r: Recipe, list: List<Service>, turn: Int, final: Boolean) = gate.withPermit {
            ensureActive()
            val got = measure(r, list, ips, turn)
            val snapshot = synchronized(lock) {
                val m = scores.getOrPut(r.id) { mutableMapOf() }
                got.forEach { (s, score) -> m[s] = (m[s] ?: Score()) + score }
                done++
                scores.mapValues { it.value.toMap() }
            }
            onUpdate(Progress(done, total, r.title, final), snapshot)
        }

        all.map { r -> async { round(r, services, 0, false) } }.awaitAll()

        // финал: у каждого сервиса свои лучшие, общие проверяются одним запуском
        val finals = services.flatMap { s -> top(all, scores, s.id, FINALISTS).map { it to s } }
            .groupBy({ it.first }, { it.second })
        total = done + finals.size * EXTRA_ROUNDS
        for (turn in 1..EXTRA_ROUNDS) {
            finals.map { (r, list) -> async { round(r, list, turn, true) } }.awaitAll()
        }

        val picks = services.mapNotNull { s ->
            // только среди финалистов: у остальных был один круг, и высокий процент там бывает случайным
            val best = top(all.filter { s in finals[it].orEmpty() }, scores, s.id, 3)
            val rate = { r: Recipe -> scores[r.id]!![s.id]!!.rate }
            // слабая запасная только отнимала бы попытки
            best.filter { rate(it) >= rate(best.first()) / 2 }.takeIf { it.isNotEmpty() }
                ?.let { list -> s.id to TestReport.Pick(list.map { it.id }) }
        }.toMap()
        TestReport(clock(), scores.mapValues { it.value.toMap() }, picks)
    }

    private suspend fun measure(
        r: Recipe, list: List<Service>, ips: Map<String, List<InetAddress>>, turn: Int,
    ): Map<String, Score> {
        val result = HashMap<String, Score>()
        withProxy(r) { port ->
            coroutineScope {
                val jobs = list.flatMap { s ->
                    s.targets.flatMap { t ->
                        val addresses = ips[t.host].orEmpty()
                        if (addresses.isEmpty()) emptyList()
                        // каждый круг берёт следующий адрес сайта: провайдер режет их по-разному
                        else versions.mapIndexed { i, tls ->
                            async { s.id to check(t, addresses[(turn * versions.size + i) % addresses.size], port, tls) }
                        }
                    }
                }
                for ((id, code) in jobs.awaitAll()) if (!code.neutral) {
                    result[id] = (result[id] ?: Score()) + Score(if (code == Code.OK) 1 else 0, 1)
                }
            }
        }
        return result
    }

    class NoNetwork : Exception("Нет интернета или не отвечает DNS")

    companion object {
        const val FINALISTS = 5
        const val EXTRA_ROUNDS = 4

        /**
         * Лучшие для сервиса. Прошедшие больше проверок впереди: 12 из 12 надёжнее, чем 4 из 4.
         * Стратегии, которые не открыли ничего, не годятся.
         */
        fun top(all: List<Recipe>, scores: Map<String, Map<String, Score>>, service: String, n: Int): List<Recipe> =
            all.filter { (scores[it.id]?.get(service)?.ok ?: 0) > 0 }
                .sortedWith(compareByDescending<Recipe> { scores[it.id]!![service]!!.rate }
                    .thenByDescending { scores[it.id]!![service]!!.total })
                .take(n)
    }
}
