package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.engine.BuildRun
import io.github.gaboter.simplezapret.engine.Launcher

/** «YouTube, Discord и ваши сайты» */
private fun names(list: List<Service>): String {
    val n = list.map { if (it.id == Services.CUSTOM) "ваши сайты" else it.title }
    return if (n.size < 2) n.joinToString() else n.dropLast(1).joinToString() + " и " + n.last()
}

private fun addressCount(n: Int): String = "$n " + when {
    n % 100 in 11..14 -> "адресов"; n % 10 == 1 -> "адрес"; n % 10 in 2..4 -> "адреса"; else -> "адресов"
}

@Composable
private fun Headline(title: String, text: String) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Label(title, T.screen)
    Label(text, T.small)
}

@Composable
private fun Advice(title: String, text: String, button: String? = null, onClick: () -> Unit = {}) = TextCard(back = C.warnBack) {
    Label(title, T.body.medium())
    Label(text, T.small)
    if (button != null) Button(button, Look.TEXT, onClick = onClick)
}

private val wide = Modifier.fillMaxWidth()

@Composable
private fun OfflinePage(title: String, s: UiState, nav: Nav, retry: () -> Unit) =
    Page(title, s, nav::back, center = true, bar = { Button("Повторить", Look.MAIN, wide, s.online, retry) }) {
        Message(Icons.wifi, C.quiet, "Нет интернета", "Без сети проверять нечего. Подключитесь к Wi-Fi или мобильной сети и начните снова.")
    }

// ---------------------------------------------------------------- автотест
@Composable
fun Test(s: UiState, a: Actions, nav: Nav) {
    val run = s.test
    val services = s.services()
    val busy = s.build is BuildRun.Working
    var off by rememberSaveable { mutableStateOf(listOf<String>()) }
    val chosen = services.filter { it.id !in off }
    val start = { a.startTest(chosen.map { it.id }.toSet()) }
    when {
        run.running -> Running(s, a, nav)
        run.error != null && !run.error.startsWith("Нет интернета") ->
            Page("Автотест", s, nav::back, center = true, bar = { Button("Повторить", Look.MAIN, wide) { a.closeTest(); start() } }) {
                Message(Icons.warning, C.warn, "Автотест прервался", run.error)
            }
        !s.online || run.error != null -> OfflinePage("Автотест", s, nav) { a.closeTest(); start() }
        run.finished -> Finished(s, a, nav, services.filter { it.id in run.services }, start)
        run.stopped -> {
            val best = AutoTest.pick(services.filter { it.id in run.services }, run.scores) { s.tried(run.scores) }
            Page("Автотест", s, nav::back, bar = {
                Button("Начать заново", Look.MAIN, wide, onClick = start)
                if (best.isNotEmpty()) Button("Включить лучшие", modifier = wide) { a.enableBest(); nav.back() }
            }) {
                Headline("Проверено ${run.scores.keys.count { it != Recipes.NONE.id }} из ${Recipes.ALL.size}",
                    "Работает прежняя стратегия. Можно включить лучшие из проверенных или пройти тест до конца.")
                if (best.isNotEmpty()) Group("Лучшие из проверенных") {
                    Rows(services.filter { it.id in best }, 104.dp) { sv ->
                        val r = s.settings.recipe(best[sv.id]!!.main) ?: Recipes.NONE
                        StrategyLine(r.args, sv.title, r.title, run.scores[r.id]?.get(sv.id))
                    }
                }
            }
        }
        else -> Page("Автотест", s, nav::back, bar = { Button("Начать", Look.MAIN, wide, chosen.isNotEmpty() && !busy, start) }) {
            Label("Проверит ${Recipes.ALL.size} готовых стратегий и выберет лучшую для каждого сервиса. Займёт пару минут, обход можно не отключать.", T.body.of(C.second))
            if (busy) Label("Сейчас идёт автоподбор. Автотест можно начать, когда он закончится.", T.small.of(C.warn))
            Group("Что проверить") {
                Rows(services) { sv ->
                    ToggleLine(sv.title, if (sv.id == Services.CUSTOM) sv.targets.joinToString { it.host } else addressCount(sv.targets.size), sv.id !in off) { on ->
                        off = if (on) off - sv.id else off + sv.id
                    }
                }
            }
        }
    }
}

private fun UiState.tried(scores: Map<String, *>) = (listOf(Recipes.NONE) + Recipes.ALL + settings.mine.map { it.recipe }).filter { it.id in scores }

@Composable
private fun Running(s: UiState, a: Actions, nav: Nav) {
    val p = s.test.progress
    Page("Автотест", s, nav::back, bar = { Button("Остановить", modifier = wide, onClick = a::stopTest) }, side = {
        val sums = s.tried(s.test.scores).map { r -> r to s.test.scores[r.id]!!.values.fold(Score()) { x, y -> x + y } }.filter { it.second.total > 0 }
        if (sums.isNotEmpty()) Group("Лучшие на сейчас") {
            Rows(sums.filter { it.first != Recipes.NONE }.sortedWith(compareByDescending<Pair<Recipe, Score>> { it.second.rate }.thenByDescending { it.second.total }).take(6) +
                sums.filter { it.first == Recipes.NONE }, 104.dp) { (r, x) ->
                StrategyLine(r.args, r.title, if (r == Recipes.NONE) "Для сравнения" else null, x)
            }
        }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Label(when { p == null -> "Ищу адреса"; p.final -> "Круг ${minOf(5, p.turn + 1)} из 5"; else -> "${minOf(p.done, p.total - 1)} из ${p.total - 1}" }, T.screen, Modifier.weight(1f))
                Label(if (p?.final == true) "Перепроверяю лучшие" else "Быстрая проверка", T.small, Modifier.padding(bottom = 6.dp))
            }
            ProgressLine(p?.let { if (it.final) .6f + .4f * it.done / it.total else .6f * it.done / it.total } ?: 0f)
            if (p?.final == true) Label("Один удачный проход бывает случайным, поэтому лучшие проверяются по пять раз", T.small)
            else p?.let { s.settings.recipe(it.recipe) }?.let { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    PacketMark(r.args)
                    Label(r.title, T.small, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Finished(s: UiState, a: Actions, nav: Nav, services: List<Service>, again: () -> Unit) {
    val current = Launcher.current(s.settings, s.network)
    fun score(sv: Service) = s.settings.score(s.network, sv.id, current[sv.id]?.id.orEmpty()) ?: Score()
    val good = services.filter { score(it).percent >= 80 }
    val weak = services - good.toSet()
    if (services.none { sv -> s.test.scores.values.any { (it[sv.id]?.ok ?: 0) > 0 } }) {
        return Page("Автотест", s, nav::back, center = true, bar = {
            Button("Открыть автоподбор", Look.MAIN, wide) { a.closeTest(); nav.back(); nav.open(Route.BUILD) }
            Button("Проверить заново", modifier = wide, onClick = again)
        }) {
            Message(Icons.bad, C.error, "Ни одна не помогла",
                "Готовые стратегии не открыли ${names(services)}. Прежняя стратегия осталась. Автоподбор попробует собрать новую.")
        }
    }
    Page("Автотест", s, nav::back, bar = {
        Button("Готово", Look.MAIN, wide) { a.closeTest(); nav.back() }
        Button("Проверить заново", modifier = wide, onClick = again)
    }, side = {
        if (weak.isNotEmpty()) Advice((if (weak.size == 1 && weak[0].id == Services.CUSTOM) "Мои сайты открываются" else names(weak).replaceFirstChar(Char::uppercase) + if (weak.size == 1) " открывается" else " открываются") + " через раз",
            "Автоподбор попробует собрать отдельную стратегию", "Открыть автоподбор") { a.closeTest(); nav.back(); nav.open(Route.BUILD) }
    }) {
        Headline(when {
            good.isEmpty() -> "Лучшие найдены, но сбоят"
            else -> names(good).replaceFirstChar(Char::uppercase) + if (good.size == 1 && good[0].id != Services.CUSTOM) " открывается" else " открываются"
        }, "Лучшие стратегии уже включены для этой сети")
        Group("Включены") { NowRows(s, services) }
    }
}

// ---------------------------------------------------------------- автоподбор
@Composable
fun BuildScreen(s: UiState, a: Actions, nav: Nav) {
    when (val run = s.build) {
        BuildRun.Idle -> BuildStart(s, a, nav)
        is BuildRun.Working -> BuildWork(run, s, a, nav)
        is BuildRun.Paused -> Page("Автоподбор", s, nav::back, center = true, bar = {
            if (s.online) Button("Начать заново для ${s.network.title}", Look.MAIN, wide, onClick = a::restartBuild)
            Button("Остановить", modifier = wide) { a.stopBuild(false) }
        }) {
            Message(Icons.pause, C.warn, "Подбор на паузе",
                (if (s.online) "Вы перешли в другую сеть, а для каждой нужна своя стратегия." else "Пропала сеть.") +
                    " Вернитесь в ${if (run.network == Network.WIFI) "Wi-Fi" else "мобильную сеть"}, и подбор продолжится с этапа ${run.stage.ordinal + 1}.")
        }
        is BuildRun.Interrupted -> Page("Автоподбор", s, nav::back, center = true, bar = {
            Button("Продолжить с этапа ${run.stage.ordinal + 1}", Look.MAIN, wide, onClick = a::resumeBuild)
            Button("Начать заново", modifier = wide, onClick = a::closeBuild)
        }) {
            Message(Icons.warning, C.warn, "Подбор прервался",
                "Приложение закрылось на этапе ${run.stage.ordinal + 1}. Найденное сохранено, можно продолжить с этого места.")
        }
        is BuildRun.Failed ->
            if (run.reason.startsWith("Нет интернета")) OfflinePage("Автоподбор", s, nav, a::closeBuild)
            else Page("Автоподбор", s, nav::back, center = true, bar = { Button("Понятно", Look.MAIN, wide, onClick = a::closeBuild) }) {
                Message(Icons.warning, C.warn, "Подбор прервался", run.reason)
            }
        is BuildRun.Done -> BuildDone(run.result, s, a, nav)
    }
}

@Composable
private fun BuildStart(s: UiState, a: Actions, nav: Nav) {
    val services = s.services()
    val tested = s.settings.tested(s.network)
    val current = Launcher.current(s.settings, s.network)
    val scores = services.associate { sv -> sv.id to s.settings.score(s.network, sv.id, current[sv.id]?.id.orEmpty()) }
    val perfect = { id: String -> scores[id]?.let { it.total > 0 && it.ok == it.total } == true }
    var anyway by rememberSaveable { mutableStateOf(false) }
    var on by rememberSaveable { mutableStateOf(services.map { it.id }.filterNot(perfect)) }
    when {
        !s.online -> OfflinePage("Автоподбор", s, nav) {}
        !tested && !anyway -> Page("Автоподбор", s, nav::back, center = true, bar = {
            Button("Запустить автотест", Look.MAIN, wide) { nav.back(); nav.open(Route.TEST) }
            Button("Подобрать с нуля", modifier = wide) { anyway = true }
        }) {
            Message(Icons.gauge, C.accent, "Сначала автотест", "За пару минут он проверит ${Recipes.ALL.size} готовых стратегий. " +
                "Возможно, подбирать ничего не придётся. А если придётся, подбор начнёт с лучшей из них.")
        }
        services.isNotEmpty() && services.all { perfect(it.id) } && !anyway -> Page("Автоподбор", s, nav::back, center = true, bar = {
            Button("Понятно", Look.MAIN, wide, onClick = nav::back)
            Button("Всё равно подобрать", modifier = wide) { anyway = true; on = services.map { it.id } }
        }) {
            Message(Icons.ok, C.ok, "Подбирать нечего", "По проверкам ${names(services)} открываются на 100%. Если что-то перестанет работать, вернитесь сюда.")
        }
        else -> Page("Автоподбор", s, nav::back, bar = {
            Button("Начать подбор", Look.MAIN, wide, on.isNotEmpty() && !s.test.running) { a.startBuild(on.toSet()) }
        }, side = {
            Group("Как подбирать") {
                Card {
                    Line("Основа", if (tested) current.filterKeys { it in on }.values.map { it.title }.distinct().joinToString().ifEmpty { "Ничего не выбрано" } else "С нуля", Icons.flow)
                    if (s.settings.mySites.isNotEmpty()) {
                        Divider(56.dp)
                        Line("Какие сайты проверять", s.settings.mySites.take(8).joinToString(), Icons.list, { nav.open(Route.SITES) })
                    }
                }
            }
            Label("Обычно несколько минут. Приложение можно свернуть, подбор продолжится. Обход можно не отключать.", T.small)
        }) {
            Label("Соберёт стратегию по частям под вашу сеть. Нужен там, где готовые не справились.", T.body.of(C.second))
            if (s.test.running) Label("Сейчас идёт автотест. Подбор можно начать, когда он закончится.", T.small.of(C.warn))
            Group("Что подбирать") {
                Rows(services) { sv ->
                    ToggleLine(sv.title, scores[sv.id]?.let { if (perfect(sv.id)) "Уже открывается, 100%" else "Сейчас ${it.percent}%" } ?: "Не проверялся", sv.id in on) { v ->
                        on = if (v) on + sv.id else on - sv.id
                    }
                }
            }
        }
    }
}

/** Адрес для рисунка: свой сайт понятнее, если подбирают для него. */
private fun UiState.sample(ids: Set<String>) = when {
    Services.DISCORD in ids || ids.isEmpty() -> "discord.com"
    Services.YOUTUBE in ids -> "youtube.com"
    else -> settings.mySites.firstOrNull() ?: "discord.com"
}

@Composable
private fun BuildWork(run: BuildRun.Working, s: UiState, a: Actions, nav: Nav) {
    val p = run.progress
    val sheets = LocalSheets.current
    val titles = Services.enabled(emptySet(), s.settings.mySites).associate { it.id to it.title }
    val stop = {
        val good = p.found.filter { it.value.score.ok > 0 && Recipes.byId(it.value.recipe.id) == null }
        sheets.shown = {
            Label("Остановить подбор?", T.title)
            Label(if (good.isEmpty()) "Новых стратегий пока нет, работает прежняя." else "Уже найдено: " +
                good.entries.joinToString { (id, f) -> "${titles[id] ?: id} ${f.score.percent}%" } + ". Это можно сохранить, но проверить до конца не успели.",
                T.body.of(C.second), Modifier.padding(bottom = 8.dp))
            if (good.isNotEmpty()) Button("Сохранить и остановить", Look.MAIN, wide) { sheets.shown = null; a.stopBuild(true) }
            Button("Продолжить подбор", if (good.isEmpty()) Look.MAIN else Look.SECOND, wide) { sheets.shown = null }
            Button(if (good.isEmpty()) "Остановить" else "Остановить без сохранения", Look.DANGER, wide) { sheets.shown = null; a.stopBuild(false) }
        }
    }
    Page("Автоподбор", s, nav::back, bar = { Button("Остановить", modifier = wide, onClick = stop) }, side = {
        Group("Этапы", "${p.stage.ordinal + 1} из 5") {
            Card {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Stage.entries.forEach { st ->
                        Row(wide.padding(16.dp, 8.dp), Arrangement.spacedBy(16.dp), if (p.notes[st] == null) Alignment.CenterVertically else Alignment.Top) {
                            when {
                                st < p.stage -> Icon(Icons.ok, C.ok, label = "готово")
                                st == p.stage -> Spinner()
                                else -> Icon(Icons.dot, C.quiet)
                            }
                            Column {
                                Label(st.title, (if (st == p.stage) T.body.medium() else T.body).of(if (st > p.stage) C.quiet else C.text))
                                p.notes[st]?.let { Label(it, T.small) }
                            }
                        }
                    }
                }
            }
        }
        if (p.found.isNotEmpty()) Group("Найдено") {
            Rows(p.found.entries.toList(), 104.dp) { (id, f) -> StrategyLine(f.recipe.args, titles[id] ?: id, f.recipe.title, f.score) }
        }
    }) {
        TextCard {
            val r = p.trying
            Label(when { r == null -> "Ищу адреса сайтов"; r == Recipes.NONE -> "Проверяю без обхода"; p.stage == Stage.COMPARE -> "Сравниваю"; else -> "Пробую" }, T.small)
            PacketView(r?.args.orEmpty(), s.sample(p.found.keys))
            // место под две строки, чтобы карточка не прыгала на каждом варианте
            Column(Modifier.heightIn(min = 68.dp)) {
                Label(if (r == null || r == Recipes.NONE) "Соединение целиком, имя сайта на виду" else Packet.title(r.args))
                if (r != null && r != Recipes.NONE) Label(shortArgs(r.args), T.mono)
            }
        }
    }
}

@Composable
private fun BuildDone(result: BuildResult, s: UiState, a: Actions, nav: Nav) {
    val better = result.items.filter { it.better }
    val rest = result.items.filter { !it.better && !it.open }
    val again = { a.closeBuild() }
    val close = { a.closeBuild(); nav.back() }
    val dead: @Composable () -> Unit = {
        if (result.dead.isNotEmpty()) Advice(result.dead.joinToString() + ": нет ответа",
            "Адрес не отвечает совсем, поэтому никакая стратегия его не откроет. Скорее всего, блокировка по IP, тут нужен VPN.")
    }
    val table: @Composable (String) -> Unit = { title ->
        Group(title) {
            Rows(result.items) { x ->
                Line(x.title) {
                    if (x.open) return@Line Label("Без обхода", T.small.of(C.ok))
                    val after = if (x.better || better.isEmpty() && x.recipe != null) x.after else x.before
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Label("${x.before.percent}%", T.body.of(C.quiet))
                        Icon(Icons.chevron, C.quiet, 16.dp)
                        Label("${after.percent}%", T.body.medium().of(scoreColor(after)))
                    }
                }
            }
        }
    }
    when {
        better.isNotEmpty() -> Page("Автоподбор", s, nav::back, bar = {
            Button("Включить", Look.MAIN, wide) { a.acceptBuild(true); nav.back() }
            Button("Сохранить, но не включать", modifier = wide) { a.acceptBuild(false); nav.back() }
        }, side = {
            dead()
            better.map { it.recipe!! }.distinct().forEach { r ->
                val own = better.filter { it.recipe == r }.joinToString { it.title }
                TextCard {
                    Label(if (better.map { it.recipe }.distinct().size == 1) "Ваша стратегия" else "Для чего: $own", T.small)
                    PacketView(r.args, s.sample(better.filter { it.recipe == r }.map { it.service }.toSet()))
                    Label(Packet.title(r.args))
                    Label(shortArgs(r.args), T.mono)
                }
            }
        }) {
            Headline(if (rest.isEmpty()) "Собрана стратегия лучше прежней" else "Лучше стало для " + better.joinToString { if (it.service == Services.CUSTOM) "ваших сайтов" else it.title },
                "Проверена ещё четыре раза на тех же адресах, что и прежняя")
            table("Было и стало")
        }
        rest.isEmpty() && result.items.isNotEmpty() -> Page("Автоподбор", s, nav::back, center = true, bar = {
            Button("Понятно", Look.MAIN, wide, onClick = close)
        }) {
            Message(Icons.ok, C.ok, "Подбирать нечего", "Всё, что отвечает, открывается и без обхода.")
            dead()
        }
        rest.any { it.before.ok > 0 } -> Page("Автоподбор", s, nav::back, bar = {
            Button("Готово", Look.MAIN, wide, onClick = close)
            Button("Подобрать ещё раз", modifier = wide, onClick = again)
        }, side = { dead() }) {
            Headline("Прежняя стратегия не хуже", "Новая не дала выигрыша, поэтому всё осталось как было")
            table("Было и стало")
            Label("Вечером провайдер может блокировать строже. Повторите подбор в другое время.", T.small)
        }
        else -> Page("Автоподбор", s, nav::back, center = true, bar = {
            Button("Открыть детектор", Look.MAIN, wide) { a.closeBuild(); nav.open(Route.DETECTOR) }
            Button("Подобрать ещё раз", modifier = wide, onClick = again)
        }) {
            Message(Icons.bad, C.error, "Подобрать не удалось", (if (result.tried > 0) "Проверено вариантов: ${result.tried}, ни один не помог. " else "Адреса не отвечают совсем. ") +
                "Прежняя стратегия осталась. Детектор покажет, как именно блокируют сайты.")
        }
    }
}
