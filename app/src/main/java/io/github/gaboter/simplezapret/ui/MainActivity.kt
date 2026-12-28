package io.github.gaboter.simplezapret.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.BuildConfig
import io.github.gaboter.simplezapret.core.Hosts
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Updates
import io.github.gaboter.simplezapret.engine.Bypass
import io.github.gaboter.simplezapret.engine.BypassState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val app get() = application as App
    private val apps = MutableStateFlow<List<AppInfo>>(emptyList())
    private val update = MutableStateFlow<Updates.Result?>(null)
    private var reload: Job? = null

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) Bypass.start(this)
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askVpn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        setContent {
            val bypass by Bypass.state.collectAsStateWithLifecycle()
            val settings by app.settings.flow.collectAsStateWithLifecycle()
            val health by app.checks.health.collectAsStateWithLifecycle()
            val test by app.checks.test.collectAsStateWithLifecycle()
            val detections by app.checks.detections.collectAsStateWithLifecycle()
            val journal by Journal.lines.collectAsStateWithLifecycle()
            val appList by apps.collectAsState()
            val found by update.collectAsState()
            var uptime by remember { mutableLongStateOf(0L) }
            var network by remember { mutableStateOf(Bypass.network(this)) }

            LaunchedEffect(bypass) {
                if (bypass != BypassState.Busy) app.checks.checkHealth()
                while (true) {
                    (bypass as? BypassState.On)?.let { uptime = (SystemClock.elapsedRealtime() - it.since) / 1000 }
                    network = Bypass.network(this@MainActivity)
                    delay(1000)
                }
            }
            LaunchedEffect(test.running) {
                // автотест длится пару минут: погасший экран его бы притормозил
                if (test.running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            AppScreen(
                UiState(bypass, uptime, settings, network, health, test, detections, appList, journal,
                    BuildConfig.VERSION_NAME, found?.text),
                actions,
            )
        }
    }

    private val actions = object : Actions() {
        override fun toggle() {
            when (Bypass.state.value) {
                is BypassState.On, BypassState.Busy -> Bypass.stop(this@MainActivity)
                else -> if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS) &&
                    VpnService.prepare(this@MainActivity) != null
                ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS) else askVpn()
            }
        }

        override fun checkHealth() = app.checks.checkHealth()
        override fun startTest() = app.checks.startTest()
        override fun stopTest() = app.checks.stopTest()
        override fun detect(text: String) = app.checks.detect(Hosts.parse(text).take(20))

        override fun settings(change: (Settings) -> Settings) {
            app.settings.update(change)
            // несколько переключений подряд применяем одним перезапуском
            reload?.cancel()
            reload = app.scope.launch { delay(800); Bypass.reload(app) }
        }

        override fun loadApps() {
            app.scope.launch {
                apps.value = withContext(Dispatchers.IO) {
                    packageManager.getInstalledApplications(0)
                        .filter { it.packageName != packageName && packageManager.getLaunchIntentForPackage(it.packageName) != null }
                        .map { AppInfo(it.packageName, it.loadLabel(packageManager).toString()) }
                        .sortedBy { it.name.lowercase() }
                }
            }
        }

        override fun copyJournal() {
            val text = "SimpleZapret ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                Journal.lines.value.joinToString("\n")
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Журнал", text))
        }

        override fun checkUpdate() {
            update.value?.page?.let {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it)))
                return
            }
            update.value = Updates.Result("Проверяю")
            app.scope.launch { update.value = withContext(Dispatchers.IO) { Updates.check(BuildConfig.VERSION_NAME) } }
        }
    }

    private fun allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun askVpn() {
        val ask = VpnService.prepare(this)
        if (ask == null) Bypass.start(this) else vpnPermission.launch(ask)
    }
}
