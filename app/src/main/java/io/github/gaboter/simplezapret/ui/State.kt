package io.github.gaboter.simplezapret.ui

import io.github.gaboter.simplezapret.core.Detection
import io.github.gaboter.simplezapret.core.Recipe
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Update
import io.github.gaboter.simplezapret.engine.SearchRun
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.Trial

enum class Route { HOME, STRATEGIES, DETECTOR, SETTINGS, SEARCH, STRATEGY, CUSTOM, SITES, APPS, SHORTCUT, JOURNAL, ABOUT, REPORT }

data class AppInfo(val id: String, val name: String)

data class UiState(
    val bypass: BypassState = BypassState.Off,
    /** Сколько секунд работает обход. */
    val uptime: Long = 0,
    val settings: Settings = Settings(),
    val network: Network = Network.WIFI,
    val health: Map<String, Boolean?> = emptyMap(),
    val detections: List<Detection> = emptyList(),
    /** null — список ещё читается. */
    val apps: List<AppInfo>? = null,
    val journal: List<String> = emptyList(),
    val version: String = "1.0.0",
    val update: Update = Update.None,
    /** В прошлый раз приложение упало. */
    val crashed: Boolean = false,
    val report: String = "",
    /** Байты через обход за этот месяц. */
    val traffic: Long = 0,
    val online: Boolean = true,
    val search: SearchRun = SearchRun.Idle,
    val trial: Trial? = null,
)

/** Всё, что может сделать человек. Пустые действия нужны снимкам экранов. */
open class Actions {
    open fun toggle() {}
    open fun checkHealth() {}
    open fun tryRecipe(recipe: Recipe) {}
    open fun startSearch() {}
    open fun resumeSearch() {}
    /** Хватит искать, включить лучшее из найденного. */
    open fun finishSearch() {}
    open fun cancelSearch() {}
    open fun closeSearch() {}
    open fun detect(text: String) {}
    open fun stopDetect() {}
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
