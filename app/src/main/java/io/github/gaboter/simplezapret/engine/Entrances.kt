package io.github.gaboter.simplezapret.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.ui.MainActivity

/** Включение после перезагрузки телефона. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as App
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED && resumeAfterUpdate(app)) return
        if (app.settings.value.autostart && VpnService.prepare(context) == null) Bypass.start(context)
    }
}

/** Возвращает обход, если он работал до обновления. Honor и другие не будят приложение сами, тогда это делает его открытие. */
fun resumeAfterUpdate(app: App): Boolean {
    if (!app.settings.value.resume) return false
    app.settings.update { it.copy(resume = false) }
    if (VpnService.prepare(app) != null) return false
    Bypass.start(app)
    return true
}

/** Плитка в шторке. */
class BypassTile : TileService() {
    override fun onStartListening() = render()

    override fun onClick() {
        when {
            Bypass.state.value is BypassState.On -> Bypass.stop(this)
            VpnService.prepare(this) == null -> Bypass.start(this)
            else -> {
                val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_IMMUTABLE))
                } else {
                    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                    startActivityAndCollapse(open)
                }
            }
        }
        // состояние меняется не сразу
        android.os.Handler(mainLooper).postDelayed(::render, 1200)
    }

    private fun render() {
        qsTile?.apply {
            state = if (Bypass.state.value is BypassState.On) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
