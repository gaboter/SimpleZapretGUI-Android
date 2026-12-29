package io.github.gaboter.simplezapret.core

import java.net.InetAddress

enum class Kind(val title: String, val bypass: Boolean, val detail: String) {
    NONE("Не заблокирован", false, "Сайт открывается и скачивается с нормальной скоростью."),
    DNS("Проблема с DNS", true, "DNS провайдера скрывает или подменяет адрес. Поможет «Защищённый DNS» в настройках."),
    DNS_FAIL("Адрес не найден", false, "Адрес не нашёлся ни через DNS провайдера, ни через защищённый DNS. Проверьте, нет ли опечатки."),
    IP("Блокировка по IP", false, "Адрес не отвечает совсем. Обход не поможет, нужен VPN."),
    IP_OK("IP отвечает", false, "Чтобы проверить блокировку по имени, введите домен."),
    SNI("Блокировка по имени сайта", true, "Соединение рвётся, когда провайдер видит имя сайта. Обход поможет."),
    CUT("Обрыв загрузки", true, "Страница начинает грузиться и обрывается примерно на 16 КБ. Обход поможет."),
    SLOW("Замедление", true, "Скорость искусственно снижена. Обход поможет."),
    HTTP("Подмена страницы", true, "Провайдер отправляет на свою страницу. Обход поможет."),
    TLS("Ошибка сертификата", false, "Похоже на подмену трафика. Обход, скорее всего, не поможет."),
    UNKNOWN("Не удалось определить", false, "Проверьте интернет и попробуйте ещё раз."),
}

data class Detection(
    val host: String,
    val kind: Kind? = null,          // null — ещё проверяется
    val notes: List<String> = emptyList(),
    val withBypass: Boolean? = null, // открылся ли сайт через обход
    val stopped: Boolean = false,    // проверку с обходом прервал человек
)

/**
 * Определяет, как провайдер ограничивает сайт. Проблема с DNS не останавливает проверку: ограничения
 * складываются, поэтому дальше идём по адресу из DoH.
 */
class Detector(private val net: Net) {
    /** Всё, что ходит в сеть, — чтобы проверить логику без неё. */
    interface Net {
        fun systemIps(host: String): List<InetAddress>
        fun dohIps(host: String): List<InetAddress>
        fun tcpOpen(ip: InetAddress): Boolean
        fun https(host: String, ip: InetAddress, body: Int): Code
        fun speed(host: String, ip: InetAddress): Probe.Speed?
        /** Скорость до контрольного сайта в байтах в секунду. */
        fun controlRate(): Double?
        fun httpRedirect(host: String, ip: InetAddress): String?
    }

    fun detect(host: String): Detection {
        val notes = mutableListOf<String>()
        val isIp = Hosts.isIp(host)
        val system = if (isIp) listOf(InetAddress.getByName(host)) else net.systemIps(host)
        val doh = if (isIp) emptyList() else net.dohIps(host)
        val dnsBad = when {
            isIp -> false
            system.isEmpty() -> doh.isNotEmpty()
            else -> doh.isNotEmpty() && system.none { it in doh } && system.take(2).none(net::tcpOpen)
        }
        if (dnsBad) notes += if (system.isEmpty()) "DNS провайдера не отдаёт адрес." else "DNS провайдера подменяет адрес."

        val candidates = if (dnsBad) doh else (doh + system).distinct()
        if (candidates.isEmpty()) return Detection(host, Kind.DNS_FAIL)
        val ip = candidates.take(4).firstOrNull(net::tcpOpen) ?: return Detection(host, Kind.IP, notes)
        if (isIp) return Detection(host, Kind.IP_OK)

        fun result(kind: Kind) = Detection(host, if (kind == Kind.NONE && dnsBad) Kind.DNS else kind, notes)

        // сброс бывает случайным, поэтому блокировкой считаем только повторившийся
        val page = twice { net.https(host, ip, Probe.PAGE) }
        when (page) {
            Code.OK -> Unit
            Code.CUT -> return result(Kind.CUT)
            Code.RESET, Code.TIMEOUT -> return result(Kind.SNI)
            Code.CERT, Code.TLS -> return result(Kind.TLS)
            else -> return result(Kind.UNKNOWN)
        }
        val speed = net.speed(host, ip)
        if (speed != null && !speed.finished && speed.bytes < SPEED_CAP && speed.rate < SLOW_RATE) {
            val control = net.controlRate()
            val now = "Скорость ${kb(speed.rate)} КБ/с"
            if (control != null && control >= CONTROL_RATE) {
                notes += "$now при ${kb(control)} КБ/с у контрольного сайта."
                return result(Kind.SLOW)
            }
            if (control == null && speed.rate < VERY_SLOW_RATE) {
                notes += "$now."
                return result(Kind.SLOW)
            }
        }
        net.httpRedirect(host, ip)?.let {
            notes += "Отправляет на $it."
            return result(Kind.HTTP)
        }
        return result(Kind.NONE)
    }

    private inline fun twice(check: () -> Code): Code = check().let { if (it == Code.OK) it else check() }
    private fun kb(v: Double) = (v / 1024).toInt()

    companion object {
        const val SPEED_CAP = 160 * 1024
        const val SLOW_RATE = 40.0 * 1024
        const val VERY_SLOW_RATE = 25.0 * 1024
        const val CONTROL_RATE = 120.0 * 1024
    }
}
