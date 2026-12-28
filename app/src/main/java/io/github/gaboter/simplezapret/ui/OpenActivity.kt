package io.github.gaboter.simplezapret.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.engine.Bypass
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.settled
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Ярлык на рабочем столе: включает обход, ждёт его и открывает программу. Сам экран прозрачный. */
class OpenActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) turnOn() else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        if (Bypass.state.value is BypassState.On) return openTarget()
        val ask = VpnService.prepare(this)
        if (ask == null) turnOn() else permission.launch(ask)
    }

    private fun turnOn() {
        val before = Bypass.state.value
        Bypass.start(this)
        lifecycleScope.launch {
            val now = withTimeoutOrNull(10_000) { Bypass.state.settled(before) }
            if (now is BypassState.On) return@launch openTarget()
            // причину покажет главный экран
            toast("Обход не включился")
            startActivity(Intent(this@OpenActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
    }

    private fun openTarget() {
        val target = intent.getStringExtra(TARGET)?.let(packageManager::getLaunchIntentForPackage)
        try {
            if (target != null) startActivity(target) else toast("Программа удалена")
        } catch (_: ActivityNotFoundException) {
            toast("Программа не открывается")
        }
        finish()
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val TARGET = "target"

        /** Просит рабочий стол добавить ярлык. false — рабочий стол так не умеет. */
        fun pin(context: Context, app: AppInfo): Boolean {
            val manager = context.getSystemService(ShortcutManager::class.java)
            if (!manager.isRequestPinShortcutSupported) return false
            val open = Intent(context, OpenActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(TARGET, app.id)
            val shortcut = ShortcutInfo.Builder(context, "open-${app.id}")
                .setShortLabel(app.name).setLongLabel("${app.name} с обходом").setIcon(icon(context, app.id)).setIntent(open).build()
            return try {
                manager.requestPinShortcut(shortcut, null)
            } catch (e: IllegalStateException) {
                Journal.add("Ярлык не добавлен: ${e.message}")
                false
            }
        }

        private fun icon(context: Context, id: String): Icon {
            val drawable = try {
                context.packageManager.getApplicationIcon(id)
            } catch (_: PackageManager.NameNotFoundException) {
                context.packageManager.defaultActivityIcon
            }
            val size = 216
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (drawable is AdaptiveIconDrawable) {
                // слои без маски: форму значка задаёт рабочий стол
                for (layer in listOf(drawable.background, drawable.foreground)) layer?.apply { setBounds(0, 0, size, size); draw(canvas) }
                return Icon.createWithAdaptiveBitmap(bitmap)
            }
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            return Icon.createWithBitmap(bitmap)
        }
    }
}
