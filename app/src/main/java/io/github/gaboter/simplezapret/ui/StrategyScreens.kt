package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.engine.Launcher
import io.github.gaboter.simplezapret.engine.SearchRun
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** «сегодня в 15:15» или «28 декабря». */
fun day(ms: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val now = Calendar.getInstance()
    val today = then[Calendar.YEAR] == now[Calendar.YEAR] && then[Calendar.DAY_OF_YEAR] == now[Calendar.DAY_OF_YEAR]
    val ru = Locale.forLanguageTag("ru")
    return if (today) "сегодня в " + SimpleDateFormat("HH:mm", ru).format(Date(ms)) else SimpleDateFormat("d MMMM", ru).format(Date(ms))
}

fun UiState.services() = Services.enabled(settings.disabledServices, settings.mySites)

/** Что включено на самом деле: одна стратегия на всё или своя у каждого сервиса. */
fun UiState.working(): List<String> {
    val current = Launcher.current(settings, network)
    val names = services().mapNotNull { sv -> current[sv.id]?.firstOrNull()?.let { sv.title to it.title } }
    return names.map { it.second }.distinct().singleOrNull()?.let { listOf(it) } ?: names.map { (service, title) -> "$service: $title" }
}

private fun UiState.byService(id: String): String? {
    val scores = settings.scores(network, id)
    return services().mapNotNull { sv -> scores[sv.id]?.let { "${sv.title} ${it.percent}%" } }.joinToString(", ").ifEmpty { null }
}

@Composable
private fun Radio(on: Boolean) = Box(
    Modifier.size(24.dp).border(2.dp, if (on) C.accent else C.quiet, CircleShape), Alignment.Center,
) { if (on) Box(Modifier.size(12.dp).clip(CircleShape).background(C.accent)) }

/** Строка выбора: нажатие сразу включает, стрелка открывает подробности. */
@Composable
private fun Choose(title: String, sub: String?, on: Boolean, score: Score?, more: String?, onMore: () -> Unit = {}, onClick: () -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).selectable(on, role = Role.RadioButton, onClick = onClick).heightIn(min = 64.dp)
                .padding(start = 16.dp, end = if (more == null) 16.dp else 4.dp, top = 12.dp, bottom = 12.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            Radio(on)
            Column(Modifier.weight(1f)) {
                Label(title)
                if (sub != null) Label(sub, T.small)
            }
            if (score != null) Percent(score)
        }
        if (more != null) IconButton(Icons.chevron, more, C.quiet, onMore)
    }

@Composable
fun Strategies(s: UiState, a: Actions, nav: Nav) {
    val set = s.settings
    val choose = { id: String -> a.settings { it.copy(strategy = id) } }
    val all: @Composable ColumnScope.() -> Unit = {
        val list = (set.mine.map { it.recipe } + Recipes.ALL).map { it to set.total(s.network, it.id) }
            .sortedWith(compareByDescending<Pair<Recipe, Score?>> { it.second?.percent ?: -1 }.thenByDescending { it.second?.sure ?: 0.0 })
        val tested = list.any { it.second != null }
        Group("Одна на всё", if (tested) "Сколько сайтов открылось" else null) {
            Rows(list, 56.dp) { (r, score) ->
                Choose(r.title, s.byService(r.id) ?: "Не проверена".takeIf { tested }, set.strategy == r.id, score, "Подробнее: ${r.title}",
                    { nav.open(Route.STRATEGY, r.id) }) { choose(r.id) }
            }
        }
    }
    Page("Стратегии", s, side = all, bar = {
        val (text, look) = when (s.search) {
            is SearchRun.Working -> "Идёт подбор, проверено ${s.search.progress.tried}" to Look.SECOND
            is SearchRun.Paused -> "Подбор на паузе" to Look.SECOND
            is SearchRun.Interrupted -> "Продолжить подбор" to Look.MAIN
            is SearchRun.Done -> "Подбор закончен, итог" to Look.MAIN
            else -> "Найти лучшую" to Look.MAIN
        }
        Button(text, look, Modifier.fillMaxWidth()) { nav.open(Route.SEARCH) }
    }) {
        Card {
            val picked = set.report(s.network)
            val auto = Launcher.current(set.copy(strategy = Settings.AUTO), s.network)
            Choose("Лучшая для каждого сервиса",
                if (picked == null) "Подбора ещё не было, работает обычная"
                else s.services().mapNotNull { sv -> auto[sv.id]?.firstOrNull()?.let { "${sv.title}: ${it.title}" } }.joinToString("\n"),
                set.strategy == Settings.AUTO, set.total(s.network, Settings.AUTO), null) { choose(Settings.AUTO) }
            Divider(56.dp)
            Choose("Своя строка", set.customArgs.ifBlank { "Параметры ByeDPI вручную" }, set.strategy == Recipes.CUSTOM_ID, null, "Изменить свою строку",
                { nav.open(Route.CUSTOM) }) { if (set.customArgs.isBlank()) nav.open(Route.CUSTOM) else choose(Recipes.CUSTOM_ID) }
        }
    }
}

/** Сколько адресов каждого сервиса открылось. */
@Composable
private fun Scores(services: List<Service>, score: (Service) -> Score?) = Rows(services) { sv -> Line(sv.title) { Percent(score(sv)) } }

@Composable
fun StrategyScreen(id: String, s: UiState, a: Actions, nav: Nav) {
    val set = s.settings
    val r = set.recipe(id)
    val mine = set.mine.firstOrNull { it.id == id }
    // стратегию только что удалили
    if (r == null) { LaunchedEffect(Unit) { nav.back() }; return }
    val sheets = LocalSheets.current
    val trial = s.trial?.takeIf { it.id == id }
    Page("Стратегия", s, nav::back,
        tools = {
            if (mine != null) IconButton(Icons.trash, "Удалить стратегию") {
                sheets.shown = {
                    Label("Удалить «${mine.title}»?", T.title)
                    Label("Сервисы, для которых она включена, вернутся к запасной стратегии.", T.body.of(C.second), Modifier.padding(bottom = 8.dp))
                    Button("Удалить", Look.DANGER, Modifier.fillMaxWidth()) { sheets.shown = null; nav.back(); a.settings { it.delete(id) } }
                    Button("Оставить", modifier = Modifier.fillMaxWidth()) { sheets.shown = null }
                }
            }
        },
        bar = {
            if (set.strategy == id) Button("Вернуть лучшую для каждого", modifier = Modifier.fillMaxWidth()) { a.settings { it.copy(strategy = Settings.AUTO) } }
            else Button("Включить для всех сервисов", Look.MAIN, Modifier.fillMaxWidth()) { a.settings { it.copy(strategy = id) } }
            Button(if (trial?.running == true) "Проверяю" else "Проверить ещё раз", modifier = Modifier.fillMaxWidth(), enabled = trial?.running != true) { a.tryRecipe(r) }
        },
        side = {
            if (trial?.error != null) Label(trial.error, T.small.of(C.error))
            val scores = set.scores(s.network, id)
            Group("Сколько открылось") { Scores(s.services()) { trial?.scores?.get(it.id) ?: scores[it.id] } }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(r.title, T.screen, Modifier.weight(1f, false))
                if (mine != null) IconButton(Icons.edit, "Переименовать") { sheets.shown = { Rename(mine.title, { sheets.shown = null }) { t -> a.settings { it.rename(id, t) } } } }
            }
            if (mine != null) Label("Найдена " + day(mine.time) + ". " + Packet.title(r.args), T.small)
            Label(Packet.explain(r.args), T.small)
        }
        TextCard {
            PacketView(r.args)
            Label(shortArgs(r.args), T.mono)
        }
    }
}

@Composable
private fun ColumnScope.Rename(old: String, close: () -> Unit, save: (String) -> Unit) {
    var text by remember { mutableStateOf(old) }
    val done = { if (text.isNotBlank()) { save(text.trim().take(40)); close() } }
    Label("Название стратегии", T.title, Modifier.padding(bottom = 8.dp))
    Field(text, "Название", { text = it }, type = KeyboardType.Text, onDone = done)
    Button("Сохранить", Look.MAIN, Modifier.fillMaxWidth(), text.isNotBlank(), done)
    Button("Отмена", modifier = Modifier.fillMaxWidth(), onClick = close)
}

@Composable
fun Custom(s: UiState, a: Actions, nav: Nav) {
    var text by rememberSaveable { mutableStateOf(s.settings.customArgs) }
    val bad = CommandLine.forbidden(text)
    val good = bad.isEmpty() && text.isNotBlank()
    val args = CommandLine.split(text)
    val trial = s.trial?.takeIf { it.id == Recipes.CUSTOM_ID }
    // результат относится к той строке, которую проверяли
    var checked by rememberSaveable { mutableStateOf("") }
    Page("Своя строка", null, nav::back,
        bar = {
            Button("Сохранить и включить", Look.MAIN, Modifier.fillMaxWidth(), good) {
                a.settings { it.copy(customArgs = text.trim(), strategy = Recipes.CUSTOM_ID) }
                nav.back()
            }
            if (good) Button(if (trial?.running == true) "Проверяю" else "Сначала проверить", modifier = Modifier.fillMaxWidth(), enabled = trial?.running != true) {
                checked = text
                a.tryRecipe(Recipe(Recipes.CUSTOM_ID, "Своя", args))
            }
        },
        side = {
            if (good) TextCard {
                Label("Так разрежется соединение", T.small)
                PacketView(args)
            }
            if (good && checked == text && trial != null && !trial.running) {
                if (trial.error != null) Label(trial.error, T.small.of(C.error)) else Group("Сколько открылось") { Scores(s.services()) { trial.scores[it.id] } }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Параметры ByeDPI. Адрес и порт приложение задаёт само.", T.small, Modifier.padding(bottom = 8.dp))
            Field(text, "-d1 -r1+s", { text = it }, wrong = bad.isNotEmpty(), lines = 4, style = T.mono)
            if (bad.isNotEmpty()) Label("Уберите ${bad.joinToString()}: этим управляет приложение", T.small.of(C.error))
        }
    }
}
