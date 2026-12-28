package io.github.gaboter.simplezapret

import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Traffic
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.settled
import kotlinx.coroutines.flow.flowOf
import io.github.gaboter.simplezapret.data.Updates
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class CoreTest {
    private fun ip(s: String) = InetAddress.getByName(s)

    // ------------------------------------------------ адреса
    @Test fun `адрес достаётся из ссылки`() {
        assertEquals("discord.com", Hosts.clean("https://Discord.com:443/app?x=1"))
        assertEquals("example.com", Hosts.clean("*.example.com"))
        assertEquals("xn--e1afmkfd.xn--p1ai", Hosts.clean("пример.рф"))
        assertEquals("1.2.3.4", Hosts.clean("1.2.3.4"))
    }

    @Test fun `не адреса отбрасываются`() {
        for (s in listOf("", "  ", "привет", "a b".substring(1), "999.1.1.1", "-x.com", "a..b")) assertNull(Hosts.clean(s), s)
        assertEquals(listOf("a.com", "b.com"), Hosts.parse("a.com, b.com\na.com"))
    }

    // ------------------------------------------------ параметры ByeDPI
    @Test fun `запасная стратегия стоит сразу за основной, последняя группа без ограничений`() {
        val a = Recipe("a", "", listOf("-d1")); val b = Recipe("b", "", listOf("-s1"))
        val cmd = CommandLine.combined(1080, listOf(Choice(Services.youtube, a, b), Choice(Services.discord, b, b)), null) { it.id }
        val tail = cmd.drop(CommandLine.base(1080).size)
        val fail = "-At,r,s"
        val youtube = List(8) { listOf("-H", "youtube", if (it % 2 == 0) "-d1" else "-s1") }
        val discord = List(8) { listOf("-H", "discord", "-s1") }
        fun chain(l: List<List<String>>) = l.reduce { x, y -> x + fail + y }
        assertEquals(listOf("-Ku", "-a2", "-t5", "-An") + chain(youtube) + "-An" + chain(discord) + "-An", tail)
        assertEquals(listOf("-At,r,s", "-d1"), CommandLine.combined(1080, emptyList(), a) { it.id }.takeLast(2))
    }

    @Test fun `своя строка разбирается, опасные параметры видны`() {
        assertEquals(listOf("-d1", "-n", "a b", "-r1+s"), CommandLine.split("-d1 -n \"a b\"  -r1+s"))
        assertEquals(listOf("-p", "--ip=1"), CommandLine.forbidden("-p 1 --ip=1 -d1 --port-x"))
    }

    @Test fun `у стратегий нет повторов`() {
        assertEquals(Recipes.ALL.size, Recipes.ALL.map { it.id }.toSet().size)
        assertEquals(Recipes.ALL.size, Recipes.ALL.map { it.args }.toSet().size)
        assertTrue(Recipes.ALL.all { CommandLine.forbidden(it.args.joinToString(" ")).isEmpty() })
    }

    // ------------------------------------------------ DNS
    @Test fun `ответ DNS собирается и разбирается`() {
        val query = Dns.query("Discord.com", id = 0x1234)
        val q = Dns.question(query)!!
        assertEquals("discord.com", q.name); assertEquals(Dns.A, q.type)
        val reply = Dns.reply(query, q, listOf(ip("1.2.3.4"), ip("5.6.7.8")))
        assertEquals(0x12, reply[0].toInt()); assertEquals(0x34, reply[1].toInt())
        val a = Dns.answer(reply)!!
        assertEquals(listOf(ip("1.2.3.4"), ip("5.6.7.8")), a.ips); assertEquals(60, a.ttl)
        assertTrue(Dns.answer(Dns.reply(query, q))!!.ips.isEmpty())
    }

    @Test fun `битые сообщения DNS не роняют разбор`() {
        val good = Dns.query("discord.com").let { Dns.reply(it, Dns.question(it)!!, listOf(ip("1.2.3.4"))) }
        for (n in good.indices) { Dns.question(good.copyOf(n)); Dns.answer(good.copyOf(n)) }
        val rnd = java.util.Random(1)
        repeat(3000) { val b = good.copyOf(); b[rnd.nextInt(b.size)] = rnd.nextInt().toByte(); Dns.answer(b) }
    }

    // ------------------------------------------------ маршруты
    @Test fun `домашняя сеть идёт мимо туннеля`() {
        fun inside(s: String): Boolean {
            val a = ip(s).address.fold(0L) { x, b -> x shl 8 or (b.toLong() and 0xff) }
            return Routes.public.any { it.covers(Routes.Cidr(a, 32)) }
        }
        for (s in listOf("192.168.1.1", "10.0.0.5", "172.16.0.1", "172.31.255.255", "224.0.0.1", "127.0.0.1", "169.254.1.1")) assertFalse(inside(s), s)
        for (s in listOf("1.1.1.1", "8.8.8.8", "172.15.0.1", "172.32.0.1", "192.167.0.1", "162.159.1.1", "223.255.255.255", "11.0.0.1")) assertTrue(inside(s), s)
        assertTrue(Routes.public.size < 60)
    }

    // ------------------------------------------------ автотест
    private fun service(id: String) = Service(id, id, listOf("$id.com"), listOf(Target("$id.com"), Target("cdn.$id.com")))
    private val a = Recipe("a", "a", listOf("-d1")); private val b = Recipe("b", "b", listOf("-s1")); private val c = Recipe("c", "c", listOf("-o1"))

    /** open: стратегия, сайт, номер проверки этой пары → код */
    private fun auto(services: List<Service>, open: (String, String, Int) -> Code): AutoTest {
        val ports = mutableMapOf<Int, String>(); val turns = mutableMapOf<String, Int>()
        return AutoTest(listOf(a, b, c), services, { listOf(ip("1.1.1.1")) },
            { r, block -> val port = synchronized(ports) { (ports.size + 1).also { ports[it] = r.id } }; block(port) },
            { t, _, port, _ -> val r = ports[port]!!; open(r, t.host, turns.merge("$r ${t.host}", 1, Int::plus)!!) },
            clock = { 0 })
    }

    @Test fun `каждому сервису своя стратегия и запасная`() = runTest {
        val r = auto(listOf(service("x"), service("y"))) { recipe, host, _ ->
            if (recipe == "a" && "x" in host || recipe == "b" && "y" in host || recipe == "c" && !host.startsWith("cdn")) Code.OK else Code.RESET
        }.run { _, _ -> }
        assertEquals(TestReport.Pick("a", "c"), r.picks["x"]); assertEquals(TestReport.Pick("b", "c"), r.picks["y"])
    }

    @Test fun `случайная удача в первом круге не побеждает`() = runTest {
        val r = auto(listOf(service("x"))) { recipe, _, n ->
            when (recipe) { "a" -> if (n <= 2) Code.OK else Code.TIMEOUT; "b" -> Code.OK; else -> Code.RESET }
        }.run { _, _ -> }
        assertEquals("b", r.picks["x"]!!.main); assertEquals(Score(20, 20), r.scores["b"]!!["x"])
    }

    @Test fun `незаблокированный сервис остаётся без обхода, безнадёжный — без выбора`() = runTest {
        assertEquals("none", auto(listOf(service("x"))) { _, _, _ -> Code.OK }.run { _, _ -> }.picks["x"]!!.main)
        assertTrue(auto(listOf(service("x"))) { _, _, _ -> Code.RESET }.run { _, _ -> }.picks.isEmpty())
    }

    @Test fun `при равенстве обход не нужен`() = runTest {
        // у сервисов разные финалисты, и порядок в общем списке финала другой
        val r = auto(listOf(service("x"), service("y"))) { recipe, h, _ -> if ("y" in h || recipe == "c") Code.OK else Code.RESET }.run { _, _ -> }
        assertEquals("c", r.picks["x"]!!.main); assertEquals("none", r.picks["y"]!!.main)
    }

    @Test fun `коды, не зависящие от стратегии, в оценку не идут, ход доходит до конца`() = runTest {
        var last: Progress? = null
        val r = auto(listOf(service("x"))) { _, h, _ -> if (h.startsWith("cdn")) Code.UNSUPPORTED else Code.OK }.run { p, _ -> last = p }
        assertEquals(Score(10, 10), r.scores["none"]!!["x"]); assertEquals(last!!.total, last!!.done)
    }

    // ------------------------------------------------ детектор
    private open inner class Net : Detector.Net {
        override fun systemIps(host: String) = listOf(ip("1.1.1.1"))
        override fun dohIps(host: String) = listOf(ip("1.1.1.1"))
        override fun tcpOpen(ip: InetAddress) = true
        override fun https(host: String, ip: InetAddress, body: Int) = Code.OK
        override fun speed(host: String, ip: InetAddress): Probe.Speed? = Probe.Speed(200_000, 1.0, false)
        override fun controlRate(): Double? = 2e6
        override fun httpRedirect(host: String, ip: InetAddress): String? = null
    }
    private fun kind(net: Detector.Net, host: String = "x.com") = Detector(net).detect(host).kind

    @Test fun `детектор различает виды блокировок`() {
        assertEquals(Kind.NONE, kind(Net()))
        assertEquals(Kind.IP, kind(object : Net() { override fun tcpOpen(ip: InetAddress) = false }))
        assertEquals(Kind.IP_OK, kind(Net(), "1.1.1.1"))
        for ((code, k) in mapOf(Code.RESET to Kind.SNI, Code.TIMEOUT to Kind.SNI, Code.CUT to Kind.CUT, Code.CERT to Kind.TLS))
            assertEquals(k, kind(object : Net() { override fun https(host: String, ip: InetAddress, body: Int) = code }))
        assertEquals(Kind.HTTP, kind(object : Net() { override fun httpRedirect(host: String, ip: InetAddress) = "warning.isp.ru" }))
        assertEquals(Kind.DNS_FAIL, kind(object : Net() {
            override fun systemIps(host: String) = emptyList<InetAddress>()
            override fun dohIps(host: String) = emptyList<InetAddress>()
        }))
    }

    @Test fun `подмена DNS не мешает найти замедление`() {
        val slow = object : Net() {
            override fun systemIps(host: String) = emptyList<InetAddress>()
            override fun speed(host: String, ip: InetAddress) = Probe.Speed(45_000, 3.0, false)
        }
        val d = Detector(slow).detect("youtube.com")
        assertEquals(Kind.SLOW, d.kind); assertEquals(2, d.notes.size)
        assertEquals(Kind.DNS, kind(object : Net() { override fun systemIps(host: String) = emptyList<InetAddress>() }))
        // медленно всё — значит, дело в самом интернете
        assertEquals(Kind.NONE, kind(object : Net() {
            override fun speed(host: String, ip: InetAddress) = Probe.Speed(45_000, 3.0, false)
            override fun controlRate() = 20_000.0
        }))
    }

    @Test fun `случайный сброс — ещё не блокировка`() {
        var n = 0
        assertEquals(Kind.NONE, kind(object : Net() {
            override fun https(host: String, ip: InetAddress, body: Int) = if (n++ == 0) Code.RESET else Code.OK
        }))
    }

    @Test fun `ошибки сети распознаются`() {
        assertEquals(Code.TIMEOUT, Probe.classify(SocketTimeoutException()))
        assertEquals(Code.RESET, Probe.classify(java.net.SocketException("Connection reset by peer")))
        assertEquals(Code.CERT, Probe.classify(javax.net.ssl.SSLHandshakeException("x").apply { initCause(java.security.cert.CertificateException()) }))
    }

    @Test fun `из релиза берётся APK только из своего репозитория`() {
        fun json(url: String) = """{"tag_name":"v1.2.0","body":null,"assets":[{"browser_download_url":"x.txt","size":1},{"browser_download_url":"$url","size":42}]}"""
        val good = "${Updates.REPO}/releases/download/v1.2.0/SimpleZapret-1.2.0.apk"
        assertEquals(io.github.gaboter.simplezapret.data.Release("1.2.0", "", good, 42), Updates.parse(json(good)))
        assertNull(Updates.parse(json("https://example.com/a.apk")))
    }

    @Test fun `блокировка Play Защиты не путается с отменой`() {
        fun of(s: Int, m: String?) = io.github.gaboter.simplezapret.data.Refusal.of(s, m).name
        assertEquals("PROTECT", of(3, "INSTALL_FAILED_VERIFICATION_FAILURE: Install not allowed for file:///data/app/vmdl1.tmp"))
        assertEquals("CANCELLED", of(3, "INSTALL_FAILED_ABORTED: User rejected permissions"))
        assertEquals("CANCELLED", of(3, null))
        assertEquals("MISMATCH", of(5, "INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
        assertEquals("OTHER", of(1, null))
    }

    @Test fun `трафик копится, переживает перезапуск и обнуляется в новом месяце`() {
        val file = java.io.File.createTempFile("traffic", ".txt").apply { delete() }
        var now = java.time.YearMonth.of(2026, 12)
        val first = Traffic(file) { now }
        first.add(1_500_000_000)
        first.add(240_000_000)
        first.save()
        val second = Traffic(file) { now }
        assertEquals(1_740_000_000, second.month())
        now = java.time.YearMonth.of(2027, 1)
        assertEquals(0, second.month())
        second.save()
        assertEquals(0, Traffic(file) { now }.month())
        file.writeText("мусор")
        assertEquals(0, Traffic(file) { now }.month())
        file.delete()
    }

    @Test fun `счётчик 32-битной сборки переходит через 4 ГБ`() {
        assertEquals(30, Traffic.growth(70, 100, true))
        assertEquals(15, Traffic.growth((1L shl 32) - 5, 10, false))
        assertEquals("1,74 ГБ", Traffic.gigabytes(1_740_000_000))
        assertEquals("декабрь", Traffic.monthName(java.time.YearMonth.of(2026, 12)))
    }

    @Test fun `ярлык ждёт включения и не принимает старую ошибку за новую`() = kotlinx.coroutines.runBlocking {
        val old = BypassState.Failed("старая")
        assertEquals(BypassState.On(5), flowOf(old, BypassState.Busy, BypassState.On(5)).settled(old))
        assertEquals(old, flowOf(BypassState.Off, BypassState.Busy, old).settled(BypassState.Off))
    }

    @Test fun `версии сравниваются по числам`() {
        assertTrue(Updates.newer("1.10.0", "1.9.9")); assertFalse(Updates.newer("1.0.0", "1.0.0")); assertFalse(Updates.newer("1.0", "1.0.1"))
    }
}
