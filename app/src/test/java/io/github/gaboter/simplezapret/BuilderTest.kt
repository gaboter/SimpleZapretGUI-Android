package io.github.gaboter.simplezapret

import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.core.Packet.Kind.*
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import java.net.InetAddress
import kotlin.test.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest

class BuilderTest {
    private val ip = InetAddress.getByName("1.1.1.1")
    private val x = Service("x", "X", listOf("x.com"), listOf(Target("x.com"), Target("cdn.x.com")))
    private val y = Service("y", "Y", listOf("y.com"), listOf(Target("y.com")))
    private val old = Recipe("d1", "старая", listOf("-d1"))
    private var checks = 0

    /** open: параметры, сайт, номер проверки этой пары → открылся ли */
    private fun builder(
        services: List<Service> = listOf(x), dead: Set<String> = emptySet(), previous: Map<String, Recipe> = mapOf("x" to old),
        saved: Map<String, Map<String, Score>> = emptyMap(), onSave: (Stage, String, Map<String, Score>) -> Unit = { _, _, _ -> },
        open: (String, String, Int) -> Boolean,
    ): Builder {
        val ports = mutableMapOf<Int, String>(); val turns = mutableMapOf<String, Int>()
        return Builder(services, previous, emptySet(), { listOf(ip) },
            { r, block -> val port = synchronized(ports) { (ports.size + 1).also { ports[it] = r.args.joinToString(" ") } }; block(port) },
            { t, _, port, _ -> synchronized(turns) {
                checks++
                val r = ports[port]!!
                if (t.host !in dead && open(r, t.host, turns.merge("$r ${t.host}", 1, Int::plus)!!)) Code.OK else Code.RESET
            } },
            { dead.isEmpty() }, saved = saved, onSave = onSave)
    }

    @Test fun `находит место разреза, которого нет среди простых приёмов`() = runTest {
        var last = BuildProgress()
        val stages = mutableListOf<Stage>()
        val r = builder { r, _, n -> r == "-d1 -s3+s" || r == "-s1+s" && n % 2 == 0 }.run { last = it; if (stages.lastOrNull() != it.stage) stages += it.stage }
        assertEquals(listOf("-d1", "-s3+s"), r.items.single().recipe!!.args)
        assertTrue(r.items.single().better)
        assertEquals(Score(0, 16) to Score(16, 16), r.items.single().let { it.before to it.after })
        assertEquals(Stage.entries.toList(), stages)
        assertEquals(1.0, last.found["x"]!!.score.rate)
    }

    @Test fun `случайная удача не выигрывает у надёжной`() = runTest {
        val r = builder { r, _, n -> r == "-o1" && n <= 2 || r == "-q1" && n != 3 }.run { }
        assertEquals("q1", r.items.single().recipe!!.id)
    }

    @Test fun `открытое не трогает, мёртвые адреса называет`() = runTest {
        val r = builder(listOf(x, y), dead = setOf("y.com")) { _, host, _ -> host != "y.com" }.run { }
        assertEquals(listOf("y.com"), r.dead)
        assertTrue(r.items.single { it.service == "x" }.open)
        assertEquals(0, r.tried)
    }

    @Test fun `прежняя стратегия сама себя не обыгрывает`() = runTest {
        val r = builder { r, _, _ -> r == "-d1" }.run { }
        assertNull(r.items.single().recipe)
        assertEquals(1.0, r.items.single().before.rate)
    }

    @Test fun `ничего не нашлось`() = runTest {
        val r = builder { _, _, _ -> false }.run { }
        assertNull(r.items.single().recipe)
        assertTrue(r.tried in 20..60)
    }

    @Test fun `прерванный подбор продолжается с того же места и приходит к тому же`() = runTest {
        val open = { r: String, _: String, _: Int -> "3+s" in r || r == "-s1+s" }
        val whole = builder(open = open).run { }
        val all = checks
        checks = 0
        val saved = LinkedHashMap<String, Map<String, Score>>()
        assertFailsWith<CancellationException> {
            builder(open = open, onSave = { stage, k, v -> if (stage > Stage.POSITION) throw CancellationException(); synchronized(saved) { saved[k] = v } }).run { }
        }
        checks = 0
        val rest = builder(saved = saved, open = open).run { }
        assertEquals(whole, rest)
        assertTrue(checks < all / 2, "$checks из $all")
    }

    @Test fun `у вариантов нет запрещённых параметров`() {
        val all = Builder.METHODS.map { it.split(' ') }.flatMap { listOf(it) + Builder.around(it) } + Recipes.ALL.flatMap { Builder.around(it.args) }
        assertTrue(all.all { CommandLine.forbidden(it.joinToString(" ")).isEmpty() })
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
    @Test fun `итог включается, переименовывается и удаляется`() {
        val own = Builder.recipe("-d1 -s7+s")
        val item = BuildItem("x", "X", Score(5, 10), Score(10, 10), own)
        val same = BuildItem("y", "Y", Score(9, 10), Score(10, 10), Builder.recipe("-d1 -s8+s"))
        val base = Settings(strategy = "d1", reports = mapOf(Network.WIFI to TestReport(1, mapOf("d1" to mapOf("x" to Score(5, 10))), mapOf("x" to TestReport.Pick("d1")))))
        val s = base.withBuilt(Network.WIFI, listOf(item, same), true, 7)
        assertEquals(listOf("Моя для Wi-Fi"), s.mine.map { it.title })
        assertEquals(listOf(own.id, "d1"), s.reports[Network.WIFI]!!.picks["x"]!!.order)
        assertEquals(Settings.AUTO, s.strategy)
        assertEquals(Score(10, 10), s.score(Network.WIFI, "x", own.id))
        assertEquals(base.reports, base.withBuilt(Network.WIFI, listOf(item), false, 7).reports)
        assertEquals("Домашняя", s.rename(own.id, "Домашняя").recipe(own.id)!!.title)
        val gone = s.delete(own.id)
        assertEquals(base.reports, gone.reports); assertTrue(gone.mine.isEmpty())
        assertEquals(base.reports, s.assign(Network.WIFI, "x", own.id, false).reports)
    }

    @Test fun `автотест части сервисов не стирает остальные`() {
        val a = TestReport(1, mapOf("d1" to mapOf("x" to Score(1, 2), "y" to Score(2, 2))), mapOf("x" to TestReport.Pick("d1"), "y" to TestReport.Pick("d1")))
        val b = TestReport(2, mapOf("d1" to mapOf("x" to Score(2, 2))), mapOf("x" to TestReport.Pick("s1")))
        val r = b.over(a)
        assertEquals(mapOf("x" to Score(2, 2), "y" to Score(2, 2)), r.scores["d1"]); assertEquals(setOf("x", "y"), r.picks.keys); assertEquals(2, r.time)
    }
}
