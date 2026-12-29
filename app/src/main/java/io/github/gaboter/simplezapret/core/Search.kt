package io.github.gaboter.simplezapret.core

import java.net.InetAddress
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable

/** Замеры одной стратегии по случаям. */
@Serializable
data class Tried(val recipe: Recipe, val rounds: Int = 0, val cases: Map<String, Score> = emptyMap(), val ms: Long = 0) {
    operator fun plus(g: Got) = copy(rounds = rounds + 1, ms = ms + g.ms,
        cases = cases + g.scores.mapValues { (k, v) -> (cases[k] ?: Score()) + v })

    fun score(service: String): Score = cases.filterKeys { it.startsWith("$service|") }.values.sum()
    val byService: Map<String, Score> get() = cases.entries.groupBy({ it.key.substringBefore('|') }, { it.value }).mapValues { it.value.sum() }

    /** Надёжность, а при равной надёжности скорость. */
    fun worth(service: String): Double = score(service).sure - .03 * minOf(1.0, ms.toDouble() / maxOf(1, cases.values.sumOf { it.ok }) / 1500)

    /** Осторожная оценка одного случая: одна удача ещё не 100%. */
    fun hope(case: String): Double = (cases[case] ?: Score()).let { (it.ok + .3) / (it.total + .6) }
}

enum class Stage { READY, SEARCH, COMPARE }

data class Found(val recipe: Recipe, val score: Score)

data class SearchProgress(
    val stage: Stage = Stage.READY,
    val tried: Int = 0,
    val seconds: Int = 0,
    /** Доля этапа или отведённого времени, null — конца не видно. */
    val part: Float? = 0f,
    /** Сервис → лучшая на сейчас. */
    val best: Map<String, Found> = emptyMap(),
    /** Сайты, для которых решения пока нет. */
    val hard: List<String> = emptyList(),
)

@Serializable
data class FoundItem(
    val service: String, val title: String, val before: Score = Score(), val after: Score = Score(),
    /** Основная и запасные. Пусто — ничего не помогло. */
    val order: List<Recipe> = emptyList(),
    val better: Boolean = false,
    /** То же для одной основной, без запасных: чем она чаще срабатывает сразу, тем быстрее открываются сайты. */
    val firstBefore: Score = Score(), val firstAfter: Score = Score(),
) {
    /** Что изменилось. С запасными обе часто открывают всё, тогда разница видна по первой попытке. */
    val change: String get() = when {
        after.percent > before.percent -> "было ${before.percent}%, стало ${after.percent}%"
        firstAfter.percent > firstBefore.percent -> "с первого раза ${firstAfter.percent}% вместо ${firstBefore.percent}%"
        else -> "открывает быстрее"
    }
}

/** dead — адреса, которые не отвечают совсем: обход им не поможет. */
@Serializable
data class SearchResult(val items: List<FoundItem>, val dead: List<String>, val tried: Int, val measured: List<Tried>)

/**
 * Ищет лучшие стратегии. Проверяет готовые, потом собирает новые: скрещивает удачные, меняет в них по одной части
 * и придумывает с нуля. Новые сначала пробует там, где пока ничего не помогло, поэтому тратит время на нерешённое.
 * Удачные перепроверяются снова и снова: один хороший проход бывает случайным.
 *
 * У сервиса в итоге цепочка: основная стратегия и запасные, которые закрывают её промахи.
 *
 * @param previous цепочки, которые работают сейчас: с ними сравнивается итог
 * @param minutes сколько искать; 0 — пока не найдётся стратегия на 100%
 * @param check быстрая проверка для перебора
 * @param patient проверка целой цепочки, она успевает перебрать запасные
 */
class Search(
    private val services: List<Service>,
    private val ready: List<Recipe>,
    private val previous: Map<String, List<Recipe>>,
    private val minutes: Int,
    private val versions: List<String>,
    private val resolve: suspend (String) -> List<InetAddress>,
    private val withProxy: suspend (Recipe, suspend (Int) -> Unit) -> Unit,
    private val check: suspend (Target, InetAddress, Int, String?) -> Code,
    private val patient: suspend (Target, InetAddress, Int, String?) -> Code,
    private val reachable: suspend (InetAddress) -> Boolean,
    saved: List<Tried> = emptyList(),
    private val spent: Long = 0,
    private val onSave: (List<Tried>, Long) -> Unit = { _, _ -> },
    private val random: Random = Random.Default,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val gate = Semaphore(5)
    private val lock = Any()
    private val tried = LinkedHashMap<String, Tried>().apply { saved.forEach { put(Genes.of(it.recipe.args).key, it) } }
    private val seen = tried.keys.toMutableSet()
    private val fixed = (ready + previous.values.flatten() + Recipes.NONE).map { Genes.of(it.args).key }.toSet()
    private var count = saved.size
    private var all = emptyList<Case>()
    private var state = SearchProgress()
    private val start = clock()
    @Volatile private var enough = false
    private lateinit var meter: Meter
    private lateinit var report: (SearchProgress) -> Unit

    /** Хватит искать: сравнить найденное с прежним и закончить. */
    fun finish() { enough = true }

    private val elapsed get() = spent + clock() - start
    private val over get() = enough || minutes > 0 && elapsed >= minutes * 60_000L

    suspend fun run(onUpdate: (SearchProgress) -> Unit): SearchResult = coroutineScope {
        report = onUpdate
        val ips = addresses(services, resolve)
        meter = Meter(withProxy, check, ips)
        all = cases(services, versions).filter { ips[it.target.host].orEmpty().isNotEmpty() }

        // без обхода: что открывается само и что не отвечает совсем
        while ((get(Recipes.NONE)?.rounds ?: 0) < 2) measure(Recipes.NONE)
        val dead = all.groupBy { it.target.host }.filter { (_, list) -> list.all { (get(Recipes.NONE)!!.cases[it.key]?.ok ?: 0) == 0 } }.keys
            .map { h -> async { h to ips[h]!!.take(3).any { reachable(it) } } }.awaitAll().filterNot { it.second }.map { it.first }
        all = all.filter { it.target.host !in dead }

        if (all.isNotEmpty()) { readyOnes(); evolve() }
        update { it.copy(stage = Stage.COMPARE, part = 0f, hard = emptyList()) }
        SearchResult(compare(ips), dead, count, synchronized(lock) { tried.values.toList() })
    }

    // ------------------------------------------------------------ готовые
    private suspend fun readyOnes() = coroutineScope {
        val list = (previous.values.flatten() + ready).distinctBy { key(it) }.filter { get(it) == null }
        var done = 0
        list.map { r -> async { if (!enough) { measure(r); val n = synchronized(lock) { ++done }; update { it.copy(part = n.toFloat() / list.size) } } } }.awaitAll()
        save()
    }

    // ------------------------------------------------------------ новые
    private suspend fun evolve() {
        while (!over) {
            val work = services.filter { s -> all.any { it.service == s.id } && !solved(s.id) }
            if (work.isEmpty()) return
            val hard = work.associate { it.id to unsolved(it.id) }
            update { p -> p.copy(stage = Stage.SEARCH, hard = hard.values.flatten().map { it.target.host }.distinct(),
                part = if (minutes > 0) (elapsed / (minutes * 60_000f)).coerceAtMost(1f) else null) }
            val again = work.flatMap { promising(it.id, hard[it.id]!!) }.distinct()
            coroutineScope {
                val a = again.map { r -> async { measure(r) } }
                val b = fresh(work, hard).map { r -> async { probe(r, work, hard) } }
                a.awaitAll(); b.awaitAll()
            }
            save()
        }
    }

    /** Кого перепроверить: лучшие с поправкой на то, как мало о них известно, и те, кто открыл трудный случай. */
    private fun promising(s: String, hard: List<Case>): List<Recipe> = synchronized(lock) {
        val young = tried.values.filter { it.rounds < ROUNDS && it.score(s).ok > 0 }
        val top = young.sortedByDescending { t -> t.score(s).let { it.rate + sqrt(.15 / it.total) } }.take(3)
        val special = hard.flatMap { c -> young.filter { (it.cases[c.key]?.ok ?: 0) > 0 }.sortedByDescending { it.hope(c.key) }.take(2) }.take(4)
        // кто ещё ни разу не ошибся и дальше всех прошёл, доводится до конца: иначе его вечно оттесняли бы новички
        val clean = young.filter { t -> t.score(s).let { it.ok == it.total } }.sortedByDescending { it.rounds }.take(4)
        // лидеры, чтобы первое место опиралось на много проверок
        val leaders = young.sortedByDescending { it.worth(s) }.take(4)
        (clean + leaders + top + special).map { it.recipe }.distinct()
    }

    private fun fresh(work: List<Service>, hard: Map<String, List<Case>>): List<Recipe> = synchronized(lock) {
        val parents =
            work.flatMap { s ->
                tried.values.filter { it.score(s.id).ok > 0 && it.recipe != Recipes.NONE }.sortedByDescending { it.worth(s.id) }.take(8) +
                    hard[s.id]!!.flatMap { c -> tried.values.filter { (it.cases[c.key]?.ok ?: 0) > 0 && it.recipe != Recipes.NONE }.sortedByDescending { it.hope(c.key) }.take(4) }
            }.map { Genes.of(it.recipe.args) }.filter { it.cuts.isNotEmpty() }
        buildList {
            var guard = 0
            // пока много непроверенных удач, новые только отнимали бы у них время
            val waiting = work.sumOf { s -> tried.values.count { it.rounds < 3 && it.score(s.id).let { x -> x.ok > 0 && x.ok == x.total } } }
            val size = if (waiting > BATCH) BATCH / 4 else BATCH
            while (this.size < size && guard++ < BATCH * 20) {
                val g = when {
                    parents.isEmpty() || random.nextInt(3) == 0 -> Genes.random(random)
                    random.nextBoolean() -> parents.random(random).cross(parents.random(random), random)
                    else -> parents.random(random).mutate(random)
                }
                if (seen.add(g.key)) add(recipe(g.args))
            }
        }
    }

    /** Новую сначала пробуем на трудном. Не лучше того, что есть, — дальше не тратим время. */
    private suspend fun probe(r: Recipe, work: List<Service>, hard: Map<String, List<Case>>) {
        if (over) return
        val list = work.flatMap { s -> hard[s.id]!!.ifEmpty { all.filter { it.service == s.id }.shuffled(random).take(3) }.take(5) }
        val got = take(r, list, count) ?: return
        synchronized(lock) { count++ }
        val sum = got.scores.values.sum()
        val usual = list.map { c -> elite(c.service).let { e -> e.sumOf { it.hope(c.key) } / maxOf(1, e.size) } }.average()
        if (sum.ok > 0 && sum.rate >= usual) measure(r, false) else update { it }
    }

    private fun elite(s: String): List<Tried> = synchronized(lock) { tried.values.sortedByDescending { it.worth(s) }.take(5) }

    /** Случаи, на которых ошибаются даже лучшие и запасные им не помогают. */
    private fun unsolved(s: String): List<Case> {
        val own = chain(s)
        val top = elite(s)
        return all.filter { c -> c.service == s && miss(own, c.key) > .1 && top.map { it.cases[c.key] ?: Score() }.sum().rate < .8 }
            .sortedByDescending { miss(own, it.key) }
    }

    // ------------------------------------------------------------ цепочка
    private fun miss(chain: List<Tried>, case: String) = chain.fold(1.0) { p, t -> p * (1 - t.hope(case)) }

    private fun covered(s: String, chain: List<Tried>): Double =
        all.filter { it.service == s }.map { 1 - miss(chain, it.key) }.average().let { if (it.isNaN()) 1.0 else it }

    /** Нашлась та, что открыла всё и ни разу не ошиблась. */
    private fun solved(s: String): Boolean = synchronized(lock) { tried.values.any { perfect(it, s) } }

    private fun perfect(t: Tried, s: String) = t.rounds >= PROOF && t.score(s).let { it.total > 0 && it.ok == it.total }

    /** Основная — самая надёжная. Запасные — те, что лучше других закрывают её промахи. */
    private fun chain(s: String): List<Tried> = synchronized(lock) {
        val some = tried.values.filter { it.score(s).ok > 0 }
        val known = some.filter { it.rounds >= 3 }.ifEmpty { some }
        val main = (known.filter { perfect(it, s) }.ifEmpty { known }).maxByOrNull { it.worth(s) } ?: return emptyList()
        val list = mutableListOf(main)
        while (list.size < CHAIN) {
            // без обхода запасной не бывает: повтор того же самого ничего не даст
            val next = known.filter { it !in list && it.recipe != Recipes.NONE }.maxByOrNull { covered(s, list + it) + it.worth(s) * .05 } ?: break
            list += next
        }
        list
    }

    // ------------------------------------------------------------ сравнение
    private suspend fun compare(ips: Map<String, List<InetAddress>>): List<FoundItem> = coroutineScope {
        val whole = Meter(withProxy, patient, ips)
        val pairs = services.map { s -> Triple(s, previous[s.id].orEmpty().ifEmpty { listOf(Recipes.NONE) }, chain(s.id).map { it.recipe }) }
        val before = HashMap<String, Score>()
        val after = HashMap<String, Score>()
        for (turn in 0 until COMPARE) {
            // обе в одно и то же время: провайдер в разные минуты режет по-разному
            pairs.map { (s, old, new) ->
                val list = all.filter { it.service == s.id }
                val a = async { gate.withPermit { attempt { whole.run(loop(old), list, turn) } } }
                val b = async { if (new.isEmpty() || same(old, new)) null else gate.withPermit { attempt { whole.run(loop(new), list, turn) } } }
                Triple(s.id, a, b)
            }.forEach { (id, a, b) ->
                a.await()?.let { before.merge(id, it.scores.values.sum(), Score::plus) }
                b.await()?.let { after.merge(id, it.scores.values.sum(), Score::plus) }
            }
            update { it.copy(part = (turn + 1f) / COMPARE) }
        }
        pairs.map { (s, old, new) ->
            val o = before[s.id] ?: Score()
            val n = after[s.id] ?: Score()
            val was = get(old.first())
            val now = new.firstOrNull()?.let { get(it) }
            val better = n.ok > 0 && wins(o, n, was?.worth(s.id) ?: 0.0, now?.worth(s.id) ?: 0.0)
            val firstWas = was?.score(s.id) ?: Score()
            FoundItem(s.id, s.title, o, if (better) n else o, if (better) new else old.takeIf { o.ok > 0 }.orEmpty(), better,
                firstWas, if (better) now!!.score(s.id) else firstWas)
        }
    }

    private fun same(a: List<Recipe>, b: List<Recipe>) = a.map { key(it) } == b.map { key(it) }

    // ------------------------------------------------------------ замеры
    private suspend fun measure(r: Recipe, isNew: Boolean = true) {
        val got = take(r, all, get(r)?.rounds ?: 0) ?: return
        synchronized(lock) {
            val k = key(r)
            seen += k
            if (k !in tried && isNew) count++
            tried[k] = (tried[k] ?: Tried(r)) + got
        }
        update { p -> p.copy(best = services.mapNotNull { s -> chain(s.id).firstOrNull()?.let { s.id to Found(it.recipe, it.score(s.id)) } }.toMap()) }
    }

    private suspend fun take(r: Recipe, list: List<Case>, turn: Int): Got? = gate.withPermit {
        coroutineScope { ensureActive() }
        // ByeDPI не принял параметры: вариант просто не годится
        attempt { meter.run(r, list, turn) } ?: Got(list.associate { it.key to Score(0, 1) }, 0)
    }

    private suspend fun attempt(block: suspend () -> Got): Got? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun get(r: Recipe) = synchronized(lock) { tried[key(r)] }
    private fun key(r: Recipe) = Genes.of(r.args).key

    private fun save() = synchronized(lock) {
        // тысячи неудачных вариантов при продолжении не нужны
        val keep = services.flatMap { s -> tried.values.sortedByDescending { it.worth(s.id) }.take(40) }.distinct()
        // подбор может идти часами: слабых новичков забываем, а готовые нужны для списка на экране
        val names = keep.map { key(it.recipe) }.toSet() + fixed
        tried.keys.retainAll(names)
        onSave(tried.values.toList(), elapsed)
    }

    private fun update(change: (SearchProgress) -> SearchProgress) = synchronized(lock) {
        state = change(state).copy(tried = count, seconds = (elapsed / 1000).toInt())
        report(state)
    }

    companion object {
        /** Сколько кругов подряд без единой ошибки считать за 100%. */
        private const val PROOF = 6
        private const val BATCH = 12
        private const val ROUNDS = 12
        private const val COMPARE = 4
        const val CHAIN = 3

        /** Запасные вытягивают почти любую цепочку, поэтому пара промахов ничего не решает: тогда важнее основная. */
        fun wins(old: Score, new: Score, firstOld: Double, firstNew: Double): Boolean =
            if (kotlin.math.abs(new.rate - old.rate) > .06) new.rate > old.rate else firstNew > firstOld

        fun recipe(args: List<String>): Recipe = Recipes.ALL.firstOrNull { it.args == args }
            ?: args.joinToString(" ").let { Recipe("my-" + Integer.toHexString(it.hashCode()), it, args) }

        /** Цепочка одной строкой: так же ByeDPI перебирает стратегии во время обхода. */
        fun loop(list: List<Recipe>) = Recipe("chain", "", CommandLine.chain(list))
    }
}
