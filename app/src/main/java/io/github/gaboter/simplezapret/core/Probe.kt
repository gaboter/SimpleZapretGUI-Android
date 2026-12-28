package io.github.gaboter.simplezapret.core

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class Code(val text: String) {
    OK("открывается"),
    CUT("обрыв после 16 КБ"),
    TIMEOUT("нет ответа"),
    RESET("сброс соединения"),
    TLS("ошибка TLS"),
    CERT("чужой сертификат"),
    DNS("нет адреса"),
    UNSUPPORTED("версия TLS не поддерживается"),
    ERROR("ошибка");

    /** От стратегии не зависит, в оценку не идёт. */
    val neutral get() = this == DNS || this == UNSUPPORTED || this == CERT
}

/** Открывает сайт так же, как это делает приложение: TCP, TLS с именем сайта, запрос страницы. */
class Probe(private val timeoutMs: Int = 5000) {

    /**
     * @param proxyPort порт ByeDPI или null, чтобы идти напрямую
     * @param tls версия TLS или null для обычного согласования
     * @param body сколько байт страницы прочитать; 0 — хватит первых байт ответа
     */
    fun https(host: String, ip: InetAddress, proxyPort: Int?, tls: String? = null, body: Int = 0): Code = try {
        connect(ip, 443, proxyPort).use { raw ->
            tls(raw, host, tls).use { s -> request(s, host, body) }
        }
    } catch (e: Exception) {
        classify(e)
    }

    fun tcpOpen(ip: InetAddress, port: Int = 443): Boolean = try {
        connect(ip, port, null).use { true }
    } catch (_: IOException) {
        false
    }

    data class Speed(val bytes: Int, val seconds: Double, val finished: Boolean) {
        val rate get() = bytes / seconds
    }

    /** Качает не больше cap байт и не дольше budget секунд. null — не удалось подключиться. */
    fun speed(host: String, ip: InetAddress, path: String = "/", cap: Int = 160 * 1024, budget: Double = 3.0): Speed? = try {
        connect(ip, 443, null).use { raw ->
            tls(raw, host, null).use { s ->
                s.outputStream.write(get(host, path))
                s.soTimeout = 1000
                var got = 0
                var finished = false
                val start = System.nanoTime()
                fun spent() = (System.nanoTime() - start) / 1e9
                val buf = ByteArray(8192)
                try {
                    while (got < cap && spent() < budget) {
                        val n = s.inputStream.read(buf)
                        if (n < 0) { finished = true; break }
                        got += n
                    }
                } catch (_: IOException) {
                    // пауза или обрыв: считаем то, что успели
                }
                Speed(got, spent().coerceAtLeast(0.001), finished)
            }
        }
    } catch (_: Exception) {
        null
    }

    /** Чужой адрес, на который отправляет обычный HTTP, — страница-заглушка провайдера. */
    fun httpRedirect(host: String, ip: InetAddress): String? = try {
        connect(ip, 80, null).use { s ->
            s.outputStream.write(get(host, "/"))
            val head = readHead(s.inputStream)
            if (head.status !in 300..399) null
            else Hosts.clean(head.headers["location"].orEmpty())?.takeIf { host !in it && it !in host }
        }
    } catch (_: IOException) {
        null
    }

    private fun connect(ip: InetAddress, port: Int, proxyPort: Int?): Socket {
        val s = Socket()
        try {
            s.soTimeout = timeoutMs
            s.tcpNoDelay = true
            if (proxyPort == null) {
                s.connect(InetSocketAddress(ip, port), timeoutMs)
            } else {
                s.connect(InetSocketAddress("127.0.0.1", proxyPort), timeoutMs)
                socks(s, ip, port)
            }
            return s
        } catch (e: Exception) {
            s.close()
            throw e
        }
    }

    private fun socks(s: Socket, ip: InetAddress, port: Int) {
        val out = s.outputStream
        val inp = s.inputStream
        out.write(byteArrayOf(5, 1, 0))
        if (readFully(inp, 2)[1].toInt() != 0) throw IOException("socks auth")
        out.write(byteArrayOf(5, 1, 0, 1) + ip.address + byteArrayOf((port shr 8).toByte(), port.toByte()))
        val r = readFully(inp, 4)
        if (r[1].toInt() != 0) throw SocketTimeoutException("socks ${r[1]}")
        readFully(inp, if (r[3].toInt() == 4) 18 else 6)
    }

    private fun tls(raw: Socket, host: String, version: String?): SSLSocket {
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 443, true) as SSLSocket
        if (version != null) {
            if (version !in s.supportedProtocols) throw UnsupportedTls()
            s.enabledProtocols = arrayOf(version)
        }
        s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        s.startHandshake()
        return s
    }

    private fun request(s: SSLSocket, host: String, body: Int): Code {
        s.outputStream.write(get(host, "/"))
        val head = readHead(s.inputStream)
        val length = head.headers["content-length"]?.toLongOrNull()
        var got = 0L
        val buf = ByteArray(4096)
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        try {
            while (got < body) {
                if (System.nanoTime() > deadline) return if (got >= 8 * 1024) Code.CUT else Code.TIMEOUT
                val n = s.inputStream.read(buf)
                if (n < 0) break
                got += n
            }
        } catch (e: IOException) {
            // начал отдавать страницу и замолчал — так ТСПУ обрывает соединение после 16–20 КБ
            return if (got >= 8 * 1024 && (length == null || length > got)) Code.CUT else classify(e)
        }
        return Code.OK
    }

    private class Head(val status: Int, val headers: Map<String, String>)

    private fun readHead(inp: InputStream): Head {
        val sb = StringBuilder()
        while (!sb.endsWith("\r\n\r\n") && sb.length < 32 * 1024) {
            val c = inp.read()
            if (c < 0) break
            sb.append(c.toChar())
        }
        if (!sb.startsWith("HTTP/")) throw SocketException("Connection reset")
        val lines = sb.split("\r\n")
        return Head(
            lines[0].split(' ').getOrNull(1)?.toIntOrNull() ?: 0,
            lines.drop(1).filter { ':' in it }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() },
        )
    }

    private fun get(host: String, path: String) = ("GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Mozilla/5.0 (Linux; Android 14) " +
        "AppleWebKit/537.36 Chrome/143.0 Mobile Safari/537.36\r\nAccept: */*\r\nAccept-Encoding: identity\r\n" +
        "Connection: close\r\n\r\n").toByteArray()

    private fun readFully(inp: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var i = 0
        while (i < n) {
            val r = inp.read(b, i, n - i)
            if (r < 0) throw SocketException("Connection reset")
            i += r
        }
        return b
    }

    private class UnsupportedTls : IOException()

    companion object {
        /** TLS 1.3 есть с Android 10. */
        val hasTls13: Boolean by lazy {
            (SSLSocketFactory.getDefault() as SSLSocketFactory).supportedCipherSuites.contains("TLS_AES_128_GCM_SHA256")
        }

        const val TLS12 = "TLSv1.2"
        const val TLS13 = "TLSv1.3"
        const val PAGE = 40 * 1024

        fun classify(e: Throwable): Code {
            val chain = generateSequence(e) { it.cause }.take(8).toList()
            val text = chain.joinToString(" ") { it.message.orEmpty() }.lowercase()
            return when {
                e is UnsupportedTls -> Code.UNSUPPORTED
                "protocol_version" in text || "unsupported protocol" in text || "protocol version" in text -> Code.UNSUPPORTED
                chain.any { it is SocketTimeoutException } || "timed out" in text || "timeout" in text -> Code.TIMEOUT
                chain.any { it is CertificateException || it is SSLPeerUnverifiedException } -> Code.CERT
                "reset" in text || "connection closed" in text || "broken pipe" in text ||
                    "closed by peer" in text || "terminated the handshake" in text || "abort" in text -> Code.RESET
                chain.any { it is java.io.EOFException } -> Code.RESET
                e is SSLException -> Code.TLS
                else -> Code.ERROR
            }
        }
    }
}
