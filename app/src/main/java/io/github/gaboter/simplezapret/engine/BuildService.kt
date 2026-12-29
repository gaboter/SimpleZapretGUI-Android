package io.github.gaboter.simplezapret.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.R
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Держит автоподбор живым, пока приложение свёрнуто, и показывает его ход в уведомлении. */
class BuildService : Service() {
    private val app get() = application as App
    private var watch: Job? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> app.builds.stop(keep = true)
            ENABLE -> {
                app.builds.accept(enable = true)
                getSystemService(NotificationManager::class.java).cancel(DONE)
                if (watch == null) stopSelf()
            }
            else -> begin()
        }
        // убитый подбор сам не продолжаем: человек увидит кнопку на экране
        return START_NOT_STICKY
    }

    private fun begin() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Автоподбор", NotificationManager.IMPORTANCE_LOW))
        nm.cancel(DONE)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, WORK, progress(app.builds.run.value), type)
        if (watch != null) return
        // с погашенным экраном процессор засыпает и замеры врут; срок на случай, если подбор зависнет
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "simplezapret:build").apply { setReferenceCounted(false); acquire(LIMIT) }
        watch = app.scope.launch {
            app.builds.run.collect { run ->
                if (run is BuildRun.Working || run is BuildRun.Paused) {
                    nm.notify(WORK, progress(run))
                    delay(700)      // Android отбрасывает слишком частые обновления
                } else {
                    if (run is BuildRun.Done) nm.notify(DONE, done(run))
                    finish()
                }
            }
        }
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        watch?.cancel()
        wake?.release()
        super.onDestroy()
    }

    private fun base(title: String, text: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_status).setContentTitle(title).setContentText(text)
        .setContentIntent(PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java)
            .setAction(OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))

    private fun progress(run: BuildRun): Notification {
        val p = (run as? BuildRun.Working)?.progress
        val b = if (p == null) base("Автоподбор на паузе", "Продолжится, когда вернётся прежняя сеть")
        else base("Автоподбор, этап ${p.stage.ordinal + 1} из 5", listOfNotNull(p.stage.title, p.notes[p.stage]).joinToString(": "))
            .setProgress(100, (p.part * 100).toInt(), false)
        return b.setOngoing(true).setOnlyAlertOnce(true).addAction(0, "Остановить", self(STOP, 4)).build()
    }

    private fun done(run: BuildRun.Done): Notification {
        val better = run.result.items.filter { it.better }
        if (better.isEmpty()) return base("Автоподбор закончен", "Прежняя стратегия осталась").setAutoCancel(true).build()
        return base("Стратегия собрана", better.joinToString { "${it.title}: было ${it.before.percent}%, стало ${it.after.percent}%" })
            .setAutoCancel(true).addAction(0, "Включить", self(ENABLE, 5)).build()
    }

    private fun self(action: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, BuildService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val OPEN = "io.github.gaboter.simplezapret.BUILD"
        private const val STOP = "stop"
        private const val ENABLE = "enable"
        private const val CHANNEL = "build"
        private const val WORK = 2
        private const val DONE = 3
        private const val LIMIT = 40 * 60_000L

        fun start(context: Context) = try {
            ContextCompat.startForegroundService(context, Intent(context, BuildService::class.java))
        } catch (e: IllegalStateException) {
            // Android 12+ запрещает службу из фона; подбор тогда идёт, пока открыто приложение
            Journal.add("Автоподбор без службы: ${e.message}")
        }
    }
}
