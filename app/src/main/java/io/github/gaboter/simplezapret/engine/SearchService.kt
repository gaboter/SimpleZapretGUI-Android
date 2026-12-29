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
import io.github.gaboter.simplezapret.core.Services
import io.github.gaboter.simplezapret.core.Stage
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Держит подбор живым, пока приложение свёрнуто, и показывает его ход в уведомлении. */
class SearchService : Service() {
    private val app get() = application as App
    private var watch: Job? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) app.searches.finish() else begin()
        // убитый подбор сам не продолжаем: человек увидит кнопку на экране
        return START_NOT_STICKY
    }

    private fun begin() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Подбор", NotificationManager.IMPORTANCE_LOW))
        nm.cancel(DONE)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, WORK, progress(app.searches.run.value), type)
        if (watch != null) return
        // с погашенным экраном процессор засыпает и замеры врут; отпускаем в onDestroy, срока у подбора нет
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "simplezapret:search").apply { setReferenceCounted(false); acquire() }
        watch = app.scope.launch {
            app.searches.run.collect { run ->
                if (run is SearchRun.Working || run is SearchRun.Paused) {
                    nm.notify(WORK, progress(run))
                    delay(700)      // Android отбрасывает слишком частые обновления
                } else {
                    if (run is SearchRun.Done) nm.notify(DONE, done(run))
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

    private fun progress(run: SearchRun): Notification {
        val p = (run as? SearchRun.Working)?.progress ?: return base("Подбор на паузе", "Продолжится, когда вернётся прежняя сеть")
            .setOngoing(true).setOnlyAlertOnce(true).addAction(0, "Остановить", self(STOP, 4)).build()
        val best = p.best.entries.joinToString("") { (id, f) -> ", " + (if (id == Services.CUSTOM) "сайты" else Services.enabled(emptySet(), emptyList()).firstOrNull { it.id == id }?.title ?: id) + " ${f.score.percent}%" }
        val b = base(if (p.stage == Stage.COMPARE) "Сравниваю с прежней" else "Ищу лучшую стратегию", "Проверено ${p.tried}$best")
        p.part?.let { b.setProgress(100, (it * 100).toInt(), false) }
        if (p.stage != Stage.COMPARE) b.addAction(0, "Остановить", self(STOP, 4))
        return b.setOngoing(true).setOnlyAlertOnce(true).build()
    }

    private fun done(run: SearchRun.Done): Notification {
        val better = run.result.items.filter { it.better }
        return base(if (better.isEmpty()) "Подбор закончен" else "Включена лучшая стратегия",
            if (better.isEmpty()) "Лучше прежней не нашлось" else better.joinToString { "${it.title}: ${it.change}" })
            .setAutoCancel(true).build()
    }

    private fun self(action: String, code: Int) = PendingIntent.getService(this, code,
        Intent(this, SearchService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    companion object {
        const val OPEN = "io.github.gaboter.simplezapret.SEARCH"
        private const val STOP = "stop"
        private const val CHANNEL = "search"
        private const val WORK = 2
        private const val DONE = 3

        fun start(context: Context) = try {
            ContextCompat.startForegroundService(context, Intent(context, SearchService::class.java))
        } catch (e: IllegalStateException) {
            // Android 12+ запрещает службу из фона; подбор тогда идёт, пока открыто приложение
            Journal.add("Подбор без службы: ${e.message}")
        }
    }
}
