package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.Services
import io.github.gaboter.simplezapret.data.Traffic
import io.github.gaboter.simplezapret.engine.SearchRun
import io.github.gaboter.simplezapret.engine.BypassState

@Composable
fun Home(s: UiState, a: Actions, nav: Nav) = BoxWithConstraints(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(24.dp),
        Arrangement.spacedBy(24.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        val second = T.body.copy(color = C.second, textAlign = TextAlign.Center)
        if (s.crashed) CrashCard(a, nav)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(Traffic.gigabytes(s.traffic), T.screen)
            Label("Трафик за ${Traffic.monthName()}", second)
        }
        PowerSwitch(
            when (s.bypass) {
                is BypassState.On -> Knob.ON
                BypassState.Busy -> Knob.BUSY
                else -> Knob.OFF
            },
            onClick = a::toggle,
        )
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            when (val b = s.bypass) {
                is BypassState.On -> { Label("Обход работает", T.screen); Label(uptime(s.uptime), second) }
                BypassState.Busy -> { Label("Подключаю", T.screen); Label("Обычно это пара секунд", second) }
                BypassState.Off -> { Label("Отключено", T.screen); Label("Нажмите, чтобы включить", second) }
                is BypassState.Failed -> { Label("Не включилось", T.screen.of(C.error)); Label(b.reason, second) }
            }
        }
        val (place, text) = when (s.search) {
            is SearchRun.Working -> Route.SEARCH to "Идёт подбор, проверено ${s.search.progress.tried}"
            is SearchRun.Paused -> Route.SEARCH to "Подбор на паузе"
            else -> Route.STRATEGIES to s.working().joinToString("\n")
        }
        Row(
            Modifier.widthIn(max = 316.dp).fillMaxWidth().clip(RoundedCornerShape(D.field)).background(C.card)
                .clickable(role = Role.Button) { nav.jump(place) }.heightIn(min = 64.dp).padding(16.dp, 10.dp),
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Label("Стратегия", T.small)
                Label(text)
            }
            if (place == Route.STRATEGIES) s.settings.total(s.network, s.settings.strategy)?.let { Percent(it) }
            Icon(Icons.chevron, C.quiet)
        }
        if (s.health.isNotEmpty()) FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            for (service in listOf(Services.discord, Services.youtube)) if (service.id in s.health) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (s.health[service.id]) {
                        true -> Icon(Icons.ok, C.ok, 20.dp, "открывается")
                        false -> Icon(Icons.bad, C.error, 20.dp, "не открывается")
                        null -> Icon(Icons.dot, C.quiet, 20.dp, "проверяется")
                    }
                    Label(service.title, T.small)
                }
            }
            IconButton(Icons.refresh, "Проверить доступность", onClick = a::checkHealth)
        }
    }
    Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { IconButton(Icons.help, "О программе") { nav.open(Route.ABOUT) } }
}

@Composable
private fun CrashCard(a: Actions, nav: Nav) = TextCard(Modifier.padding(top = 32.dp).widthIn(max = 380.dp), C.warnBack) {
    Label("В прошлый раз приложение упало", T.body.medium())
    Label("Отправьте отчёт, и ошибку будет проще исправить", T.small)
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Button("Открыть отчёт", Look.TEXT) { a.dismissCrash(); nav.open(Route.REPORT) }
        Button("Не сейчас", Look.TEXT, onClick = a::dismissCrash)
    }
}

private fun uptime(sec: Long): String {
    val h = sec / 3600
    return if (h > 0) "%d:%02d:%02d".format(h, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
}
