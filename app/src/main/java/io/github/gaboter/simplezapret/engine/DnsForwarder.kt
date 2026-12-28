package io.github.gaboter.simplezapret.engine

import io.github.gaboter.simplezapret.core.Dns
import io.github.gaboter.simplezapret.core.Resolver
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Отвечает на DNS-запросы приложений: сам спрашивает DoH, а если он закрыт — обычный DNS. */
class DnsForwarder(private val resolver: Resolver, private val secure: Boolean) {
    private val socket = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
    private val pool = ThreadPoolExecutor(16, 16, 30, TimeUnit.SECONDS, LinkedBlockingQueue(512)) { r ->
        Thread(r, "dns").apply { isDaemon = true }
    }.apply {
        allowCoreThreadTimeOut(true)
        // при наплыве запросов старые бросаем: приложение всё равно спросит ещё раз
        rejectedExecutionHandler = ThreadPoolExecutor.DiscardOldestPolicy()
    }
    val port: Int get() = socket.localPort

    fun start() {
        Thread({
            val buf = ByteArray(4096)
            while (!socket.isClosed) {
                val p = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(p)
                } catch (_: IOException) {
                    continue
                }
                val query = p.data.copyOf(p.length)
                val from = p.socketAddress
                pool.execute {
                    val reply = answer(query) ?: return@execute
                    try {
                        socket.send(DatagramPacket(reply, reply.size, from))
                    } catch (_: IOException) {
                        // туннель уже закрыт
                    }
                }
            }
        }, "dns-in").apply { isDaemon = true; start() }
    }

    internal fun answer(query: ByteArray): ByteArray? {
        val q = Dns.question(query) ?: return null
        // IPv6 в туннеле нет. HTTPS-записи включают ECH, а его провайдеры блокируют вместе с сайтом
        if (q.type == Dns.AAAA || q.type == Dns.HTTPS || q.type == Dns.SVCB) return Dns.reply(query, q)
        if (secure) resolver.exchange(query)?.let { return it }
        if (q.type != Dns.A) return Dns.reply(query, q)
        val ips = resolver.systemIps(q.name)
        return if (ips.isEmpty()) Dns.reply(query, q, rcode = SERVFAIL) else Dns.reply(query, q, ips)
    }

    fun stop() {
        socket.close()
        pool.shutdownNow()
    }

    private companion object { const val SERVFAIL = 2 }
}
