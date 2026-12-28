package io.github.gaboter.simplezapret.core

/** Маршруты туннеля: весь интернет, кроме домашней сети — иначе пропадут принтеры и телевизоры. */
object Routes {
    data class Cidr(val address: Long, val prefix: Int) {
        val host: String get() = listOf(24, 16, 8, 0).joinToString(".") { (address shr it and 0xff).toString() }
        fun covers(o: Cidr) = o.prefix >= prefix && (o.address xor address) shr (32 - prefix) == 0L
    }

    private fun cidr(s: String): Cidr {
        val (ip, p) = s.split('/')
        return Cidr(ip.split('.').fold(0L) { acc, x -> acc shl 8 or x.toLong() }, p.toInt())
    }

    private val LOCAL = listOf("0.0.0.0/8", "10.0.0.0/8", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12",
        "192.168.0.0/16", "224.0.0.0/3").map(::cidr)

    val public: List<Cidr> by lazy { split(Cidr(0, 0)) }

    private fun split(c: Cidr): List<Cidr> = when {
        LOCAL.any { it.covers(c) } -> emptyList()
        LOCAL.none { c.covers(it) } -> listOf(c)
        else -> split(Cidr(c.address, c.prefix + 1)) + split(Cidr(c.address or (1L shl (31 - c.prefix)), c.prefix + 1))
    }
}
