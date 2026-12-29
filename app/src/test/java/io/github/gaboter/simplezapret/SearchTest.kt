package io.github.gaboter.simplezapret

import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.core.Packet.Kind.*
import io.github.gaboter.simplezapret.core.Target
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import java.net.InetAddress
import kotlin.random.Random
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class SearchTest {
    private val ip = InetAddress.getByName("1.1.1.1")
    private val x = Service("x", "X", listOf("x.com"), listOf(Target("x.com"), Target("cdn.x.com")))
    private val y = Service("y", "Y", listOf("y.com"), listOf(Target("y.com")))
    private val old = Recipe("d1", "старая", listOf("-d1"))
    private val a = Recipe("a", "a", listOf("-s1")); private val b = Recipe("b", "b", listOf("-o1"))
    private var checks = 0
    private val used = mutableSetOf<String>()

    /** open: параметры, сайт, номер проверки этой пары → открылся ли. Цепочка открывает, если открыла любая её часть. */
    private fun search(
        services: List<Service> = listOf(x), ready: List<Recipe> = listOf(old, a, b), previous: Map<String, List<Recipe>> = mapOf("x" to listOf(old)),
        dead: Set<String> = emptySet(), minutes: Int = 0, saved: List<Tried> = emptyList(), onSave: (List<Tried>, Long) -> Unit = { _, _ -> },
        clock: () -> Long = { 0 }, open: (String, String, Int) -> Boolean,
    ): Search {
        val ports = mutableMapOf<Int, List<String>>(); val turns = mutableMapOf<String, Int>()
        val check: suspend (Target, InetAddress, Int, String?) -> Code = { t, _, port, _ ->
            checks++
            val any = ports[port]!!.any { r -> open(r, t.host, turns.merge("$r ${t.host}", 1, Int::plus)!!) }
            if (t.host !in dead && any) Code.OK else Code.RESET
        }
        return Search(services, ready, previous, minutes, listOf("1.3", "1.2"), { listOf(ip) },
            { r, block ->
                val port = ports.size + 1
                ports[port] = r.args.joinToString(" ").split(" -At,r,s ").distinct().also { used += it }
                block(port)
            },
            check, check, { dead.isEmpty() }, saved, 0, onSave, Random(7), clock)
    }

    @Test fun `придумывает стратегию, которой нет среди готовых`() = runTest {
        var last = SearchProgress(); val stages = mutableListOf<Stage>()
        // готовые открывают только главный сайт, второму нужны перестановка внутри имени и отключённый SACK
        val r = search { r, host, _ -> if (host == "x.com") "-d" in r else "-d" in r && "+s" in r && "-Y" in r }
            .run { last = it; if (stages.lastOrNull() != it.stage) stages += it.stage }
        val item = r.items.single()
        assertTrue(item.better); assertEquals(1.0, item.after.rate); assertEquals(.5, item.before.rate)
        assertTrue(item.order.any { "-Y" in it.args }, "${item.order}")
        assertEquals(Stage.entries.toList(), stages)
        assertTrue(last.tried > 3)
    }

    @Test fun `запасная закрывает то, что не открывает основная`() = runTest {
        var now = 0L
        val r = search(minutes = 1, clock = { now += 50; now }) { r, host, _ -> if (host == "x.com") r == "-s1" else r == "-o1" }.run { }
        assertEquals(setOf("a", "b"), r.items.single().order.map { it.id }.toSet() intersect setOf("a", "b"))
        assertEquals(1.0, r.items.single().after.rate)
    }

    @Test fun `случайная удача не выигрывает у надёжной`() = runTest {
        val r = search { r, _, n -> r == "-o1" && n <= 2 || r == "-s1" }.run { }
        assertEquals("a", r.items.single().order.first().id)
    }

    @Test fun `открытое остаётся без обхода, мёртвые адреса названы`() = runTest {
        val r = search(listOf(x, y), previous = emptyMap(), dead = setOf("y.com")) { _, _, _ -> true }.run { }
        assertEquals(listOf("y.com"), r.dead)
        assertEquals("none", r.items.single { it.service == "x" }.order.first().id)
        assertTrue(r.items.single { it.service == "y" }.order.isEmpty())
    }

    @Test fun `хорошая прежняя остаётся`() = runTest {
        val i = search { r, _, _ -> r == "-d1" }.run { }.items.single()
        assertEquals("d1", i.order.first().id); assertEquals(1.0, i.after.rate)
    }

    @Test fun `одна осечка в конце не решает, решает основная`() {
        assertTrue(Search.wins(Score(48, 48), Score(47, 48), .7, .9))
        assertFalse(Search.wins(Score(47, 48), Score(48, 48), .9, .7))
        assertTrue(Search.wins(Score(40, 48), Score(47, 48), .9, .7))
        val i = FoundItem("x", "X", Score(48, 48), Score(48, 48), firstBefore = Score(83, 100), firstAfter = Score(95, 100))
        assertEquals("с первого раза 95% вместо 83%", i.change)
        assertEquals("было 50%, стало 100%", i.copy(before = Score(24, 48)).change)
    }

    @Test fun `в шумной сети побеждает надёжная, а не везучая`() = runTest {
        val sites = Service("x", "X", listOf("x.com"), List(6) { Target("s$it.x.com") })
        // большинство открывает девять раз из десяти, редкие — почти всегда
        fun good(r: String) = "-Y" in r && "+s" in r && "-d" in r
        var right = 0
        val seen = mutableListOf<String>()
        for (seed in 1..10) {
            val rnd = Random(seed); checks = 0
            val i = search(listOf(sites), minutes = 1, clock = { checks * 6L }) { r, _, _ -> rnd.nextDouble() < if (good(r)) .985 else .91 }.run { }.items.single()
            if (good(i.order.first().args.joinToString(" "))) right++
            seen += "${i.firstAfter}"
        }
        assertTrue(right >= 9, "$right из 10: $seen")
    }

    @Test fun `без ограничения ищет, пока не остановят`() = runTest {
        lateinit var s: Search
        s = search { _, _, _ -> false }
        val r = s.run { if (it.tried >= 3000) s.finish() }
        assertTrue(r.items.single().order.isEmpty()); assertTrue(r.tried >= 3000)
    }

    @Test fun `почти хорошая не останавливает поиск, останавливает безошибочная`() = runTest {
        // готовые ошибаются раз в десять проверок, а без ошибок работает только редкая
        val r = search { r, _, n -> "-Y" in r && "-o" in r && "+sm" in r || r in listOf("-d1", "-s1", "-o1") && n % 10 != 0 }.run { }
        assertTrue("-Y" in r.items.single().order.first().args); assertEquals(100, r.items.single().firstAfter.percent)
    }

    @Test fun `время вышло или человек остановил`() = runTest {
        var now = 0L
        val timed = search(minutes = 1, clock = { now += 50; now }) { _, _, _ -> false }.run { }
        assertTrue(timed.tried > 4 && now in 60_000..70_000, "${timed.tried} $now")
        lateinit var s: Search
        s = search { r, _, _ -> r == "-s1" && checks % 3 != 0 }
        val r = s.run { if (it.stage == Stage.SEARCH) s.finish() }
        assertEquals("a", r.items.single().order.first().id)
    }

    @Test fun `продолжение не проверяет готовые заново`() = runTest {
        var saved = emptyList<Tried>()
        val open = { r: String, _: String, _: Int -> r == "-s1" }
        search(onSave = { t, _ -> saved = t }, open = open).run { }
        assertTrue(saved.any { it.recipe == a } && saved.any { it.recipe == Recipes.NONE })
        used.clear()
        val r = search(saved = saved, open = open).run { }
        assertEquals("a", r.items.single().order.first().id)
        assertTrue("-o1" !in used || saved.none { it.recipe == b }, "$used")
    }

    @Test fun `новые стратегии всегда понятны ByeDPI`() {
        val r = Random(3)
        val spec = Regex("-[dsoqfr]-?\\d+(:\\d+:\\d+)?(\\+s[em]?)?")
        var list = Recipes.ALL.map { Genes.of(it.args) }
        Recipes.ALL.forEach { assertEquals(it.args.sorted(), Genes.of(it.args).args.sorted()) }
        repeat(60) {
            list = List(60) { if (it % 3 == 0) Genes.random(r) else if (it % 3 == 1) list.random(r).mutate(r) else list.random(r).cross(list.random(r), r) }
            for (g in list) {
                val line = g.args.joinToString(" ")
                assertTrue(g.cuts.isNotEmpty() && CommandLine.forbidden(line).isEmpty(), line)
                assertEquals(g.key, Genes.of(g.args).key)
                // общие параметры не повторяются: ByeDPI взял бы только последний
                assertEquals(g.common.size, g.common.map { it[1] }.toSet().size, line)
            }
        }
        List(500) { Genes.random(r) }.flatMap { it.cuts }.forEach { assertTrue(spec.matches(it), it) }
    }

    // ------------------------------------------------ рисунок
    private fun draw(args: String) = Packet.of(args.split(' ').filter { it.isNotEmpty() }).joinToString(" ") { p ->
        p.pieces.joinToString("") { when (it.kind) { DATA -> if (it.text == "начало") "[" else "]"; NAME -> it.text; FAKE -> "f"; EXTRA -> "o"; RECORD -> "|" } } + if (p.late) "_" else ""
    }

    @Test fun `рисунок показывает разрезы и опоздания`() {
        assertEquals("[discord.com]", draw(""))
        assertEquals("[_ discord.com]", draw("-d1"))
        assertEquals("[_ disco rd.com]", draw("-d1 -s0+sm"))
        assertEquals("[_ dis_ cord.com]", draw("-d1 -d3+s"))
        assertEquals("f [discord.com]", draw("-n www.google.com -Qr -f-1 -t6"))
        assertEquals("[ o discord.com]", draw("-o1"))
        assertEquals("[_ d|iscord.com]", draw("-d1 -r1+s"))
        Recipes.ALL.forEach { r -> assertTrue("]" in draw(r.args.joinToString(" ")), "${r.id}: ${draw(r.args.joinToString(" "))}") }
    }

    @Test fun `названия и объяснения читаются`() {
        assertEquals("Перестановка, разрез после 3-й буквы", Packet.title(listOf("-d1", "-s3+s")))
        assertEquals("Перестановка в начале и после 3-й буквы", Packet.title(listOf("-d1", "-d3+s")))
        assertEquals("Фейк с TTL 6", Packet.title("-n www.google.com -Qr -f-1 -t6".split(' ')))
        assertTrue("части: 2" in Packet.explain(listOf("-d1", "-s0+sm")))
    }

    // ------------------------------------------------ хранение
    @Test fun `итог включается, хранит оценки, переименовывается и удаляется`() {
        val own = Search.recipe(listOf("-d1", "-s7+s"))
        val measured = listOf(Tried(own, 5, mapOf("x|x.com|1.3" to Score(10, 10))), Tried(Recipes.ALL[0], 2, mapOf("x|x.com|1.3" to Score(1, 2))))
        val base = Settings(strategy = "d1")
        val s = base.withResult(Network.WIFI, SearchResult(listOf(FoundItem("x", "X", Score(5, 10), Score(10, 10), listOf(own, old), true)), emptyList(), 9, measured), 7)
        assertEquals(listOf("Подбор №1"), s.mine.map { it.title })
        assertEquals(listOf(own.id, "d1"), s.reports[Network.WIFI]!!.picks["x"]!!.order)
        assertEquals(Settings.AUTO, s.strategy)
        assertEquals(Score(10, 10), s.total(Network.WIFI, own.id)); assertEquals(Score(10, 10), s.total(Network.WIFI, Settings.AUTO))
        assertEquals(50, s.total(Network.WIFI, Recipes.ALL[0].id)!!.percent)
        assertNull(s.total(Network.MOBILE, own.id))
        assertEquals("Домашняя", s.rename(own.id, "Домашняя").recipe(own.id)!!.title)
        val gone = s.delete(own.id)
        assertEquals(listOf("d1"), gone.reports[Network.WIFI]!!.picks["x"]!!.order); assertTrue(gone.mine.isEmpty())
    }

    @Test fun `подбор без находок ничего не меняет, а список найденных не растёт бесконечно`() {
        val none = SearchResult(listOf(FoundItem("x", "X")), emptyList(), 400, emptyList())
        assertEquals("d1", Settings(strategy = "d1").withResult(Network.WIFI, none, 1).strategy)
        var s = Settings()
        repeat(12) { n ->
            val list = List(8) { Search.recipe(listOf("-d${n + 1}", "-s$it+s")) }
            s = s.withResult(Network.WIFI, SearchResult(listOf(FoundItem("x", "X", after = Score(9, 9), order = list.take(3), better = true)), emptyList(), 8,
                list.map { Tried(it, 4, mapOf("x|x.com|1.3" to Score(n, 12))) }), 1L)
            assertTrue(s.reports[Network.WIFI]!!.picks["x"]!!.order.all { s.recipe(it) != null })
        }
        assertEquals(15, s.mine.size); assertEquals(15, s.mine.map { it.title }.toSet().size)
    }
}
