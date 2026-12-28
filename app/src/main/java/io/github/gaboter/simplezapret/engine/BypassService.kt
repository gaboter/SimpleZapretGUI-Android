package io.github.gaboter.simplezapret.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import hev.htproxy.TProxyService
import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.R
import io.github.gaboter.simplezapret.core.Routes
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Traffic
import io.github.gaboter.simplezapret.ui.MainActivity
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import android.net.Network as AndroidNetwork

/** Туннель: приложения → VPN-интерфейс → hev-socks5-tunnel → ByeDPI → сайт напрямую. */
class BypassService : VpnService() {
    // всё включение и выключение идёт в одном потоке, поэтому шаги не пересекаются
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "bypass") }
    private val tunnel by lazy { TProxyService() }
    private var tun: ParcelFileDescriptor? = null
    private var dns: DnsForwarder? = null
    private var proxy: ProxyProcess? = null
    private var port = 0
    private var countedSent = 0L
    private var countedReceived = 0L
    private var counter: Job? = null
    private var network = Network.WIFI
    private val restarts = ArrayDeque<Long>()
    private var callback: ConnectivityManager.NetworkCallback? = null

    private val app get() = application as App

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> worker.execute { shutdown(BypassState.Off) }
            RELOAD -> worker.execute { if (tun != null) reload() }
            else -> {      // кнопка, перезагрузка телефона или «постоянный VPN» в настройках Android
                foreground()
                worker.execute(::launch)
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        // пользователь включил другой VPN или отозвал разрешение
        Journal.add("Android отключил обход: включён другой VPN или отозвано разрешение")
        worker.execute { shutdown(BypassState.Off) }
    }

    override fun onDestroy() {
        worker.execute { release() }
        worker.shutdown()
        if (Bypass.state.value !is BypassState.Failed) Bypass.mutable.value = BypassState.Off
        super.onDestroy()
    }

    private fun launch() {
        if (tun != null) return
        Bypass.mutable.value = BypassState.Busy
        try {
            network = Bypass.network(this)
            port = ProxyProcess.freePort()
            startProxy()
            openTunnel()
            watchNetwork()
            countTraffic()
            Bypass.mutable.value = BypassState.On(SystemClock.elapsedRealtime())
            Journal.add("Обход включён, ${network.title}, стратегия: ${app.settings.value.strategyTitle}")
        } catch (e: Exception) {
            Journal.add("Не удалось включить обход: ${e.message}")
            app.reports.record("Не удалось включить обход", e)
            shutdown(BypassState.Failed(e.message ?: "Не удалось включить обход"))
        }
    }

    private fun startProxy() {
        val s = app.settings.value
        val forwarder = dns ?: DnsForwarder(app.resolver, s.secureDns).also { it.start(); dns = it }
        val started = ProxyProcess.start(this, port, Launcher.command(s, network, port, filesDir), forwarder.port, s.blockQuic)
        proxy = started
        started.onDeath { code -> worker.execute { if (proxy === started) revive(code, started.error) } }
    }

    /** ByeDPI упал: поднимаем на том же порту, туннель этого не замечает. */
    private fun revive(code: Int, error: String) {
        if (tun == null) return
        val now = SystemClock.elapsedRealtime()
        restarts.addLast(now)
        while (restarts.first() < now - 60_000) restarts.removeFirst()
        Journal.add("ByeDPI остановился (код $code) $error")
        if (restarts.size > 5) {
            shutdown(BypassState.Failed("ByeDPI не запускается. Попробуйте другую стратегию"))
            return
        }
        try {
            startProxy()
        } catch (e: Exception) {
            shutdown(BypassState.Failed(e.message ?: "ByeDPI не запускается"))
        }
    }

    private fun reload() {
        proxy?.stop()
        proxy = null
        dns?.stop()
        dns = null
        try {
            startProxy()
            // список приложений задаётся при создании интерфейса
            openTunnel()
            Journal.add("Настройки применены")
        } catch (e: Exception) {
            shutdown(BypassState.Failed(e.message ?: "Не удалось применить настройки"))
        }
    }

    private fun openTunnel() {
        val s = app.settings.value
        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(MTU)
            .addAddress(ADDRESS, 30)
            .addDnsServer(DNS)
            .addRoute(DNS, 32)
            .setConfigureIntent(openApp())
        Routes.public.forEach { builder.addRoute(it.host, it.prefix) }
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        // свои соединения идут мимо туннеля, иначе ByeDPI зациклится сам на себя
        for (app in s.excludedApps + packageName) {
            try {
                builder.addDisallowedApplication(app)
            } catch (_: PackageManager.NameNotFoundException) {
                // приложение удалили
            }
        }
        stopTunnel()
        val fresh = builder.establish() ?: throw IllegalStateException("Нет разрешения на VPN")
        tun?.close()
        tun = fresh
        val config = File(filesDir, "tunnel.yml").apply { writeText(tunnelConfig(port)) }
        check(tunnel.TProxyStartService(config.path, fresh.fd)) { "Туннель не запустился" }
    }

    /** Счётчик туннеля обнуляется при каждом запуске, поэтому перед остановкой забираем остаток. */
    private fun stopTunnel() {
        if (!tunnel.TProxyIsRunning()) return
        count()
        tunnel.TProxyStopService()
        countedSent = 0
        countedReceived = 0
    }

    private fun count() {
        if (tun == null || !tunnel.TProxyIsRunning()) return
        val stats = tunnel.TProxyGetStats()
        val sent = stats[1]
        val received = stats[3]
        val wide = Process.is64Bit()
        app.traffic.add(Traffic.growth(countedSent, sent, wide) + Traffic.growth(countedReceived, received, wide))
        countedSent = sent
        countedReceived = received
    }

    private fun countTraffic() {
        counter = app.scope.launch {
            var ticks = 0
            while (isActive) {
                delay(3000)
                if (worker.isShutdown) break
                val save = ++ticks % 20 == 0
                worker.execute {
                    count()
                    if (save) app.traffic.save()
                }
            }
        }
    }

    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: AndroidNetwork) = changed()
            override fun onLost(n: AndroidNetwork) = changed()
            private fun changed() {
                if (!worker.isShutdown) worker.execute(::networkChanged)
            }
        }.also { cm.registerNetworkCallback(request, it) }
    }

    private fun networkChanged() {
        if (tun == null) return
        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm.activeNetwork == null) return
        val now = Bypass.network(this)
        if (now == network) return
        network = now
        app.resolver.clear()
        Journal.add("Сеть сменилась: ${now.title}")
        // новый процесс начинает с чистой памятью о том, какие адреса не открывались
        proxy?.stop()
        proxy = null
        try {
            startProxy()
        } catch (e: Exception) {
            shutdown(BypassState.Failed(e.message ?: "ByeDPI не запускается"))
        }
    }

    private fun release() {
        callback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        callback = null
        counter?.cancel()
        counter = null
        if (tun != null) {
            stopTunnel()
            app.traffic.save()
        }
        tun?.close()
        tun = null
        proxy?.stop()
        proxy = null
        dns?.stop()
        dns = null
    }

    private fun shutdown(state: BypassState) {
        val was = tun != null
        release()
        if (was && state == BypassState.Off) Journal.add("Обход выключен")
        Bypass.mutable.value = state
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun foreground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Обход включён", NotificationManager.IMPORTANCE_LOW))
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, notification(), type)
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_status)
        .setContentTitle("Обход работает")
        .setContentText("Трафик не идёт через чужие серверы")
        .setContentIntent(openApp())
        .setOngoing(true)
        .addAction(0, "Отключить", PendingIntent.getService(this, 1,
            Intent(this, BypassService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    private fun openApp(): PendingIntent = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val START = "start"
        const val STOP = "stop"
        const val RELOAD = "reload"
        private const val CHANNEL = "bypass"
        private const val ADDRESS = "10.111.222.1"
        private const val DNS = "10.111.222.2"

        /** Большой MTU: первый пакет TLS приходит в ByeDPI целиком, и имя сайта в нём видно. */
        private const val MTU = 8500

        fun tunnelConfig(port: Int) = """
            tunnel:
              mtu: $MTU
              ipv4: $ADDRESS
            socks5:
              port: $port
              address: 127.0.0.1
              udp: 'udp'
            misc:
              connect-timeout: 15000
              tcp-read-write-timeout: 7200000
              udp-read-write-timeout: 120000
              log-level: error
        """.trimIndent() + "\n"
    }
}
