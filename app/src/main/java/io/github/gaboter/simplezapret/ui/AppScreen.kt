package io.github.gaboter.simplezapret.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private data class Tab(val route: Route, val title: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Route.HOME, "Обход", Icons.power), Tab(Route.STRATEGIES, "Стратегии", Icons.flow),
    Tab(Route.DETECTOR, "Детектор", Icons.search), Tab(Route.SETTINGS, "Настройки", Icons.sliders),
)

/** Экран и то, что он показывает: у стратегии это её id. */
data class Place(val route: Route, val arg: String = "")

/** Путь по экранам. Первый всегда раздел, поверх него вложенные. */
class Nav(start: List<Place>) {
    var path by mutableStateOf(start)
        private set
    val now: Place get() = path.last()
    val section: Route get() = path.first().route

    fun open(route: Route, arg: String = "") {
        val place = Place(route, arg)
        path = if (tabs.any { it.route == route }) listOf(place) else path.filter { it != place } + place
    }

    /** Экран откроют не из его раздела: уведомление, детектор. */
    fun jump(route: Route) { path = trail(route) }

    fun back() { path = if (path.size > 1) path.dropLast(1) else listOf(Place(Route.HOME)) }

    companion object {
        fun trail(route: Route, arg: String = ""): List<Place> {
            val tab = when (route) {
                Route.HOME, Route.STRATEGIES, Route.DETECTOR, Route.SETTINGS -> return listOf(Place(route))
                Route.TEST, Route.BUILD, Route.STRATEGY, Route.CUSTOM -> Route.STRATEGIES
                else -> Route.SETTINGS
            }
            return listOf(Place(tab), Place(route, arg))
        }
        val Saver = listSaver<Nav, String>({ n -> n.path.map { it.route.name + ":" + it.arg } },
            { l -> Nav(l.map { Place(Route.valueOf(it.substringBefore(':')), it.substringAfter(':')) }) })
    }
}

/** @param jump куда перейти по уведомлению; после перехода вызывается onJump */
@Composable
fun AppScreen(s: UiState, a: Actions, start: Route = Route.HOME, arg: String = "", jump: Route? = null, onJump: () -> Unit = {}) {
    val nav = rememberSaveable(saver = Nav.Saver) { Nav(Nav.trail(start, arg)) }
    val sheets = remember { Sheets() }
    LaunchedEffect(jump) { if (jump != null) { nav.jump(jump); onJump() } }
    BackHandler(nav.path != listOf(Place(Route.HOME)), nav::back)
    BoxWithConstraints(Modifier.fillMaxSize().background(C.screen)) {
        val wide = maxWidth >= 840.dp
        CompositionLocalProvider(LocalWide provides wide, LocalSheets provides sheets) {
            if (wide) Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(400.dp).fillMaxHeight().background(C.panel)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))) { Home(s, a, nav) }
                val section = if (nav.section == Route.HOME) Route.STRATEGIES else nav.section
                Column(Modifier.weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))) {
                    Row(Modifier.padding(24.dp, 16.dp, 24.dp, 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        tabs.drop(1).forEach { t -> TopTab(t, t.route == section) { nav.open(t.route) } }
                        Spacer(Modifier.weight(1f))
                        NetworkChip(s)
                    }
                    Screen(if (nav.now.route == Route.HOME) Place(Route.STRATEGIES) else nav.now, s, a, nav)
                }
            } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                val inner = nav.path.size > 1
                Box(Modifier.weight(1f).then(if (inner) Modifier.navigationBarsPadding().imePadding() else Modifier)) { Screen(nav.now, s, a, nav) }
                if (!inner) Row(Modifier.fillMaxWidth().background(C.panel).navigationBarsPadding()) {
                    tabs.forEach { t -> BottomTab(t, t.route == nav.section, Modifier.weight(1f)) { nav.open(t.route) } }
                }
            }
        }
        sheets.shown?.let { Sheet(it) { sheets.shown = null } }
    }
}

@Composable
private fun Sheet(content: @Composable ColumnScope.() -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    Box(Modifier.fillMaxSize().background(C.dim).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Закрыть", onClick = close),
        Alignment.BottomCenter) {
        Column(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).imePadding().widthIn(max = 480.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.panel)
                // нажатие мимо кнопок панель не закрывает
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp, 24.dp, 16.dp, 16.dp),
            Arrangement.spacedBy(8.dp), content = content,
        )
    }
}

@Composable
private fun BottomTab(t: Tab, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.selectable(on, role = Role.Tab, onClick = onClick).heightIn(min = 80.dp),
    Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Box(Modifier.size(56.dp, 32.dp).clip(CircleShape).background(if (on) C.accentBack else Color.Transparent), Alignment.Center) {
        Icon(t.icon, if (on) C.accent else C.second)
    }
    Label(t.title, T.caption.of(if (on) C.text else C.second), maxLines = 1)
}

@Composable
private fun TopTab(t: Tab, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(D.field)).background(if (on) C.accentBack else Color.Transparent)
        .selectable(on, role = Role.Tab, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Icon(t.icon, if (on) C.accent else C.second)
    Label(t.title, T.body.medium().of(if (on) C.text else C.second), maxLines = 1)
}

@Composable
private fun Screen(p: Place, s: UiState, a: Actions, nav: Nav) = key(p) {
    when (p.route) {
        Route.HOME -> Home(s, a, nav)
        Route.STRATEGIES -> Strategies(s, a, nav)
        Route.TEST -> Test(s, a, nav)
        Route.BUILD -> BuildScreen(s, a, nav)
        Route.STRATEGY -> StrategyScreen(p.arg, s, a, nav)
        Route.CUSTOM -> Custom(s, a, nav)
        Route.DETECTOR -> DetectorScreen(s, a, nav)
        Route.SETTINGS -> SettingsScreen(s, a, nav)
        Route.SITES -> Sites(s, a, nav)
        Route.APPS -> Apps(s, a, nav)
        Route.SHORTCUT -> Shortcut(s, a, nav)
        Route.JOURNAL -> JournalScreen(s, a, nav)
        Route.ABOUT -> About(s, a, nav)
        Route.REPORT -> Report(s, a, nav)
    }
}
