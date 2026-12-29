package io.github.gaboter.simplezapret.core

import kotlinx.serialization.Serializable

import java.net.InetAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class Stage(val title: String) {
    BLOCKED("Что заблокировано"), METHOD("Какой приём помогает"), POSITION("Где разрезать"),
    STABLE("Проверка на стабильность"), COMPARE("Сравнение с прежней"),
}

data class Found(val recipe: Recipe, val score: Score)

data class BuildProgress(
    val stage: Stage = Stage.BLOCKED,
    val trying: Recipe? = null,
    /** Чем закончились прошлые этапы и что идёт сейчас. */
    val notes: Map<Stage, String> = emptyMap(),
    /** Сервис → лучшее на сейчас. */
    val found: Map<String, Found> = emptyMap(),
    /** Доля текущего этапа. */
    val part: Float = 0f,
)

@Serializable
data class BuildItem(
    val service: String, val title: String,
    val before: Score = Score(), val after: Score = Score(),
    val recipe: Recipe? = null,
    /** Открывается и без обхода. */
    val open: Boolean = false,
) {
    /** Разница в одну проверку бывает случайной. */
    val better: Boolean get() = recipe != null && after.rate > before.rate && after.ok >= before.ok + 2
}

/** dead — адреса, которые не отвечают совсем: обход им не поможет. */
@Serializable
data class BuildResult(val items: List<BuildItem>, val dead: List<String>, val tried: Int)

/**
 * Собирает стратегию под сеть. Сначала выясняет, какой приём вообще помогает, потом перебирает места разреза
 * вокруг удачных. Лучшие проверяются ещё четырьмя кругами и сравниваются с прежней стратегией в одних условиях.
 *
 * @param previous стратегия, которая работает у сервиса сейчас
 * @param known параметры, которые автотест уже проверил: повторять их незачем
 * @param saved замеры прерванного подбора. Порядок проверок не меняется, поэтому они просто не повторяются
 */
class Builder(
    private val services: List<Service>,
    private val previous: Map<String, Recipe>,
    private val known: Set<List<String>> = emptySet(),
    private val resolve: suspend (String) -> List<InetAddress>,
    withProxy: suspend (Recipe, suspend (Int) -> Unit) -> Unit,
    check: suspend (Target, InetAddress, Int, String?) -> Code,
    private val reachable: suspend (InetAddress) -> Boolean,
    versions: List<String> = listOf(Probe.TLS13, Probe.TLS12),
    private val saved: Map<String, Map<String, Score>> = emptyMap(),
    private val onSave: (Stage, String, Map<String, Score>) -> Unit = { _, _, _ -> },
    parallel: Int = 4,
) {
    private val meter = Meter(withProxy, check, versions)
    private val gate = Semaphore(parallel)
    private val lock = Any()
    private val scores = HashMap<String, MutableMap<String, Score>>()
    private val recipes = LinkedHashMap<String, Recipe>()
    private var state = BuildProgress()
    private lateinit var ips: Map<String, List<InetAddress>>
    private lateinit var report: (BuildProgress) -> Unit

    suspend fun run(onUpdate: (BuildProgress) -> Unit): BuildResult = coroutineScope {
        report = onUpdate
        ips = addresses(services, resolve)

        // 1. что открывается само, а что не отвечает совсем
        update { it.copy(trying = Recipes.NONE, notes = mapOf(Stage.BLOCKED to "Открываю сайты без обхода")) }
        val plain = plainHosts()
        val blocked = plain.filterValues { it.ok < it.total }.keys
        val dead = blocked.map { h -> async { h to alive(h) } }.awaitAll().filterNot { it.second }.map { it.first }
        val alive = services.map { s -> s.copy(targets = s.targets.filter { it.host !in dead && it.host in plain }) }.filter { it.targets.isNotEmpty() }
        val (work, open) = alive.partition { s -> s.targets.any { it.host in blocked } }
        val idle = open.map { BuildItem(it.id, it.title, open = true) }
        if (work.isEmpty()) return@coroutineScope BuildResult(idle, dead, 0)
        done(Stage.BLOCKED, work.joinToString { it.title })

        // 2. по одному приёму каждого вида
        stage(Stage.METHOD, METHODS.map(::recipe), work, 0) { i, n -> "Приём $i из $n" }
        val best = work.flatMap { s -> top(s, 1) }.distinct()
        done(Stage.METHOD, if (best.isEmpty()) "Простые приёмы не помогли" else best.joinToString { Packet.title(it.args) })

        // 3. места разреза вокруг того, что помогло
        val variants = variants(work)
        stage(Stage.POSITION, variants, work, 0) { i, n -> "Вариант $i из $n" }
        done(Stage.POSITION, "Проверено вариантов: ${variants.size}")

        // 4. один удачный проход бывает случайным
        for (turn in 1..ROUNDS) round(Stage.STABLE, turn, ROUNDS, finalists(work), turn) { i, n -> "Круг $i из $n" }
        val winners = work.associate { s -> s.id to winner(s) }
        done(Stage.STABLE, if (winners.values.any { it != null }) "Лучшие проверены пять раз" else "Ничего не помогло")

        // 5. в одних условиях: провайдер в разное время режет по-разному
        val before = HashMap<String, Score>()
        val after = HashMap<String, Score>()
        for (turn in 1..ROUNDS) {
            val old = work.groupBy { previous[it.id] ?: Recipes.NONE }
            val new = work.filter { winners[it.id] != null }.groupBy { winners[it.id]!! }
            update { it.copy(stage = Stage.COMPARE, notes = it.notes + (Stage.COMPARE to "Круг $turn из $ROUNDS"), part = (turn - 1f) / ROUNDS) }
            val o = old.map { (r, list) -> async { measure(Stage.COMPARE, "old", r, list, ROUNDS + turn) } }
            val n = new.map { (r, list) -> async { measure(Stage.COMPARE, "new", r, list, ROUNDS + turn) } }
            o.awaitAll().forEach { m -> m.forEach { (s, x) -> before.merge(s, x, Score::plus) } }
            n.awaitAll().forEach { m -> m.forEach { (s, x) -> after.merge(s, x, Score::plus) } }
        }
        done(Stage.COMPARE, "Готово")
        val items = work.map { s ->
            // та же самая стратегия победила саму себя
            val own = winners[s.id]?.takeIf { it.args != previous[s.id]?.args }
            BuildItem(s.id, s.title, before[s.id] ?: Score(), after[s.id] ?: Score(), own)
        }
        BuildResult(items + idle, dead, recipes.size)
    }

    private suspend fun plainHosts(): Map<String, Score> {
        saved[PLAIN]?.let { return it }
        val sum = HashMap<String, Score>()
        // сброс случается и на открытых сайтах, но дважды подряд — уже редко
        for (turn in 0..1) meter.hosts(Recipes.NONE, services, ips, turn).values.forEach { m -> m.forEach { (h, s) -> sum.merge(h, s, Score::plus) } }
        // сеть может отвечать медленно: одна неудача из четырёх ещё не блокировка
        val result = sum.mapValues { (_, s) -> if (s.total >= 4 && s.ok >= s.total - 1) Score(s.total, s.total) else s }
        onSave(Stage.BLOCKED, PLAIN, result)
        return result
    }

    private suspend fun alive(host: String) = ips[host].orEmpty().take(3).any { reachable(it) }

    private suspend fun stage(stage: Stage, list: List<Recipe>, work: List<Service>, turn: Int, note: (Int, Int) -> String) = coroutineScope {
        var ready = 0
        // порядок закрепляем заранее: от него зависит выбор при равных оценках, а замеры заканчиваются вразнобой
        synchronized(lock) { list.forEach { recipes.putIfAbsent(it.id, it) } }
        update { it.copy(stage = stage, notes = it.notes + (stage to note(minOf(1, list.size), list.size)), part = 0f) }
        list.map { r ->
            async {
                val got = measure(stage, "", r, work, turn)
                synchronized(lock) { add(r, got); ready++ }
                update { it.copy(notes = it.notes + (stage to note(ready, list.size)), found = found(work), part = ready.toFloat() / list.size) }
            }
        }.awaitAll()
    }

    private suspend fun round(stage: Stage, i: Int, n: Int, pairs: Map<Recipe, List<Service>>, turn: Int, note: (Int, Int) -> String) = coroutineScope {
        update { it.copy(stage = stage, notes = it.notes + (stage to note(i, n)), part = (i - 1f) / n) }
        pairs.map { (r, list) -> async { val got = measure(stage, "", r, list, turn); synchronized(lock) { add(r, got) } } }.awaitAll()
        update { it.copy(found = found(pairs.values.flatten().distinct())) }
    }

    private suspend fun measure(stage: Stage, tag: String, r: Recipe, list: List<Service>, turn: Int): Map<String, Score> {
        val key = listOf(tag, turn, r.args.joinToString(" "), list.joinToString { it.id }).joinToString("|")
        saved[key]?.let { return it }
        return gate.withPermit {
            coroutineScope { ensureActive() }
            update { it.copy(trying = r) }
            val got = try {
                meter.services(r, list, ips, turn)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // ByeDPI не принял параметры: вариант просто не годится
                list.associate { it.id to Score(0, 1) }
            }
            onSave(stage, key, got)
            got
        }
    }

    private fun add(r: Recipe, got: Map<String, Score>) {
        recipes[r.id] = r
        val m = scores.getOrPut(r.id) { mutableMapOf() }
        got.forEach { (s, x) -> m[s] = (m[s] ?: Score()) + x }
    }

    private fun top(s: Service, n: Int) = synchronized(lock) { AutoTest.top(recipes.values.toList(), scores, s.id, n) }

    /** После кругов стабильности выбираем только из тех, кто их прошёл. */
    private fun winner(s: Service): Recipe? = synchronized(lock) {
        val most = recipes.values.maxOfOrNull { scores[it.id]?.get(s.id)?.total ?: 0 } ?: 0
        AutoTest.top(recipes.values.filter { (scores[it.id]?.get(s.id)?.total ?: 0) * 2 > most }, scores, s.id, 1).firstOrNull()
    }

    private fun finalists(work: List<Service>): Map<Recipe, List<Service>> {
        if (chosen == null) chosen = work.flatMap { s -> top(s, FINALISTS).map { it to s } }.groupBy({ it.first }, { it.second })
        return chosen!!
    }
    private var chosen: Map<Recipe, List<Service>>? = null

    private fun found(work: List<Service>): Map<String, Found> = state.found +
        work.mapNotNull { s -> top(s, 1).firstOrNull()?.let { r -> synchronized(lock) { s.id to Found(r, scores[r.id]!![s.id]!!) } } }

    private fun done(stage: Stage, note: String) = update { it.copy(notes = it.notes + (stage to note)) }

    private fun update(change: (BuildProgress) -> BuildProgress) = synchronized(lock) {
        state = change(state)
        report(state)
    }

    /** Варианты по очереди от каждого сервиса, чтобы один трудный не съел всё время. */
    private fun variants(work: List<Service>): List<Recipe> {
        val lists = work.flatMap { s ->
            val helped = top(s, 2).map { it.args }
            val seeds = helped.ifEmpty { METHODS.map { it.split(' ') } }
            (seeds + listOfNotNull(previous[s.id]?.args?.takeIf { it.isNotEmpty() })).map(::around)
        }
        val tested = synchronized(lock) { recipes.values.map { it.args }.toSet() }
        return (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
            .distinct().filter { it !in tested && it !in known }.take(LIMIT).map { recipe(it.joinToString(" ")) }
    }

    companion object {
        const val ROUNDS = 4
        const val FINALISTS = 3
        const val LIMIT = 40
        private const val PLAIN = "plain"
        private const val FAKE = "-n www.google.com -Qr"

        /** По одному приёму каждого вида: что из этого вообще мешает DPI. */
        val METHODS = listOf("-d1", "-s1", "-d1+s", "-s1+s", "-r1+s", "-o1", "-q1", "$FAKE -f-1 -t6", "$FAKE -f-1 -S")

        fun recipe(args: String): Recipe {
            val list = args.split(' ')
            Recipes.ALL.firstOrNull { it.args == list }?.let { return it }
            return Recipe("my-" + Integer.toHexString(args.hashCode()), Packet.title(list), list)
        }

        /** Соседи приёма: другое место разреза, второй разрез, другая дальность фейка. */
        fun around(args: List<String>): List<List<String>> {
            val own = args.firstOrNull { it.length > 1 && it[0] == '-' && it[1] in "dsoqrf" } ?: return emptyList()
            val l = own[1]
            val places = listOf("3+s", "0+sm", "1+s", "5+s", "2+s", "9+s", "2")
            val list: List<String> = when (l) {
                'f' -> listOf(4, 8, 5, 10, 3, 7).map { "$FAKE -f-1 -t$it" } + listOf(5, 8).map { "$FAKE -d1 -f-1 -t$it" } +
                    listOf("$FAKE -f0+sm -t6", "$FAKE -r1+s -f-1 -t6", "$FAKE -d3+s -f-1 -t6")
                'r' -> places.dropLast(1).map { "-r$it" } + listOf("-r1+s -d1", "-r1+s -s0+sm", "-r5+s -d3+s", "-d1 -r3+s", "-r1+s -d5+s")
                else -> places.map { if (it == "2") "-${l}2" else "-d1 -$l$it" } + places.dropLast(1).map { "-$l$it" } +
                    listOf("-${l}1 -r1+s", "-${l}3+s -r1+s", "-${l}1 -${l}3+s -${l}9+s", "-d1 -s3+s -d7+s")
            }
            // к сложной стратегии пробуем добавить ещё один приём
            val more = if (args.size < 2) emptyList() else listOfNotNull(
                "-r1+s".takeIf { args.none { a -> a.startsWith("-r") } }, "-d3+s".takeIf { args.none { a -> a.startsWith("-d") } },
            ).map { args + it }
            return more + list.map { it.split(' ') }
        }
    }
}
