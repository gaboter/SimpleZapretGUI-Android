package io.github.gaboter.simplezapret.core

import java.io.ByteArrayOutputStream
import java.net.InetAddress

/** Разбор и сборка DNS-сообщений: ровно столько, сколько нужно пересыльщику. */
object Dns {
    const val A = 1
    const val AAAA = 28
    const val HTTPS = 65
    const val SVCB = 64

    data class Question(val name: String, val type: Int, val end: Int)

    fun question(msg: ByteArray): Question? {
        if (msg.size < 17 || u16(msg, 4) != 1) return null
        val name = StringBuilder()
        var i = 12
        while (true) {
            val len = msg.getOrNull(i)?.toInt()?.and(0xff) ?: return null
            if (len == 0) break
            if (len > 63 || i + 1 + len >= msg.size) return null
            if (name.isNotEmpty()) name.append('.')
            name.append(String(msg, i + 1, len, Charsets.ISO_8859_1))
            i += 1 + len
        }
        if (i + 5 > msg.size) return null
        return Question(name.toString().lowercase(), u16(msg, i + 1), i + 5)
    }

    fun query(host: String, type: Int = A, id: Int = 0): ByteArray {
        val out = ByteArrayOutputStream()
        out.u16(id); out.u16(0x0100); out.u16(1); out.u16(0); out.u16(0); out.u16(0)
        for (part in host.split('.')) {
            out.write(part.length)
            out.write(part.toByteArray(Charsets.ISO_8859_1))
        }
        out.write(0); out.u16(type); out.u16(1)
        return out.toByteArray()
    }

    /** Ответ на запрос. Пустой список адресов — «такой записи нет», приложения сразу идут по IPv4. */
    fun reply(query: ByteArray, q: Question, ips: List<InetAddress> = emptyList(), ttl: Int = 60, rcode: Int = 0): ByteArray {
        val v4 = ips.map { it.address }.filter { it.size == 4 }
        val out = ByteArrayOutputStream()
        out.write(query, 0, 2)
        out.u16(0x8180 or rcode); out.u16(1); out.u16(v4.size); out.u16(0); out.u16(0)
        out.write(query, 12, q.end - 12)
        for (ip in v4) {
            out.u16(0xc00c); out.u16(A); out.u16(1); out.u16(0); out.u16(ttl); out.u16(4)
            out.write(ip)
        }
        return out.toByteArray()
    }

    class Answer(val ips: List<InetAddress>, val ttl: Int, val rcode: Int)

    fun answer(msg: ByteArray): Answer? {
        val q = question(msg) ?: return null
        val ips = mutableListOf<InetAddress>()
        var ttl = 3600
        var i = q.end
        repeat(u16(msg, 6)) {
            i = skipName(msg, i) ?: return null
            if (i + 10 > msg.size) return null
            val type = u16(msg, i)
            val t = (u16(msg, i + 4) shl 16) or u16(msg, i + 6)
            val len = u16(msg, i + 8)
            i += 10
            if (i + len > msg.size) return null
            if (t in 0..ttl) ttl = t
            if (type == A && len == 4) ips += InetAddress.getByAddress(msg.copyOfRange(i, i + 4))
            i += len
        }
        return Answer(ips, ttl, u16(msg, 2) and 0xf)
    }

    private fun skipName(msg: ByteArray, start: Int): Int? {
        var i = start
        while (i < msg.size) {
            val len = msg[i].toInt() and 0xff
            if (len == 0) return i + 1
            if (len and 0xc0 == 0xc0) return i + 2
            i += 1 + len
        }
        return null
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff)
    private fun ByteArrayOutputStream.u16(v: Int) { write(v shr 8 and 0xff); write(v and 0xff) }
}
