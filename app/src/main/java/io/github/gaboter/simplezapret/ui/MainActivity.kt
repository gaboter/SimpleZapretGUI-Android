package io.github.gaboter.simplezapret.ui

import android.Manifest
import android.content.ActivityNotFoundException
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
import android.widget.Toast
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
import io.github.gaboter.simplezapret.core.Recipe
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Update
import io.github.gaboter.simplezapret.data.Updates
import io.github.gaboter.simplezapret.engine.Bypass
import io.github.gaboter.simplezapret.engine.BuildService
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.resumeAfterUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val app get() = application as App
    private val apps = MutableStateFlow<List<AppInfo>?>(null)
    private val report = MutableStateFlow("")
    private var reload: Job? = null
    /** Экран, который просит открыть уведомление. */
    private var jump by mutableStateOf<Route?>(null)
    private var building: Set<String> = emptySet()

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) Bypass.start(this)
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askVpn() }
    // без уведомлений подбор тоже идёт, просто его не видно в шторке
    private val buildNotice = registerForActivityResult(ActivityResultContracts.RequestPermission()) { app.builds.start(building) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) follow(intent)
        // пока идёт установка, отметку трогать рано: приложение ещё старое
        if (app.updates.state.value == Update.None) resumeAfterUpdate(app)
        setContent {
            val bypass by Bypass.state.collectAsStateWithLifecycle()
            val settings by app.settings.flow.collectAsStateWithLifecycle()
            val health by app.checks.health.collectAsStateWithLifecycle()
            val test by app.checks.test.collectAsStateWithLifecycle()
            val detections by app.checks.detections.collectAsStateWithLifecycle()
            val journal by Journal.lines.collectAsStateWithLifecycle()
            val appList by apps.collectAsState()
            val found by app.updates.state.collectAsStateWithLifecycle()
            val crashed by app.reports.crashed.collectAsStateWithLifecycle()
            val reportText by report.collectAsState()
            var uptime by remember { mutableLongStateOf(0L) }
            var traffic by remember { mutableLongStateOf(app.traffic.month()) }
            val build by app.builds.run.collectAsStateWithLifecycle()
            val trial by app.checks.trial.collectAsStateWithLifecycle()
            var online by remember { mutableStateOf(Bypass.online(this)) }
            var network by remember { mutableStateOf(Bypass.network(this)) }

            LaunchedEffect(bypass) {
                if (bypass != BypassState.Busy) app.checks.checkHealth()
                while (true) {
                    (bypass as? BypassState.On)?.let { uptime = (SystemClock.elapsedRealtime() - it.since) / 1000 }
                    online = Bypass.online(this@MainActivity)
                    network = Bypass.network(this@MainActivity)
                    traffic = app.traffic.month()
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
                    BuildConfig.VERSION_NAME, found, crashed, reportText, traffic, online, build, trial),
                actions, jump = jump, onJump = { jump = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) { if (intent.action == BuildService.OPEN) jump = Route.BUILD }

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
        override fun startTest(services: Set<String>) = app.checks.startTest(services)
        override fun stopTest() = app.checks.stopTest()
        override fun closeTest() = app.checks.closeTest()
        override fun enableBest() = app.checks.enableBest()
        override fun tryRecipe(recipe: Recipe) = app.checks.tryRecipe(recipe)

        override fun startBuild(services: Set<String>) {
            building = services
            if (Build.VERSION.SDK_INT >= 33 && !allowed(Manifest.permission.POST_NOTIFICATIONS)) {
                buildNotice.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else app.builds.start(services)
        }
        override fun resumeBuild() = app.builds.resume()
        override fun restartBuild() = app.builds.restart()
        override fun stopBuild(keep: Boolean) = app.builds.stop(keep)
        override fun acceptBuild(enable: Boolean) = app.builds.accept(enable)
        override fun closeBuild() = app.builds.close()
        override fun stopDetect() = app.checks.stopDetect()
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
                    packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                        .map { it.activityInfo.applicationInfo }
                        .distinctBy { it.packageName }
                        .filter { it.packageName != packageName }
                        .map { AppInfo(it.packageName, it.loadLabel(packageManager).toString()) }
                        .sortedBy { it.name.lowercase() }
                }
            }
        }

        override fun pinShortcut(app: AppInfo) {
            if (!OpenActivity.pin(this@MainActivity, app)) {
                Toast.makeText(this@MainActivity, "Рабочий стол не разрешает добавлять ярлыки", Toast.LENGTH_LONG).show()
            }
        }

        override fun copyJournal() {
            val text = "SimpleZapret ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                Journal.lines.value.joinToString("\n")
            copy("Журнал", text)
        }

        override fun checkUpdate() {
            // уже найденную версию не теряем, пока человек решает
            if (app.updates.state.value !is Update.Found) app.updates.check()
        }
        override fun installUpdate() = app.updates.install()
        override fun openRepo() = view(Uri.parse(Updates.REPO))

        override fun loadReport() {
            app.scope.launch(Dispatchers.IO) { report.value = app.reports.text() }
        }

        override fun sendReport() {
            copy("Отчёт", report.value)
            view(app.reports.issue())
        }

        override fun shareReport() {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report.value)
            startActivity(Intent.createChooser(send, "Отчёт об ошибке"))
        }

        override fun dismissCrash() = app.reports.seen()
    }

    private fun view(uri: Uri) = try {
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        Journal.add("Нет браузера, чтобы открыть страницу")
    }

    private fun copy(title: String, text: String) =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, text))

    private fun allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun askVpn() {
        val ask = VpnService.prepare(this)
        if (ask == null) Bypass.start(this) else vpnPermission.launch(ask)
    }
}
