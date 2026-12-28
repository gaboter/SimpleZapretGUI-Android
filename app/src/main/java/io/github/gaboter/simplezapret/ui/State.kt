package io.github.gaboter.simplezapret.ui

import io.github.gaboter.simplezapret.core.Detection
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Update
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.TestRun

enum class Route { HOME, TEST, DETECTOR, SETTINGS, STRATEGY, SITES, APPS, SHORTCUT, CUSTOM, JOURNAL, ABOUT, REPORT }

data class AppInfo(val id: String, val name: String)

data class UiState(
    val bypass: BypassState = BypassState.Off,
    /** Сколько секунд работает обход. */
    val uptime: Long = 0,
    val settings: Settings = Settings(),
    val network: Network = Network.WIFI,
    val health: Map<String, Boolean?> = emptyMap(),
    val test: TestRun = TestRun(),
    val detections: List<Detection> = emptyList(),
    val apps: List<AppInfo> = emptyList(),
    val journal: List<String> = emptyList(),
    val version: String = "1.0.0",
    val update: Update = Update.None,
    /** В прошлый раз приложение упало. */
    val crashed: Boolean = false,
    val report: String = "",
    /** Байты через обход за этот месяц. */
    val traffic: Long = 0,
)

/** Всё, что может сделать человек. Пустые действия нужны снимкам экранов. */
open class Actions {
    open fun toggle() {}
    open fun checkHealth() {}
    open fun startTest() {}
    open fun stopTest() {}
    open fun detect(text: String) {}
    /** Новые настройки. Если обход работает, они сразу применяются. */
    open fun settings(change: (Settings) -> Settings) {}
    open fun loadApps() {}
    open fun pinShortcut(app: AppInfo) {}
    open fun copyJournal() {}
    open fun checkUpdate() {}
    open fun installUpdate() {}
    open fun openRepo() {}
    open fun loadReport() {}
    open fun sendReport() {}
    open fun shareReport() {}
    open fun dismissCrash() {}
}
