package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Settings

private enum class Step { OK, WARN, BAD, WAIT, NONE }

/** Устройство, DNS, провайдер, сайт: до какого места дошло соединение. */
private fun steps(k: Kind?): List<Step> = when (k) {
    null -> listOf(Step.OK, Step.OK, Step.WAIT, Step.NONE)
    Kind.NONE, Kind.IP_OK -> List(4) { Step.OK }
    Kind.DNS, Kind.DNS_FAIL -> listOf(Step.OK, Step.BAD, Step.NONE, Step.NONE)
    Kind.SLOW -> listOf(Step.OK, Step.OK, Step.WARN, Step.OK)
    Kind.UNKNOWN -> listOf(Step.OK, Step.OK, Step.WARN, Step.NONE)
    else -> listOf(Step.OK, Step.OK, Step.BAD, Step.NONE)
}

private fun Step.color() = when (this) { Step.OK -> C.ok; Step.WARN -> C.warn; Step.BAD -> C.error; else -> C.quiet }

@Composable
fun DetectorScreen(s: UiState, a: Actions, nav: Nav) {
    var text by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    val running = s.detections.any { it.kind == null || it.kind.bypass && it.withBypass == null && !it.stopped }
    val check = {
        wrong = Hosts.parse(text).isEmpty()
        if (!wrong) { a.detect(text); text = "" }
    }
    val wideScreen = LocalWide.current
    val mine = s.settings.mySites
    val quick: @Composable () -> Unit = {
        Group("Проверить сразу") {
            Rows(listOf("YouTube" to "youtube.com", "Discord" to "discord.com") + if (mine.isEmpty()) emptyList() else listOf("Мои сайты" to mine.joinToString())) { (title, hosts) ->
                Line(title, hosts, onClick = { wrong = false; a.detect(hosts) })
            }
        }
    }
    Page("Детектор", side = if (wideScreen && s.detections.isNotEmpty()) ({
        s.detections.filterIndexed { i, _ -> i % 2 == 1 }.forEach { DetectionCard(it, s.settings, a, nav) }
        quick()
    }) else null) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(text, "Адрес сайта", { text = it; wrong = false }, Modifier.weight(1f), wrong, onDone = check)
                if (running) Button("Остановить", onClick = a::stopDetect) else Button("Проверить", Look.MAIN, enabled = text.isNotBlank(), onClick = check)
            }
            if (wrong) Label("Не похоже на адрес. Например: discord.com", T.small.of(C.error))
            else if (s.detections.isEmpty()) Label("Покажет, на каком шаге провайдер ограничивает сайт и поможет ли обход", T.small)
        }
        s.detections.filterIndexed { i, _ -> !wideScreen || i % 2 == 0 }.forEach { DetectionCard(it, s.settings, a, nav) }
        if (!wideScreen || s.detections.isEmpty()) quick()
    }
}

@Composable
private fun DetectionCard(d: Detection, settings: Settings, a: Actions, nav: Nav) = TextCard {
    val kind = d.kind
    Column {
        Label(d.host, T.body.medium())
        Label(kind?.title ?: "Проверяю", T.small.of(when {
            kind == null -> C.second
            kind == Kind.NONE || kind == Kind.IP_OK -> C.ok
            kind == Kind.SLOW || kind == Kind.UNKNOWN -> C.warn
            else -> C.error
        }))
    }
    RouteView(steps(kind))
    if (kind == null) return@TextCard
    Label((d.notes + kind.detail).joinToString(" "), T.small)
    if (!kind.bypass || d.stopped) return@TextCard
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        when (d.withBypass) {
            null -> { Spinner(20.dp); Label("Проверяю с обходом", T.small.of(C.text)) }
            true -> { Icon(Icons.ok, C.ok, 20.dp); Label("С обходом открывается", T.small.of(C.text)) }
            false -> { Icon(Icons.bad, C.error, 20.dp); Label("С обходом пока не открывается", T.small.of(C.text)) }
        }
    }
    val listed = Services.enabled(emptySet(), settings.mySites).any { sv -> sv.hosts.any { d.host == it || d.host.endsWith(".$it") } }
    if (!listed && d.withBypass != null) Button("Добавить в мои сайты", Look.TEXT) { a.settings { it.copy(mySites = (it.mySites + d.host).distinct()) } }
    if (listed && d.withBypass == false) Button("Подобрать стратегию", Look.TEXT) { nav.jump(Route.SEARCH) }
}

@Composable
private fun RouteView(steps: List<Step>) = Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        val cell = size.width / 4
        val skip = 14.dp.toPx()
        for (i in 0..2) {
            val color: Color = if (steps[i + 1] == Step.NONE) C.line else steps[i].color()
            drawLine(color, Offset(cell * (i + .5f) + skip, size.height / 2), Offset(cell * (i + 1.5f) - skip, size.height / 2), 2.dp.toPx())
        }
    }
    Row {
        listOf("Устройство", "DNS", "Провайдер", "Сайт").forEachIndexed { i, name ->
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
                val st = steps[i]
                when (st) {
                    Step.OK -> Icon(Icons.ok, C.ok, 20.dp); Step.WARN -> Icon(Icons.warning, C.warn, 20.dp)
                    Step.BAD -> Icon(Icons.bad, C.error, 20.dp); Step.WAIT -> Spinner(20.dp); Step.NONE -> Icon(Icons.dot, C.quiet, 20.dp)
                }
                Label(name, T.caption.of(if (st == Step.BAD || st == Step.WARN) st.color() else C.second), maxLines = 1)
            }
        }
    }
}
