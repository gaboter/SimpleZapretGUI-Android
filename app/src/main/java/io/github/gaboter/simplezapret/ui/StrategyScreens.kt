package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.engine.BuildRun
import io.github.gaboter.simplezapret.engine.Launcher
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

/** Строка стратегии: рисунок, название, оценка. */
@Composable
fun StrategyLine(args: List<String>, title: String, sub: String? = null, score: Score?, onClick: (() -> Unit)? = null) =
    Line(title, sub, onClick = onClick, left = { PacketMark(args) }) { Percent(score) }

/** Что сейчас включено для каждого сервиса. */
@Composable
fun NowRows(s: UiState, services: List<Service> = s.services(), open: ((String) -> Unit)? = null) {
    val current = Launcher.current(s.settings, s.network)
    Rows(services, 104.dp) { sv ->
        val r = current[sv.id] ?: return@Rows
        StrategyLine(r.args, sv.title, r.title, s.settings.score(s.network, sv.id, r.id), open?.let { { it(r.id) } })
    }
}

private fun args(id: String, set: Settings) =
    if (id == Recipes.CUSTOM_ID) CommandLine.split(set.customArgs) else set.recipe(id)?.args.orEmpty()

@Composable
fun Strategies(s: UiState, a: Actions, nav: Nav) {
    val set = s.settings
    val report = set.report(s.network)
    val open = { id: String -> nav.open(Route.STRATEGY, id) }
    val all: @Composable ColumnScope.() -> Unit = {
        Group("Все стратегии", "${Recipes.ALL.size}") {
            val list = Recipes.ALL.map { it to report?.total(it.id)?.takeIf { x -> x.total > 0 } }.sortedByDescending { it.second?.rate ?: -1.0 }
            Rows(list, 104.dp) { (r, score) -> StrategyLine(r.args, r.title, null, score) { open(r.id) } }
        }
    }
    Page("Стратегии", s, side = all) {
        val fixed = set.strategy != Settings.AUTO
        val tested = report != null
        when {
            fixed -> Group("Сейчас работает") {
                Card {
                    val id = set.strategy
                    val own = id == Recipes.CUSTOM_ID
                    StrategyLine(args(id, set), set.strategyTitle, "Одна на все сервисы, выбрана вручную",
                        report?.total(id)?.takeIf { it.total > 0 }) { if (own) nav.open(Route.CUSTOM) else open(id) }
                    Divider(56.dp)
                    Line(if (tested) "Вернуть подобранные" else "Вернуть обычную", "Своя для каждого сервиса", Icons.refresh,
                        { a.settings { it.copy(strategy = Settings.AUTO) } }) {}
                }
            }
            tested -> Group("Сейчас работают", report.time.takeIf { it > 0 }?.let { "Подобраны " + day(it).removePrefix("сегодня ") }) { NowRows(s, open = open) }
            else -> TextCard {
                PacketMark(listOf("-d1", "-s0+sm"))
                Label("Найдём то, что работает у вас", T.title)
                Label("Провайдеры блокируют по-разному. Автотест проверит ${Recipes.ALL.size} способов на YouTube, Discord и ваших сайтах. " +
                    "Обход можно не выключать.", T.small)
                Button("Запустить автотест", Look.MAIN, Modifier.fillMaxWidth().padding(top = 8.dp)) { nav.open(Route.TEST) }
            }
        }
        Group(if (tested || fixed) "Найти лучше" else "Другие способы") {
            Card {
                if (tested || fixed) {
                    Line("Автотест", "Проверит ${Recipes.ALL.size} готовых и выберет лучшие", Icons.gauge, { nav.open(Route.TEST) })
                    Divider(56.dp)
                }
                Line("Автоподбор", when (s.build) {
                    is BuildRun.Working -> "Идёт подбор"
                    is BuildRun.Paused -> "На паузе из-за смены сети"
                    is BuildRun.Interrupted -> "Прервался, можно продолжить"
                    is BuildRun.Done -> "Закончен, посмотрите итог"
                    else -> if (tested || fixed) "Соберёт новую, если готовые не справились" else "Нужен, если автотест не помог"
                },
                    Icons.wand, { nav.open(Route.BUILD) })
                Divider(56.dp)
                Line("Своя строка", "Параметры ByeDPI вручную", Icons.edit, { nav.open(Route.CUSTOM) })
            }
        }
        if (set.mine.isNotEmpty()) Group("Мои стратегии", "${set.mine.size}") {
            Rows(set.mine, 104.dp) { m -> StrategyLine(m.args, m.title, "Собрана " + day(m.time).substringBefore(" в "), m.total) { open(m.id) } }
        }
    }
}

/** Сколько адресов каждого сервиса открылось. */
@Composable
private fun Scores(services: List<Service>, score: (Service) -> Score?) = Rows(services) { sv ->
    Line(sv.title) {
        val x = score(sv)
        if (x == null) Label("Не проверена", T.small.of(C.quiet)) else Label("${x.ok} из ${x.total}", T.body.medium().of(scoreColor(x)))
    }
}

@Composable
private fun PacketCard(title: String?, args: List<String>, name: String? = null) = TextCard {
    if (title != null) Label(title, T.small)
    PacketView(args)
    if (name != null) Label(name)
    Label(shortArgs(args), T.mono)
}

@Composable
fun StrategyScreen(id: String, s: UiState, a: Actions, nav: Nav) {
    val set = s.settings
    val r = set.recipe(id)
    val mine = set.mine.firstOrNull { it.id == id }
    // стратегию только что удалили
    if (r == null) { LaunchedEffect(Unit) { nav.back() }; return }
    val sheets = LocalSheets.current
    val trial = s.trial?.takeIf { it.id == id }
    val services = s.services()
    val current = Launcher.current(set, s.network)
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
            if (mine == null) {
                if (set.strategy == id) Button("Вернуть подобранные", modifier = Modifier.fillMaxWidth()) { a.settings { it.copy(strategy = Settings.AUTO) } }
                else Button("Включить для всех сервисов", Look.MAIN, Modifier.fillMaxWidth()) { a.settings { it.copy(strategy = id) } }
            }
            Button(if (trial?.running == true) "Проверяю" else "Проверить ещё раз", modifier = Modifier.fillMaxWidth(), enabled = trial?.running != true) { a.tryRecipe(r) }
        },
        side = {
            if (trial?.error != null) Label(trial.error, T.small.of(C.error))
            if (mine != null) Group("Для чего включена") {
                Rows(services) { sv ->
                    val on = set.strategy == Settings.AUTO && current[sv.id]?.id == id
                    val own = set.score(s.network, sv.id, id)?.let { "${it.percent}%" } ?: "Не проверена"
                    val other = current[sv.id]?.takeIf { !on }?.let { ", работает «${it.title}»" }.orEmpty()
                    ToggleLine(sv.title, own + other, on) { v ->
                        a.settings { it.assign(s.network, sv.id, id, v).copy(strategy = Settings.AUTO) }
                    }
                }
            } else {
                val report = set.reports[s.network]
                Group(report?.time?.takeIf { it > 0 }?.let { "Автотест " + day(it) } ?: "Автотеста ещё не было") {
                    Scores(services) { trial?.scores?.get(it.id) ?: report?.scores?.get(id)?.get(it.id) }
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(r.title, T.screen, Modifier.weight(1f, false))
                if (mine != null) IconButton(Icons.edit, "Переименовать") { sheets.shown = { Rename(mine.title, { sheets.shown = null }) { t -> a.settings { it.rename(id, t) } } } }
            }
            if (mine == null) Label(Packet.explain(r.args), T.small)
        }
        PacketCard(mine?.let { "Собрана " + day(it.time) }, r.args, mine?.let { Packet.title(it.args) })
    }
}

@Composable
private fun ColumnScope.Rename(old: String, close: () -> Unit, save: (String) -> Unit) {
    var text by remember { mutableStateOf(old) }
    val done = { if (text.isNotBlank()) { save(text.trim().take(40)); close() } }
    Label("Название стратегии", T.title, Modifier.padding(bottom = 8.dp))
    Field(text, "Название", { text = it }, type = androidx.compose.ui.text.input.KeyboardType.Text, onDone = done)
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
                if (trial.error != null) Label(trial.error, T.small.of(C.error)) else Group("Открылось") { Scores(s.services()) { trial.scores[it.id] } }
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
