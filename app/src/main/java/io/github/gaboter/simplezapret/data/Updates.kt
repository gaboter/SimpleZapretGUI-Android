package io.github.gaboter.simplezapret.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.engine.Bypass
import io.github.gaboter.simplezapret.engine.BypassState
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

sealed interface Update {
    data object None : Update
    data object Checking : Update
    data object Latest : Update
    data class Found(val release: Release) : Update
    data class Loading(val part: Float) : Update
    /** Файл передан Android, дальше решает системное окно. */
    data object Installing : Update
    /** details — в отчёте об ошибке есть разбор. */
    data class Failed(val reason: String, val details: Boolean = false) : Update
}

data class Release(val version: String, val notes: String, val apk: String, val size: Long)

/** Проверка и установка новой версии с GitHub. Подпись APK сверяет сам Android: чужой файл поверх не встанет. */
class Updates(private val app: App, private val current: String) {
    private val mutable = MutableStateFlow<Update>(Update.None)
    val state: StateFlow<Update> = mutable
    private var job: Job? = null
    private val apk = File(app.cacheDir, "update.apk")

    fun check() {
        if (job?.isActive == true) return
        mutable.value = Update.Checking
        job = app.scope.launch(Dispatchers.IO) {
            mutable.value = try {
                val c = open(LATEST)
                if (c.responseCode != 200) throw IOException("GitHub ответил ${c.responseCode}")
                val release = parse(c.inputStream.use { it.readBytes().decodeToString() })
                if (release != null && newer(release.version, current)) Update.Found(release) else Update.Latest
            } catch (e: Exception) {
                Journal.add("Проверка обновлений: ${e.message}")
                Update.Failed("Не удалось связаться с GitHub")
            }
        }
    }

    fun install() {
        val release = (mutable.value as? Update.Found)?.release ?: return
        if (job?.isActive == true) return
        mutable.value = Update.Loading(0f)
        job = app.scope.launch(Dispatchers.IO) {
            val installer = app.packageManager.packageInstaller
            var id = -1
            try {
                val c = open(release.apk)
                if (c.responseCode != 200) throw IOException("GitHub ответил ${c.responseCode}")
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                id = installer.createSession(params)
                // файл остаётся до следующей проверки: по нему разбираем отказ
                var done = 0L
                apk.outputStream().use { out ->
                    c.inputStream.use { inp ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            ensureActive()
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            mutable.value = Update.Loading(done.toFloat() / release.size)
                        }
                    }
                }
                if (done != release.size) throw IOException("файл скачан не полностью")
                installer.openSession(id).use { session ->
                    session.openWrite("update.apk", 0, release.size).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    // после установки Android закроет приложение, а обход надо вернуть
                    val on = Bypass.state.value is BypassState.On
                    app.settings.update { it.copy(resume = on) }
                    mutable.value = Update.Installing
                    session.commit(PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0).intentSender)
                }
            } catch (e: Exception) {
                if (id >= 0) try { installer.abandonSession(id) } catch (_: Exception) { /* уже закрыта */ }
                if (e is CancellationException) throw e
                fail("Не удалось скачать: ${e.message}")
            }
        }
    }

    fun fail(reason: String, details: Boolean = false) {
        app.settings.update { it.copy(resume = false) }
        Journal.add("Обновление: $reason")
        mutable.value = Update.Failed(reason, details)
    }

    /** Android отказал в установке: записываем разбор в отчёт. */
    fun refused(status: Int, legacy: Int, message: String?) {
        val refusal = Refusal.of(status, message)
        if (refusal == Refusal.CANCELLED) return fail(refusal.text)
        val text = try {
            InstallCheck(app).report(refusal, status, legacy, message, apk)
        } catch (e: Exception) {
            "Ответ Android: $status / $legacy, $message\nРазбор не удался: $e"
        }
        app.reports.note(refusal.text, text)
        fail(refusal.text, true)
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "SimpleZapret")
    }

    companion object {
        const val REPO = "https://github.com/gaboter/SimpleZapretGUI-Android"
        private const val LATEST = "https://api.github.com/repos/gaboter/SimpleZapretGUI-Android/releases/latest"

        /** null, если в релизе нет APK. */
        fun parse(text: String): Release? {
            val r = Json.parseToJsonElement(text).jsonObject
            val apk = r.getValue("assets").jsonArray.map { it.jsonObject }.firstOrNull {
                val url = it.getValue("browser_download_url").jsonPrimitive.content
                url.startsWith("$REPO/releases/download/") && url.endsWith(".apk")
            } ?: return null
            return Release(
                r.getValue("tag_name").jsonPrimitive.content.removePrefix("v"),
                (r["body"]?.jsonPrimitive?.content ?: "").takeIf { it != "null" }.orEmpty().trim(),
                apk.getValue("browser_download_url").jsonPrimitive.content,
                apk.getValue("size").jsonPrimitive.long,
            )
        }

        fun newer(a: String, b: String): Boolean {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
                if (d != 0) return d > 0
            }
            return false
        }
    }
}

/** Ответ установщика Android. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                val pending = goAsync()
                app.scope.launch(Dispatchers.IO) {
                    try {
                        app.updates.refused(status, intent.getIntExtra("android.content.pm.extra.LEGACY_STATUS", 0),
                            intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}
