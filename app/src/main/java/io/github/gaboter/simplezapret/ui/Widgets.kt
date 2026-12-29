package io.github.gaboter.simplezapret.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.Score

@Composable
fun Label(text: String, style: TextStyle = T.body, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

enum class Look { MAIN, SECOND, DANGER, TEXT }

@Composable
fun Button(text: String, look: Look = Look.SECOND, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val back = when {
        look == Look.TEXT -> Color.Transparent
        !enabled -> C.card
        look == Look.MAIN -> C.accent
        look == Look.DANGER -> C.errorBack
        else -> C.field
    }
    val color = when {
        !enabled -> C.quiet
        look == Look.MAIN -> C.onAccent
        look == Look.DANGER -> C.error
        look == Look.TEXT -> C.accent
        else -> C.text
    }
    Box(
        modifier.clip(RoundedCornerShape(D.field)).background(back)
            .clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp)
            .padding(horizontal = if (look == Look.TEXT) 0.dp else 20.dp, vertical = 12.dp),
        if (look == Look.TEXT) Alignment.CenterStart else Alignment.Center,
    ) { Label(text, T.body.medium().copy(color = color, textAlign = TextAlign.Center)) }
}

@Composable
fun IconButton(icon: ImageVector, label: String, color: Color = C.second, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        Icon(icon, color, label = label)
    }

@Composable
fun Card(modifier: Modifier = Modifier, back: Color = C.card, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(D.card)).background(back), content = content)

/** Карточка с текстом и отступами. */
@Composable
fun TextCard(modifier: Modifier = Modifier, back: Color = C.card, content: @Composable ColumnScope.() -> Unit) =
    Card(modifier, back) { Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp), content = content) }

@Composable
fun Divider(inset: Dp = 16.dp) = Box(Modifier.fillMaxWidth().padding(start = inset, end = 16.dp).height(1.dp).background(C.line))

/** Подзаголовок и то, что под ним. */
@Composable
fun Group(title: String, right: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Label(title, T.small.medium(), Modifier.weight(1f).semantics { heading() })
        if (right != null) Label(right, T.small.of(C.quiet))
    }
    content()
}

/** Карточка со строками, между ними линии. */
@Composable
fun <X> Rows(items: List<X>, inset: Dp = 16.dp, row: @Composable (X) -> Unit) = Card {
    items.forEachIndexed { i, x ->
        if (i > 0) Divider(inset)
        row(x)
    }
}

/** Строка списка: что-нибудь слева, название, пояснение и что-нибудь справа. */
@Composable
fun Line(
    title: String, sub: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null,
    left: (@Composable () -> Unit)? = icon?.let { { Icon(it) } },
    right: @Composable () -> Unit = { if (onClick != null) Icon(Icons.chevron, C.quiet) },
) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    left?.invoke()
    Column(Modifier.weight(1f)) {
        Label(title)
        if (sub != null) Label(sub, T.small)
    }
    right()
}

@Composable
fun ToggleLine(title: String, sub: String? = null, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Label(title)
        if (sub != null) Label(sub, T.small)
    }
    val x by animateDpAsState(if (on) 24.dp else 4.dp, label = "x")
    val back by animateColorAsState(if (on) C.accent else C.field, label = "back")
    val dot by animateColorAsState(if (on) C.onAccent else C.quiet, label = "dot")
    Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(back)) {
        Box(Modifier.offset(x, 4.dp).size(24.dp).clip(CircleShape).background(dot))
    }
}

@Composable
fun Field(
    value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, wrong: Boolean = false,
    icon: ImageVector? = null, lines: Int = 1, style: TextStyle = T.body, type: KeyboardType = KeyboardType.Uri, onDone: () -> Unit = {},
) {
    val touch = remember { MutableInteractionSource() }
    val focused by touch.collectIsFocusedAsState()
    val border = if (wrong) C.error else if (focused) C.accent else C.line
    BasicTextField(
        value, onChange, modifier.semantics { contentDescription = hint },
        textStyle = style.of(C.text), singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 8,
        cursorBrush = SolidColor(C.accent), interactionSource = touch,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type),
        keyboardActions = KeyboardActions(onAny = { onDone() }),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(D.field)).background(C.card)
                    .border(if (focused || wrong) 1.5.dp else 1.dp, border, RoundedCornerShape(D.field))
                    .heightIn(min = 52.dp).padding(16.dp, 12.dp),
                Arrangement.spacedBy(12.dp), if (lines == 1) Alignment.CenterVertically else Alignment.Top,
            ) {
                if (icon != null) Icon(icon, C.quiet)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Label(hint, style.of(C.quiet), maxLines = if (lines == 1) 1 else 3)
                    inner()
                }
            }
        },
    )
}

@Composable
fun ProgressLine(part: Float) {
    val p by animateFloatAsState(part.coerceIn(0f, 1f), label = "progress")
    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(C.field)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape).background(C.accent))
    }
}

@Composable
fun Spinner(size: Dp = 24.dp, color: Color = C.accent) {
    val turn by rememberInfiniteTransition(label = "wait")
        .animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "turn")
    Box(Modifier.rotate(turn)) { Icon(Icons.wait, color, size) }
}

fun scoreColor(s: Score) = when { s.percent >= 90 -> C.ok; s.percent >= 50 -> C.warn; else -> C.error }

@Composable
fun Percent(score: Score?) =
    if (score == null || score.total == 0) Label("Не проверена", T.small.of(C.quiet))
    else Label("${score.percent}%", T.body.medium().of(scoreColor(score)))

/** Значок, заголовок и пояснение по центру: пустой список, пауза, неудача. */
@Composable
fun Message(icon: ImageVector, color: Color, title: String, text: String) = Column(
    Modifier.fillMaxWidth().padding(24.dp, 32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally,
) {
    Icon(icon, color, 40.dp)
    Label(title, T.title.copy(textAlign = TextAlign.Center), Modifier.padding(top = 8.dp).semantics { heading() })
    Label(text, T.body.copy(color = C.second, textAlign = TextAlign.Center), Modifier.widthIn(max = 420.dp))
}

@Composable
fun NetworkChip(s: UiState) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.wifi, C.quiet, 16.dp)
    Label(if (s.online) s.network.title else "Нет сети", T.small)
}

/** Панель снизу: содержимое задаёт экран, рисует корень приложения. */
class Sheets { var shown by mutableStateOf<(@Composable ColumnScope.() -> Unit)?>(null) }
val LocalSheets = staticCompositionLocalOf { Sheets() }

/**
 * Страница раздела. На телефоне заголовок и кнопки закреплены, всё остальное прокручивается одной колонкой.
 * На планшете side уходит во вторую колонку, а кнопки встают под содержимым первой.
 *
 * @param center содержимое по центру свободного места
 */
@Composable
fun Page(
    title: String, s: UiState? = null, back: (() -> Unit)? = null, center: Boolean = false,
    tools: @Composable RowScope.() -> Unit = {}, bar: (@Composable ColumnScope.() -> Unit)? = null,
    side: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val wide = LocalWide.current
    val gap = if (wide) 24.dp else 16.dp
    Column(Modifier.fillMaxSize()) {
        // у раздела на планшете заголовок уже есть в верхнем ряду
        if (!wide || back != null) Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = if (back != null) gap - 12.dp else gap, end = gap),
            Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
        ) {
            if (back != null) IconButton(Icons.back, "Назад", C.text, back)
            Label(title, if (back != null) T.title else T.screen, Modifier.weight(1f).semantics { heading() }, maxLines = 1)
            if (s != null && !wide) NetworkChip(s)
            tools()
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val full = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = if (center) full else 0.dp)
                .padding(start = gap, end = gap, top = if (wide && back == null) 16.dp else 8.dp, bottom = 24.dp),
                if (center) Arrangement.Center else Arrangement.Top) {
                if (wide && !center) Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f), Arrangement.spacedBy(24.dp)) {
                        content()
                        if (bar != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { bar() }
                    }
                    Column(Modifier.weight(1f), Arrangement.spacedBy(24.dp)) { side?.invoke(this) }
                } else Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp), if (center) Alignment.CenterHorizontally else Alignment.Start) {
                    content()
                    side?.invoke(this)
                    if (wide && bar != null) Column(Modifier.width(360.dp), Arrangement.spacedBy(8.dp)) { bar() }
                }
            }
        }
        if (!wide && bar != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))
            Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(8.dp)) { bar() }
        }
    }
}
