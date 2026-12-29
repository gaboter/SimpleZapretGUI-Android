package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.engine.SearchRun

/** Деления ползунка в минутах, 0 — без ограничения. */
private val MINUTES = listOf(3, 5, 10, 20, 40, 60, 120, 0)

private fun limit(minutes: Int) = when {
    minutes == 0 -> "Без ограничения"
    minutes < 60 -> "$minutes мин"
    else -> "${minutes / 60} ч"
}

@Composable
private fun TimeSlider(minutes: Int, onChange: (Int) -> Unit) {
    val at = MINUTES.indexOf(minutes).takeIf { it >= 0 } ?: MINUTES.lastIndex
    val change by rememberUpdatedState(onChange)
    val last = MINUTES.lastIndex
    TextCard {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Label("Сколько искать", modifier = Modifier.weight(1f))
            Label(limit(MINUTES[at]), T.body.medium())
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(48.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Сколько искать"
                    stateDescription = limit(MINUTES[at])
                    progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..last.toFloat(), last - 1)
                    setProgress { v -> change(MINUTES[v.toInt().coerceIn(0, last)]); true }
                }
                .pointerInput(Unit) {
                    fun pick(x: Float) = change(MINUTES[Math.round(x / size.width * last).coerceIn(0, last)])
                    detectTapGestures { pick(it.x) }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { p, _ -> change(MINUTES[Math.round(p.position.x / size.width * last).coerceIn(0, last)]) }
                },
            Alignment.CenterStart,
        ) {
            val part = at.toFloat() / last
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(C.field))
            Box(Modifier.fillMaxWidth(part).height(4.dp).clip(CircleShape).background(C.accent))
            Box(Modifier.align(BiasAlignment(part * 2 - 1, 0f)).size(24.dp).clip(CircleShape).background(C.accent))
        }
    }
}

private fun time(sec: Int) = if (sec < 60) "$sec с" else "${sec / 60} мин ${sec % 60} с"

@Composable
fun SearchScreen(s: UiState, a: Actions, nav: Nav) {
    val sheets = LocalSheets.current
    val name = { r: Recipe -> s.settings.recipe(r.id)?.title ?: Packet.title(r.args) }
    val wide = Modifier.fillMaxWidth()
    when (val run = s.search) {
        is SearchRun.Working -> {
            val p = run.progress
            val compare = p.stage == Stage.COMPARE
            Page("Подбор", s, nav::back, bar = if (compare) null else ({
                Button("Остановить", modifier = wide) {
                    sheets.shown = {
                        Label("Остановить подбор?", T.title, Modifier.padding(bottom = 8.dp))
                        Button("Включить лучшую из найденных", Look.MAIN, wide) { sheets.shown = null; a.finishSearch() }
                        Button("Бросить, ничего не менять", modifier = wide) { sheets.shown = null; a.cancelSearch() }
                        Button("Искать дальше", modifier = wide) { sheets.shown = null }
                    }
                }
            }), side = {
                Group("Лучшие на сейчас") {
                    Rows(s.services()) { sv ->
                        val f = p.best[sv.id]
                        Line(sv.title, f?.let { "${name(it.recipe)}\nОткрыла ${it.score.ok} из ${it.score.total}" } ?: "Пока ничего не открыло") { if (f != null) Percent(f.score) }
                    }
                }
            }) {
                TextCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spinner()
                        Label(when (p.stage) {
                            Stage.READY -> "Проверяю готовые"
                            Stage.SEARCH -> "Собираю новые"
                            Stage.COMPARE -> "Сравниваю с прежней"
                        }, T.title)
                    }
                    p.part?.let { ProgressLine(it) }
                    Label("Проверено ${p.tried}, прошло ${time(p.seconds)}", T.small)
                    if (p.hard.isNotEmpty()) Label("Ищу решение для: ${p.hard.joinToString()}", T.small)
                }
                Label("Можно свернуть приложение, подбор продолжится. Лучшая включится сама.", T.small)
            }
        }
        is SearchRun.Paused -> Page("Подбор", s, nav::back, center = true, bar = { Button("Остановить", modifier = wide, onClick = a::cancelSearch) }) {
            Message(Icons.pause, C.warn, "Подбор на паузе", "Ждёт, когда вернётся ${run.network.title}. В другой сети блокировки другие, и замеры бы не совпали.")
        }
        is SearchRun.Interrupted -> Page("Подбор", s, nav::back, center = true, bar = {
            Button("Продолжить", Look.MAIN, wide, onClick = a::resumeSearch)
            Button("Начать заново", modifier = wide, onClick = a::startSearch)
        }) { Message(Icons.pause, C.warn, "Подбор прервался", "Android закрыл приложение. Всё, что уже проверено в сети ${run.network.title}, сохранилось.") }
        is SearchRun.Failed -> Page("Подбор", s, nav::back, center = true, bar = {
            Button("Попробовать снова", Look.MAIN, wide, onClick = a::startSearch)
        }) { Message(Icons.warning, C.error, "Подбор не удался", run.reason) }
        is SearchRun.Done -> Page("Подбор", s, nav::back, bar = {
            Button("Готово", Look.MAIN, wide) { nav.open(Route.STRATEGIES); a.closeSearch() }
            Button("Искать ещё", modifier = wide, onClick = a::startSearch)
        }, side = {
            if (run.result.dead.isNotEmpty()) TextCard {
                Label("Не отвечают совсем")
                Label(run.result.dead.joinToString(), T.small.of(C.text))
                Label("Адреса не открываются ни с какой стратегией: заблокированы целиком или не работают. Поможет только VPN.", T.small)
            }
        }) {
            val better = run.result.items.any { it.better }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Label(when {
                    better -> "Включена лучшая"
                    run.result.items.all { it.order.isEmpty() } -> "Ничего не помогло"
                    else -> "Лучше прежней не нашлось"
                }, T.screen)
                Label("Проверено стратегий: ${run.result.tried}", T.small)
            }
            Rows(run.result.items) { i ->
                Line(i.title, when {
                    i.order.isEmpty() -> "Не открывается ни с одной"
                    i.better -> name(i.order.first()) + ", " + i.change
                    else -> name(i.order.first()) + ", осталась прежняя"
                }) { if (i.after.total > 0) Percent(i.after) }
            }
        }
        SearchRun.Idle -> Page("Подбор", s, nav::back, bar = { Button("Начать", Look.MAIN, wide, s.online, a::startSearch) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Найдём то, что работает у вас", T.screen)
                Label("Сначала проверит готовые стратегии, потом соберёт из лучших новые и придумает свои для сайтов, которые пока не открываются. " +
                    "Обход можно не выключать.", T.body.of(C.second))
            }
            TimeSlider(s.settings.searchMinutes) { m -> if (m != s.settings.searchMinutes) a.settings { it.copy(searchMinutes = m) } }
            if (!s.online) Label("Нет интернета", T.small.of(C.error))
        }
    }
}
