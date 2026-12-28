package io.github.gaboter.simplezapret.core

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Адреса сайтов через DNS-over-HTTPS: провайдер не видит запросов и не может подменить ответ. */
class Resolver(private val servers: List<String> = SERVERS, private val timeoutMs: Int = 4000) {
    private class Cached(val reply: ByteArray, val until: Long)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val pool = Executors.newCachedThreadPool { Thread(it, "doh").apply { isDaemon = true } }

    /** Сервер, ответивший последним, спрашиваем первым. */
    @Volatile private var preferred = 0

    fun ips(host: String): List<InetAddress> =
        exchange(Dns.query(host))?.let(Dns::answer)?.ips.orEmpty()

    fun systemIps(host: String): List<InetAddress> = try {
        InetAddress.getAllByName(host).filter { it.address.size == 4 }
    } catch (_: Exception) {
        emptyList()
    }

    /** Адрес для проверок: DoH, а если он закрыт — обычный DNS. */
    fun best(host: String): List<InetAddress> = ips(host).ifEmpty { systemIps(host) }

    /** Адреса от всех серверов сразу. Они выдают разные, а DPI режет адреса одного сайта по-разному. */
    fun all(host: String): List<InetAddress> {
        val query = Dns.query(host)
        val found = servers.indices.map { i -> pool.submit<ByteArray?> { ask(i, query) } }
            .mapNotNull { it.get() }.flatMap { Dns.answer(it)?.ips.orEmpty() }
        return (found + systemIps(host)).distinct()
    }

    /** Ответ на готовое DNS-сообщение или null, если ни один сервер не ответил. */
    fun exchange(query: ByteArray): ByteArray? {
        val q = Dns.question(query) ?: return null
        val key = "${q.name}/${q.type}"
        val now = System.nanoTime()
        cache[key]?.takeIf { it.until > now }?.let { return withId(it.reply, query) }

        val done = ExecutorCompletionService<ByteArray?>(pool)
        val order = servers.indices.map { (it + preferred) % servers.size }
        var running = 0
        var reply: ByteArray? = null
        // следующий сервер подключаем, если предыдущий молчит дольше 600 мс
        for (i in order) {
            done.submit { ask(i, query) }
            running++
            val f = done.poll(HEDGE_MS, TimeUnit.MILLISECONDS) ?: continue
            running--
            reply = f.get()
            if (reply != null) break
        }
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (reply == null && running > 0) {
            val f = done.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) ?: break
            running--
            reply = f.get()
        }
        if (reply != null) {
            val a = Dns.answer(reply)
            if (a != null && a.rcode == 0) {
                if (cache.size > 2000) cache.clear()
                cache[key] = Cached(reply, System.nanoTime() + a.ttl.coerceIn(30, 600) * 1_000_000_000L)
            }
        }
        return reply?.let { withId(it, query) }
    }

    fun clear() = cache.clear()

    private fun ask(i: Int, query: ByteArray): ByteArray? = try {
        val c = URL(servers[i]).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/dns-message")
        c.setRequestProperty("Accept", "application/dns-message")
        c.setFixedLengthStreamingMode(query.size)
        c.outputStream.use { it.write(query) }
        val ok = c.responseCode == 200
        val body = (if (ok) c.inputStream else c.errorStream)?.use { it.readBytes() }
        body?.takeIf { ok && it.size >= 12 }?.also { preferred = i }
    } catch (_: Exception) {
        null
    }

    private fun withId(reply: ByteArray, query: ByteArray) = reply.copyOf().also { it[0] = query[0]; it[1] = query[1] }

    companion object {
        private const val HEDGE_MS = 600L

        // по адресам, а не по именам: так не нужен обычный DNS и в TLS не видно имени сервера
        val SERVERS = listOf("https://1.1.1.1/dns-query", "https://8.8.8.8/dns-query", "https://9.9.9.9/dns-query")
    }
}
