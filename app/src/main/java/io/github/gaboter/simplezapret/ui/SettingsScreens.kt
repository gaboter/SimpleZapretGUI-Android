package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.R
import io.github.gaboter.simplezapret.data.Update

@Composable
fun SettingsScreen(s: UiState, a: Actions, nav: Nav) {
    val set = s.settings
    val how: @Composable () -> Unit = {
        Group("Как работает") {
            Card {
                ToggleLine("Обход только для сайтов из списка",
                    if (set.onlyListed) "Остальные идут без изменений" else "Остальные идут через обход, если не открылись",
                    set.onlyListed) { v -> a.settings { it.copy(onlyListed = v) } }
                Divider()
                ToggleLine("Защищённый DNS", "Если провайдер скрывает адреса сайтов", set.secureDns) { v -> a.settings { it.copy(secureDns = v) } }
                Divider()
                ToggleLine("Отключать QUIC", "Видео на YouTube работает стабильнее", set.blockQuic) { v -> a.settings { it.copy(blockQuic = v) } }
                Divider()
                ToggleLine("Включать после перезагрузки", null, set.autostart) { v -> a.settings { it.copy(autostart = v) } }
            }
        }
    }
    val wide = LocalWide.current
    Page("Настройки", side = if (wide) ({ how() }) else null) {
        Group("Что идёт через обход") {
            Card {
                val names = Services.enabled(set.disabledServices, set.mySites).joinToString { if (it.id == Services.CUSTOM) "свои: ${set.mySites.size}" else it.title }
                Line("Сайты", names.ifEmpty { "Ничего не выбрано" }, Icons.list, { nav.open(Route.SITES) })
                Divider(56.dp)
                Line("Приложения", if (set.excludedApps.isEmpty()) "Все" else "Мимо обхода: ${set.excludedApps.size}", Icons.phone, { nav.open(Route.APPS) })
                Divider(56.dp)
                Line("Ярлык с обходом", "Включает обход и открывает программу", Icons.open, { nav.open(Route.SHORTCUT) })
            }
        }
        if (!wide) how()
        Group("Помощь") {
            Card {
                Line("Журнал", "Пригодится, если что-то не работает", Icons.log, { nav.open(Route.JOURNAL) })
                Divider(56.dp)
                Line("Отчёт об ошибке", null, Icons.warning, { nav.open(Route.REPORT) })
                Divider(56.dp)
                Line("О программе", "Версия ${s.version}", Icons.help, { nav.open(Route.ABOUT) })
            }
        }
    }
}

// ---------------------------------------------------------------- сайты
@Composable
fun Sites(s: UiState, a: Actions, nav: Nav) {
    val set = s.settings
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
    Page("Сайты", null, nav::back, side = {
        Group("Мои сайты") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(text, "Адреса через пробел", { text = it; wrong = false }, Modifier.weight(1f), wrong, onDone = add)
                Button("Добавить", Look.MAIN, enabled = text.isNotBlank(), onClick = add)
            }
            if (wrong) Label("Не похоже на адрес. Например: discord.com", T.small.of(C.error))
            if (set.mySites.isEmpty()) Label("Сюда можно добавить всё, что не открывается. Если не уверены, проверьте сайт детектором.", T.small, Modifier.padding(top = 4.dp))
            else Rows(set.mySites) { host ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(host, modifier = Modifier.weight(1f))
                    IconButton(Icons.close, "Убрать $host") { a.settings { it.copy(mySites = it.mySites - host) } }
                }
            }
        }
    }) {
        Group("Сервисы") {
            Rows(listOf(Services.youtube, Services.discord)) { sv ->
                ToggleLine(sv.title, "Адресов: ${sv.hosts.size}", sv.id !in set.disabledServices) { on ->
                    a.settings { it.copy(disabledServices = if (on) it.disabledServices - sv.id else it.disabledServices + sv.id) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- приложения
@Composable
fun Apps(s: UiState, a: Actions, nav: Nav) {
    val out = s.settings.excludedApps
    // порядок закреплён на время показа: строка не должна убегать из-под пальца
    val first = remember { out }
    AppList("Приложения", "Выключите те, которым обход мешает, например банки. Они пойдут напрямую.", s.apps, a, nav) { apps ->
        val line: @Composable (AppInfo) -> Unit = { app ->
            ToggleLine(app.name, null, app.id !in out) { on -> a.settings { it.copy(excludedApps = if (on) it.excludedApps - app.id else it.excludedApps + app.id) } }
        }
        val (past, through) = apps.partition { it.id in first }
        group("Мимо обхода", past, line)
        group("Через обход", through, line)
    }
}

// программам мимо обхода ярлык ничего не даст
@Composable
fun Shortcut(s: UiState, a: Actions, nav: Nav) =
    AppList("Ярлык с обходом", "Выберите программу. На рабочем столе появится второй значок: он включит обход и откроет её.",
        s.apps?.filter { it.id !in s.settings.excludedApps }, a, nav) { apps -> group(null, apps) { app -> Line(app.name, onClick = { a.pinShortcut(app) }) } }

private fun LazyListScope.group(title: String?, apps: List<AppInfo>, line: @Composable (AppInfo) -> Unit) {
    if (apps.isEmpty()) return
    if (title != null) item(title) {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
            Label(title, T.small.medium(), Modifier.weight(1f))
            Label("${apps.size}", T.small.of(C.quiet))
        }
    }
    itemsIndexed(apps, key = { _, x -> x.id }) { i, app ->
        val top = if (i == 0) D.card else 0.dp
        val bottom = if (i == apps.lastIndex) D.card else 0.dp
        Column(Modifier.clip(RoundedCornerShape(top, top, bottom, bottom)).background(C.card)) {
            if (i > 0) Divider()
            line(app)
        }
    }
}

@Composable
private fun AppList(title: String, text: String, apps: List<AppInfo>?, a: Actions, nav: Nav, list: LazyListScope.(List<AppInfo>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { a.loadApps() }
    val pad = if (LocalWide.current) 24.dp else 16.dp
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = pad - 12.dp, end = pad), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            IconButton(Icons.back, "Назад", C.text, nav::back)
            Label(title, T.title)
        }
        Column(Modifier.widthIn(max = 640.dp).padding(horizontal = pad)) {
            Label(text, T.small, Modifier.padding(top = 8.dp, bottom = 16.dp))
            Field(query, "Найти", { query = it }, icon = Icons.search, type = KeyboardType.Text)
            val found = apps?.filter { query.isBlank() || it.name.contains(query.trim(), true) }
            when {
                found == null -> Column(Modifier.padding(top = 16.dp).semantics { contentDescription = "Загружаю список" }) {
                    Rows(listOf(.45f, .3f, .55f, .35f, .5f, .4f)) { w ->
                        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Box(Modifier.fillMaxWidth(w).height(16.dp).clip(RoundedCornerShape(4.dp)).background(C.field))
                            Box(Modifier.size(52.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(C.field))
                        }
                    }
                }
                found.isEmpty() -> Message(Icons.search, C.quiet, "Ничего не найдено", "Проверьте написание или поищите по-английски")
                else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp)) { list(found) }
            }
        }
    }
}

// ---------------------------------------------------------------- о программе
@Composable
fun About(s: UiState, a: Actions, nav: Nav) {
    LaunchedEffect(Unit) { a.checkUpdate() }
    Page("О программе", null, nav::back, side = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Открывает Discord, YouTube и другие сайты, которые провайдер блокирует или замедляет.")
            Label("Это не VPN-сервис: трафик идёт к сайтам напрямую, без чужих серверов. Значок ключа вверху экрана появляется, " +
                "потому что соединения проходят через приложение прямо на устройстве.", T.small)
        }
        Card { Line("Страница на GitHub", "Исходный код и все версии", Icons.github, a::openRepo) }
        Label("Внутри работают ByeDPI и hev-socks5-tunnel. Часть стратегий из ByeByeDPI. Шрифт Golos Text, лицензия OFL.", T.small.of(C.quiet))
    }) {
        Column {
            Image(painterResource(R.drawable.logo), null, Modifier.size(64.dp))
            Label("SimpleZapret", T.screen, Modifier.padding(top = 12.dp))
            Label("Версия ${s.version}", T.small)
        }
        UpdateCard(s.update, a, nav)
    }
}

@Composable
private fun UpdateCard(u: Update, a: Actions, nav: Nav) {
    val wide = Modifier.fillMaxWidth()
    when (u) {
        Update.None, Update.Checking -> Card { Line("Проверяю обновления", left = { Spinner() }) }
        Update.Latest -> Card { Line("У вас последняя версия", left = { Icon(Icons.ok, C.ok) }) { IconButton(Icons.refresh, "Проверить ещё раз", onClick = a::checkUpdate) } }
        is Update.Found -> TextCard {
            Label("Вышла версия ${u.release.version}", T.body.medium())
            if (u.release.notes.isNotEmpty()) Label(u.release.notes, T.small)
            Button("Обновить", Look.MAIN, wide, onClick = a::installUpdate)
        }
        is Update.Loading -> TextCard {
            Label("Скачиваю новую версию", T.body.medium())
            Label("${(u.part * 100).toInt()}%", T.small)
            ProgressLine(u.part)
        }
        Update.Installing -> Card { Line("Подтвердите установку в окне Android", left = { Spinner() }) }
        is Update.Failed -> TextCard {
            Label(u.reason, T.body.medium())
            if (u.details) Label("Что удалось выяснить, записано в отчёт", T.small)
            Button("Повторить", Look.MAIN, wide, onClick = a::checkUpdate)
            if (u.details) Button("Открыть отчёт", modifier = wide) { nav.open(Route.REPORT) }
        }
    }
}

@Composable
fun Report(s: UiState, a: Actions, nav: Nav) {
    LaunchedEffect(Unit) { a.loadReport() }
    val wide = Modifier.fillMaxWidth()
    Page("Отчёт об ошибке", null, nav::back, bar = {
        Button("Скопировать и открыть GitHub", Look.MAIN, wide, onClick = a::sendReport)
        Button("Отправить другим способом", modifier = wide, onClick = a::shareReport)
    }, side = { TextCard { Label(s.report.ifEmpty { "Собираю отчёт" }, T.mono) } }) {
        Label("Отчёт хранится на устройстве и сам никуда не уходит. Кнопка скопирует его и откроет GitHub: " +
            "вставьте текст и опишите, что случилось. Обращения там видны всем.", T.small)
    }
}

@Composable
fun JournalScreen(s: UiState, a: Actions, nav: Nav) = Page("Журнал", null, nav::back, center = s.journal.isEmpty(),
    tools = { if (s.journal.isNotEmpty()) IconButton(Icons.copy, "Скопировать журнал", onClick = a::copyJournal) }) {
    if (s.journal.isEmpty()) Message(Icons.log, C.quiet, "Записей пока нет", "Здесь появится всё, что делает приложение: включения, проверки, ошибки")
    else Rows(s.journal.asReversed().take(200)) { line ->
        Column(Modifier.fillMaxWidth().padding(16.dp, 10.dp)) {
            Label(line.substringBefore("  "), T.caption.of(C.quiet))
            Label(line.substringAfter("  "), T.small.of(C.text))
        }
    }
}
