package io.github.gaboter.simplezapret.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.R
import io.github.gaboter.simplezapret.core.CommandLine
import io.github.gaboter.simplezapret.core.Detection
import io.github.gaboter.simplezapret.core.Hosts
import io.github.gaboter.simplezapret.core.Kind
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.Score
import io.github.gaboter.simplezapret.core.Services
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Traffic
import io.github.gaboter.simplezapret.data.Update
import io.github.gaboter.simplezapret.engine.BypassState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class Tab(val route: Route, val title: String, val icon: ImageVector)

private val tabs = listOf(
    Tab(Route.HOME, "Обход", Icons.power), Tab(Route.TEST, "Автотест", Icons.gauge),
    Tab(Route.DETECTOR, "Детектор", Icons.search), Tab(Route.SETTINGS, "Настройки", Icons.sliders),
)

/** Раздел, к которому относится вложенный экран. */
private fun Route.tab() = when (this) {
    Route.HOME, Route.TEST, Route.DETECTOR, Route.SETTINGS -> this
    else -> Route.SETTINGS
}

@Composable
fun AppScreen(s: UiState, a: Actions, start: Route = Route.HOME) {
    var route by rememberSaveable { mutableStateOf(start) }
    // откуда открыли выбор стратегии: с главной или из настроек
    var origin by rememberSaveable { mutableStateOf(Route.SETTINGS) }
    val open: (Route) -> Unit = {
        if (route.tab() == route) origin = route
        route = it
    }
    // вложенный экран относится к разделу, из которого его открыли
    val section = if (route.tab() == route) route else origin
    BoxWithConstraints(Modifier.fillMaxSize().background(C.screen)) {
        val wide = maxWidth >= 840.dp
        val back = { route = if (section != route) origin else Route.HOME }
        BackHandler(route != Route.HOME, back)
        if (wide) {
            val shown = if (route == Route.HOME) Route.TEST else route
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(400.dp).fillMaxHeight().background(C.panel)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))) {
                    Home(s, a, open)
                }
                Column(Modifier.weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))) {
                    Row(Modifier.padding(24.dp, 16.dp, 24.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
                        tabs.drop(1).forEach { t -> TopTab(t, t.route == if (route == Route.HOME) shown else section) { route = t.route } }
                    }
                    Section(shown, s, a, 24, open, back)
                }
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                Box(Modifier.weight(1f)) {
                    if (route == Route.HOME) Home(s, a, open) else Section(route, s, a, 16, open, back)
                }
                Row(Modifier.fillMaxWidth().background(C.panel).navigationBarsPadding()) {
                    tabs.forEach { t -> BottomTab(t, t.route == section, Modifier.weight(1f)) { route = t.route } }
                }
            }
        }
    }
}

@Composable
private fun BottomTab(t: Tab, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.selectable(on, role = Role.Tab, onClick = onClick).heightIn(min = 72.dp),
    Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Icon(t.icon, if (on) C.accent else C.second)
    Label(t.title, T.small.copy(color = if (on) C.text else C.second, fontWeight = if (on) FontWeight.Medium else null), maxLines = 1)
}

@Composable
private fun TopTab(t: Tab, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(D.field)).background(if (on) C.accentBack else Color.Transparent)
        .selectable(on, role = Role.Tab, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Icon(t.icon, if (on) C.accent else C.second, 20.dp)
    Label(t.title, T.body.copy(color = if (on) C.text else C.second, fontWeight = if (on) FontWeight.Medium else null), maxLines = 1)
}

@Composable
private fun Section(route: Route, s: UiState, a: Actions, pad: Int, open: (Route) -> Unit, back: () -> Unit) {
    if (route == Route.APPS) return Apps(s, a, pad, back)
    if (route == Route.SHORTCUT) return Shortcut(s, a, pad, back)
    key(route) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad.dp).widthIn(max = 820.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            when (route) {
                Route.TEST -> Test(s, a)
                Route.DETECTOR -> DetectorScreen(s, a)
                Route.SETTINGS -> SettingsScreen(s, a, open)
                Route.STRATEGY -> Strategy(s, a, open, back)
                Route.SITES -> Sites(s, a, back)
                Route.CUSTOM -> Custom(s, a, back)
                Route.JOURNAL -> JournalScreen(s, a, back)
                Route.ABOUT -> About(s, a, open, back)
                Route.REPORT -> Report(s, a, back)
                else -> Unit
            }
        }
    }
}

// ---------------------------------------------------------------- главная
@Composable
private fun Home(s: UiState, a: Actions, open: (Route) -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
        Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        if (s.crashed) CrashCard(a, open)
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            Label(Traffic.gigabytes(s.traffic), T.screen)
            Label("Трафик за ${Traffic.monthName()}", T.body.copy(color = C.second, textAlign = TextAlign.Center))
        }
        PowerSwitch(
            when (s.bypass) {
                is BypassState.On -> Knob.ON
                BypassState.Busy -> Knob.BUSY
                else -> Knob.OFF
            },
            onClick = a::toggle,
        )
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            val center = T.body.copy(color = C.second, textAlign = TextAlign.Center)
            when (val b = s.bypass) {
                is BypassState.On -> { Label("Обход работает", T.screen); Label(uptime(s.uptime), center) }
                BypassState.Busy -> { Label("Подключаю", T.screen); Label("Обычно это пара секунд", center) }
                BypassState.Off -> { Label("Отключено", T.screen); Label("Нажмите, чтобы включить", center) }
                is BypassState.Failed -> { Label("Не включилось", T.screen); Label(b.reason, center.copy(color = C.error)) }
            }
        }
        Row(
            Modifier.widthIn(max = 312.dp).fillMaxWidth().clip(RoundedCornerShape(D.field)).background(C.card)
                .clickable(role = Role.Button, onClick = { open(Route.STRATEGY) }).heightIn(min = 56.dp).padding(16.dp, 8.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Label("Стратегия", T.small)
                Label(s.settings.strategyTitle)
            }
            Icon(Icons.chevron)
        }
        if (s.health.isNotEmpty()) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            for (service in listOf(Services.discord, Services.youtube)) if (service.id in s.health) {
                val ok = s.health[service.id]
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(when (ok) { true -> C.ok; false -> C.error; null -> C.quiet })
                    Label(service.title + when (ok) { true -> ""; false -> " не открывается"; null -> "…" }, T.body.copy(color = C.second))
                }
            }
            IconButton(Icons.refresh, "Проверить доступность", onClick = a::checkHealth)
        }
    }
    Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
        IconButton(Icons.help, "О программе") { open(Route.ABOUT) }
    }
}

@Composable
private fun CrashCard(a: Actions, open: (Route) -> Unit) = Card(Modifier.padding(top = 32.dp).widthIn(max = 312.dp)) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Label("В прошлый раз приложение упало", T.title)
        Label("Отправьте отчёт, и ошибку будет проще исправить.", T.small)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Отчёт", true) { a.dismissCrash(); open(Route.REPORT) }
            Button("Не сейчас", onClick = a::dismissCrash)
        }
    }
}

private fun uptime(sec: Long): String {
    val h = sec / 3600
    return if (h > 0) "%d:%02d:%02d".format(h, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
}

// ---------------------------------------------------------------- автотест
@Composable
private fun ColumnScope.Test(s: UiState, a: Actions) {
    val run = s.test
    val report = s.settings.reports[s.network]
    Label("Автотест", T.screen)
    val p = run.progress
    val note = when {
        run.running && p == null -> "Узнаю адреса сайтов"
        run.running && p != null -> (if (p.final) "Перепроверяю лучшие" else "Проверяю") + ", ${p.done} из ${p.total}"
        run.error != null -> run.error
        report != null -> "Сеть: ${s.network.title}. Стратегия подобрана ${time(report.time)}, лучшие проверены по пять раз."
        else -> "Сеть: ${s.network.title}. Проверю ${Recipes.ALL.size} стратегий и выберу лучшую для каждого сервиса. " +
            "Займёт пару минут, обход можно не отключать."
    }
    Label(note, T.body.copy(color = if (run.error != null) C.error else C.second))
    if (run.running) ProgressLine(p?.let { it.done.toFloat() / it.total } ?: 0f)
    Button(if (run.running) "Остановить" else if (report == null) "Начать" else "Проверить заново", !run.running,
        Modifier.fillMaxWidth()) { if (run.running) a.stopTest() else a.startTest() }

    val scores = if (run.running) run.scores else report?.scores ?: run.scores
    if (scores.isEmpty()) return
    val services = Services.enabled(s.settings.disabledServices, s.settings.mySites)
    if (!run.running && report != null) {
        Label("Для сервисов", T.title)
        Card {
            services.forEachIndexed { i, service ->
                if (i > 0) Line()
                val pick = report.picks[service.id]
                val main = Recipes.byId(pick?.main)
                Line(service.title, main?.title ?: "Ни одна стратегия не помогла") {
                    Percent(pick?.let { report.scores[it.main]?.get(service.id) } ?: Score())
                }
            }
        }
    }
    Label("Все стратегии", T.title)
    Card {
        (Recipes.ALL + Recipes.NONE).mapNotNull { r -> scores[r.id]?.let { r to it } }
            .sortedByDescending { (_, m) -> m.values.fold(Score()) { x, y -> x + y }.rate }
            .forEachIndexed { i, (r, m) ->
                if (i > 0) Line()
                Line(r.title, services.mapNotNull { sv -> m[sv.id]?.let { "${sv.title} ${it.ok} из ${it.total}" } }.joinToString()) {
                    Percent(m.values.fold(Score()) { x, y -> x + y })
                }
            }
    }
}

@Composable
private fun Percent(score: Score) = Label(
    "${(score.rate * 100).toInt()}%",
    T.title.copy(color = when { score.rate >= .85 -> C.ok; score.rate >= .35 -> C.warn; else -> C.error }),
)

private fun time(ms: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val now = Calendar.getInstance()
    val today = then[Calendar.YEAR] == now[Calendar.YEAR] && then[Calendar.DAY_OF_YEAR] == now[Calendar.DAY_OF_YEAR]
    val ru = Locale.forLanguageTag("ru")
    return if (today) "сегодня в " + SimpleDateFormat("HH:mm", ru).format(Date(ms))
    else SimpleDateFormat("d MMMM", ru).format(Date(ms))
}

// ---------------------------------------------------------------- детектор
@Composable
private fun ColumnScope.DetectorScreen(s: UiState, a: Actions) {
    var text by rememberSaveable { mutableStateOf("discord.com youtube.com") }
    val empty = Hosts.parse(text).isEmpty()
    Label("Детектор блокировок", T.screen)
    Label("Покажет, как провайдер ограничивает сайт и поможет ли обход.", T.body.copy(color = C.second))
    Field(text, "Адреса сайтов через пробел", { text = it }, singleLine = false)
    if (empty && text.isNotBlank()) Label("Не похоже на адрес. Например: discord.com", T.small.copy(color = C.warn))
    Button("Проверить", true, Modifier.fillMaxWidth()) { if (!empty) a.detect(text) }
    for (d in s.detections) DetectionCard(d, s.settings, a)
}

@Composable
private fun DetectionCard(d: Detection, settings: Settings, a: Actions) = Card {
    Column(Modifier.padding(16.dp, 14.dp), Arrangement.spacedBy(4.dp)) {
        Label(d.host, T.title)
        val kind = d.kind
        if (kind == null) {
            Label("Проверяю", T.body.copy(color = C.second))
            return@Column
        }
        Label(kind.title, T.body.copy(color = when (kind) {
            Kind.NONE, Kind.IP_OK -> C.ok
            Kind.IP -> C.error
            Kind.DNS, Kind.DNS_FAIL, Kind.TLS, Kind.UNKNOWN -> C.warn
            else -> C.accent
        }))
        Label((d.notes + kind.detail).joinToString(" "), T.small)
        if (kind.bypass) Label(
            when (d.withBypass) {
                null -> "Проверяю с обходом"
                true -> "С обходом сайт открывается."
                false -> "С обходом пока не открывается. Запустите автотест."
            },
            T.small.copy(color = when (d.withBypass) { null -> C.second; true -> C.ok; false -> C.warn }),
        )
        val listed = (Services.enabled(emptySet(), settings.mySites)).any { sv -> sv.hosts.any { d.host == it || d.host.endsWith(".$it") } }
        if (kind.bypass && !listed) {
            Button("Добавить в мои сайты", modifier = Modifier.padding(top = 8.dp)) {
                a.settings { it.copy(mySites = (it.mySites + d.host).distinct()) }
            }
        }
    }
}

// ---------------------------------------------------------------- настройки
@Composable
private fun ColumnScope.SettingsScreen(s: UiState, a: Actions, open: (Route) -> Unit) {
    val set = s.settings
    Label("Настройки", T.screen)
    Card {
        val names = Services.enabled(set.disabledServices, set.mySites).joinToString { if (it.id == Services.CUSTOM) "свои: ${set.mySites.size}" else it.title }
        Line("Сайты для обхода", names.ifEmpty { "Ничего не выбрано" }, Icons.list, { open(Route.SITES) })
        Line()
        Line("Приложения", if (set.excludedApps.isEmpty()) "Все" else "Мимо обхода: ${set.excludedApps.size}", Icons.phone, { open(Route.APPS) })
        Line()
        Line("Ярлык с обходом", "Включает обход и сразу открывает программу", Icons.open, { open(Route.SHORTCUT) })
        Line()
        Line("Стратегия", set.strategyTitle, Icons.shield, { open(Route.STRATEGY) })
    }
    Card {
        ToggleLine("Обход только для сайтов из списка",
            if (set.onlyListed) "Остальные сайты идут без изменений" else "Остальные сайты идут через обход, если не открылись",
            set.onlyListed) { v -> a.settings { it.copy(onlyListed = v) } }
        Line()
        ToggleLine("Защищённый DNS", "Помогает, если провайдер скрывает адреса сайтов", set.secureDns) { v ->
            a.settings { it.copy(secureDns = v) }
        }
        Line()
        ToggleLine("Отключать QUIC", "Видео на YouTube работает стабильнее", set.blockQuic) { v -> a.settings { it.copy(blockQuic = v) } }
        Line()
        ToggleLine("Включать после перезагрузки", null, set.autostart) { v -> a.settings { it.copy(autostart = v) } }
    }
    Card {
        Line("Журнал", "Пригодится, если что-то не работает", Icons.log, { open(Route.JOURNAL) })
        Line()
        Line("Отчёт об ошибке", "Что записал сборщик ошибок", Icons.warning, { open(Route.REPORT) })
        Line()
        Line("О программе и обновления", "Версия ${s.version}", Icons.help, { open(Route.ABOUT) })
    }
}

@Composable
private fun Header(title: String, back: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton(Icons.back, "Назад", onClick = back)
    Label(title, T.screen)
}

// ---------------------------------------------------------------- о программе
@Composable
private fun ColumnScope.About(s: UiState, a: Actions, open: (Route) -> Unit, back: () -> Unit) {
    LaunchedEffect(Unit) { a.checkUpdate() }
    Header("О программе", back)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(72.dp))
        Column {
            Label("SimpleZapret", T.title)
            Label("Версия ${s.version}", T.body.copy(color = C.second))
        }
    }
    UpdateCard(s.update, a, open)
    Label("Открывает Discord, YouTube и другие сайты, которые провайдер блокирует или замедляет.")
    Label("Это не VPN-сервис: трафик идёт к сайтам напрямую, без чужих серверов. Значок ключа вверху экрана " +
        "появляется, потому что приложение пропускает соединения через себя прямо на устройстве.", T.body.copy(color = C.second))
    Label("Провайдер узнаёт сайт по имени в начале соединения. Приложение меняет это начало так, что имя не видно, " +
        "а сайт всё понимает. Какой способ сработает в вашей сети, выясняет автотест.", T.body.copy(color = C.second))
    Card {
        Line("Страница на GitHub", "Исходный код и все версии", Icons.log, a::openRepo)
        Line()
        Line("Сообщить об ошибке", null, Icons.warning, { open(Route.REPORT) })
    }
    Label("Внутри работают ByeDPI и hev-socks5-tunnel. Часть стратегий из ByeByeDPI.", T.small)
}

@Composable
private fun UpdateCard(u: Update, a: Actions, open: (Route) -> Unit) = Card {
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
        when (u) {
            Update.None, Update.Checking -> Label("Проверяю обновления", T.body.copy(color = C.second))
            Update.Latest -> Label("У вас последняя версия", T.body.copy(color = C.ok))
            is Update.Found -> {
                Label("Вышла версия ${u.release.version}", T.title)
                if (u.release.notes.isNotEmpty()) Label(u.release.notes, T.small)
                Button("Обновить", true, Modifier.fillMaxWidth(), a::installUpdate)
            }
            is Update.Loading -> {
                Label("Скачиваю, ${(u.part * 100).toInt()}%")
                ProgressLine(u.part)
            }
            Update.Installing -> Label("Подтвердите установку в окне Android", T.body.copy(color = C.second))
            is Update.Failed -> {
                Label(u.reason, T.body.copy(color = C.warn))
                if (u.details) {
                    Label("Что удалось выяснить, записано в отчёт.", T.small)
                    Button("Открыть отчёт", true, Modifier.fillMaxWidth()) { open(Route.REPORT) }
                }
                Button("Повторить", modifier = Modifier.fillMaxWidth(), onClick = a::checkUpdate)
            }
        }
    }
}

@Composable
private fun ColumnScope.Report(s: UiState, a: Actions, back: () -> Unit) {
    LaunchedEffect(Unit) { a.loadReport() }
    Header("Отчёт об ошибке", back)
    Label("Отчёт хранится на устройстве и сам никуда не уходит. Кнопка скопирует его и откроет страницу GitHub: " +
        "вставьте текст и опишите, что случилось. Обращения там видны всем.", T.body.copy(color = C.second))
    Button("Скопировать и открыть GitHub", true, Modifier.fillMaxWidth(), a::sendReport)
    Button("Отправить другим способом", modifier = Modifier.fillMaxWidth(), onClick = a::shareReport)
    Card { Label(s.report.ifEmpty { "Собираю отчёт" }, T.small, Modifier.padding(16.dp)) }
}

@Composable
private fun ColumnScope.Strategy(s: UiState, a: Actions, open: (Route) -> Unit, back: () -> Unit) {
    val now = s.settings.strategy
    Header("Стратегия", back)
    val mark: @Composable (Boolean) -> Unit = { if (it) Icon(Icons.check, C.accent, label = "Выбрана") }
    fun pick(id: String) { a.settings { it.copy(strategy = id) }; back() }
    Card {
        Line("Подобранная автотестом", "Своя для каждого сервиса и каждой сети", onClick = { pick(Settings.AUTO) }) { mark(now == Settings.AUTO) }
        Line()
        Line("Своя", "Параметры ByeDPI одной строкой", onClick = { open(Route.CUSTOM) }) {
            if (now == Recipes.CUSTOM_ID) mark(true) else Icon(Icons.chevron)
        }
    }
    Label("Одна на все сервисы", T.title)
    Card {
        Recipes.ALL.forEachIndexed { i, r ->
            if (i > 0) Line()
            val total = s.settings.reports[s.network]?.total(r.id)?.takeIf { it.total > 0 }
            Line(r.title, total?.let { "Автотест: ${it.ok} из ${it.total}" }, onClick = { pick(r.id) }) { mark(now == r.id) }
        }
    }
}

@Composable
private fun ColumnScope.Custom(s: UiState, a: Actions, back: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(s.settings.customArgs) }
    val bad = CommandLine.forbidden(text)
    Header("Своя стратегия", back)
    Label("Параметры ByeDPI, например: -d1 -r1+s. Адрес и порт приложение задаёт само.", T.body.copy(color = C.second))
    Field(text, "-d1 -r1+s", { text = it }, singleLine = false)
    if (bad.isNotEmpty()) Label("Уберите ${bad.joinToString()}: этим управляет приложение.", T.small.copy(color = C.warn))
    Button("Сохранить и использовать", true, Modifier.fillMaxWidth()) {
        if (bad.isEmpty() && text.isNotBlank()) {
            a.settings { it.copy(customArgs = text.trim(), strategy = Recipes.CUSTOM_ID) }
            back()
        }
    }
}

@Composable
private fun ColumnScope.Sites(s: UiState, a: Actions, back: () -> Unit) {
    val set = s.settings
    Header("Сайты для обхода", back)
    fun turn(id: String, on: Boolean) = a.settings {
        it.copy(disabledServices = if (on) it.disabledServices - id else it.disabledServices + id)
    }
    Card {
        listOf(Services.youtube, Services.discord, Services.custom(set.mySites)).forEachIndexed { i, sv ->
            if (i > 0) Line()
            ToggleLine(sv.title, "Адресов: ${sv.hosts.size}", sv.id !in set.disabledServices) { turn(sv.id, it) }
        }
    }
    Label("Мои сайты", T.title)
    var text by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    val add = {
        val hosts = Hosts.parse(text).filterNot(Hosts::isIp)
        wrong = hosts.isEmpty()
        if (hosts.isNotEmpty()) {
            a.settings { it.copy(mySites = (it.mySites + hosts).distinct()) }
            text = ""
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(text, "Адрес сайта", { text = it; wrong = false }, Modifier.weight(1f), onDone = add)
        Button("Добавить", true, onClick = add)
    }
    if (wrong) Label("Нужен адрес сайта, например: example.com", T.small.copy(color = C.warn))
    if (set.mySites.isNotEmpty()) Card {
        set.mySites.forEachIndexed { i, host ->
            if (i > 0) Line()
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(host, modifier = Modifier.weight(1f))
                IconButton(Icons.close, "Убрать $host") { a.settings { it.copy(mySites = it.mySites - host) } }
            }
        }
    }
}

@Composable
private fun Apps(s: UiState, a: Actions, pad: Int, back: () -> Unit) =
    AppList("Приложения", "Выключите те, которым обход мешает, например банки. Они пойдут напрямую.", s.apps, a, pad, back) { app ->
        ToggleLine(app.name, null, app.id !in s.settings.excludedApps) { on ->
            a.settings { it.copy(excludedApps = if (on) it.excludedApps - app.id else it.excludedApps + app.id) }
        }
    }

// программам мимо обхода ярлык ничего не даст
@Composable
private fun Shortcut(s: UiState, a: Actions, pad: Int, back: () -> Unit) =
    AppList("Ярлык с обходом", "Выберите программу. На рабочем столе появится второй значок: он включит обход и откроет её.",
        s.apps.filter { it.id !in s.settings.excludedApps }, a, pad, back) { app -> Line(app.name, onClick = { a.pinShortcut(app) }) }

@Composable
private fun AppList(title: String, text: String, apps: List<AppInfo>, a: Actions, pad: Int, back: () -> Unit, line: @Composable (AppInfo) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { a.loadApps() }
    Column(Modifier.fillMaxSize().padding(pad.dp).widthIn(max = 820.dp), Arrangement.spacedBy(16.dp)) {
        Header(title, back)
        Label(text, T.body.copy(color = C.second))
        Field(query, "Найти", { query = it })
        if (apps.isEmpty()) Label("Загружаю список", T.body.copy(color = C.second))
        LazyColumn(Modifier.weight(1f).clip(RoundedCornerShape(D.card)).background(C.card)) {
            items(apps.filter { query.isBlank() || it.name.contains(query.trim(), true) }, key = { it.id }) { app ->
                line(app)
                Line()
            }
        }
    }
}

@Composable
private fun ColumnScope.JournalScreen(s: UiState, a: Actions, back: () -> Unit) {
    Header("Журнал", back)
    if (s.journal.isEmpty()) {
        Label("Пока пусто.", T.body.copy(color = C.second))
        return
    }
    Button("Скопировать", modifier = Modifier.fillMaxWidth(), onClick = a::copyJournal)
    Card { Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) { s.journal.asReversed().take(200).forEach { Label(it, T.small) } } }
}
