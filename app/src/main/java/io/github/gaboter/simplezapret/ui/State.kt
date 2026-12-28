package io.github.gaboter.simplezapret.ui

import io.github.gaboter.simplezapret.core.Detection
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.TestRun

enum class Route { HOME, TEST, DETECTOR, SETTINGS, STRATEGY, SITES, APPS, CUSTOM, JOURNAL }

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
    val update: String? = null,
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
    open fun copyJournal() {}
    open fun checkUpdate() {}
}
