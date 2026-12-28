package io.github.gaboter.simplezapret.engine

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit

/** ByeDPI отдельным процессом: упадёт он — приложение останется, а копий можно запустить несколько. */
class ProxyProcess private constructor(private val process: Process, val port: Int) {
    @Volatile private var lastLine = ""
    @Volatile private var stopping = false

    val alive: Boolean get() = process.isAlive
    val error: String get() = lastLine

    private fun drain() = Thread({
        try {
            process.inputStream.bufferedReader().forEachLine { if (it.isNotBlank()) lastLine = it }
        } catch (_: IOException) {
            // процесс остановлен
        }
    }, "byedpi-out").apply { isDaemon = true; start() }

    /** Вызовет блок, если процесс завершился сам, а не через stop(). */
    fun onDeath(block: (Int) -> Unit) {
        Thread({
            val code = process.waitFor()
            if (!stopping) block(code)
        }, "byedpi-watch").apply { isDaemon = true; start() }
    }

    fun stop() {
        stopping = true
        process.destroy()
        if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly()
    }

    companion object {
        /**
         * Сколько ждать ответа сайта, прежде чем пробовать следующую стратегию. С каждой попыткой ожидание растёт
         * на четверть, последняя попытка ждёт без ограничения, поэтому медленная сеть не мешает.
         */
        private const val RESPONSE_MS = 500

        fun freePort(): Int = ServerSocket(0).use { it.localPort }

        /** Запускает и ждёт, пока порт начнёт отвечать. */
        fun start(
            context: Context, port: Int, args: List<String>, dnsPort: Int? = null, blockQuic: Boolean = false,
        ): ProxyProcess {
            val exe = File(context.applicationInfo.nativeLibraryDir, "libbyedpi.so")
            val process = ProcessBuilder(listOf(exe.path) + args).redirectErrorStream(true).apply {
                environment().apply {
                    put("SZG_RESPONSE_MS", "$RESPONSE_MS")
                    if (dnsPort != null) put("SZG_DNS_PORT", "$dnsPort")
                    if (blockQuic) put("SZG_NO_QUIC", "1")
                }
            }.start()
            val p = ProxyProcess(process, port)
            p.drain()
            val deadline = System.nanoTime() + 3_000_000_000L
            while (System.nanoTime() < deadline) {
                if (!p.alive) break
                try {
                    Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 200) }
                    return p
                } catch (_: IOException) {
                    Thread.sleep(20)
                }
            }
            p.stop()
            throw IOException("ByeDPI не запустился" + if (p.error.isEmpty()) "" else ": ${p.error}")
        }
    }
}
