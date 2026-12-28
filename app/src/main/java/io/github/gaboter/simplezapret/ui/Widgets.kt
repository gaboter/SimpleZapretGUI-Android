package io.github.gaboter.simplezapret.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun Label(text: String, style: TextStyle = T.body, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

@Composable
fun Button(text: String, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(D.field)).background(if (primary) C.accent else C.field)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 20.dp, vertical = 12.dp),
        Alignment.Center,
    ) {
        Label(text, T.body.copy(color = if (primary) C.onAccent else C.text, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
    }
}

@Composable
fun IconButton(icon: ImageVector, label: String, color: Color = C.second, onClick: () -> Unit) =
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick), Alignment.Center) {
        Icon(icon, color, label = label)
    }

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(D.card)).background(C.card), content = content)

@Composable
fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))

/** Строка списка: значок, название, пояснение и что-нибудь справа. */
@Composable
fun Line(
    title: String, sub: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null,
    right: @Composable () -> Unit = { if (onClick != null) Icon(Icons.chevron) },
) = Row(
    Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    if (icon != null) Icon(icon)
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Label(title)
        if (sub != null) Label(sub, T.small)
    }
    right()
}

@Composable
fun ToggleLine(title: String, sub: String? = null, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Label(title)
        if (sub != null) Label(sub, T.small)
    }
    val x by animateDpAsState(if (on) 21.dp else 3.dp, label = "x")
    val back by animateColorAsState(if (on) C.accent else C.switchBusy, label = "back")
    val dot by animateColorAsState(if (on) C.onAccent else C.second, label = "dot")
    Box(Modifier.size(44.dp, 26.dp).clip(CircleShape).background(back)) {
        Box(Modifier.offset(x, 3.dp).size(20.dp).clip(CircleShape).background(dot))
    }
}

@Composable
fun Field(
    value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    singleLine: Boolean = true, onDone: () -> Unit = {},
) = BasicTextField(
    value, onChange,
    modifier.semantics { contentDescription = hint },
    textStyle = T.body, singleLine = singleLine, maxLines = if (singleLine) 1 else 6,
    cursorBrush = SolidColor(C.accent),
    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
    keyboardActions = KeyboardActions(onAny = { onDone() }),
    decorationBox = { inner ->
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(D.field)).background(C.field)
                .border(1.dp, C.line, RoundedCornerShape(D.field)).heightIn(min = 48.dp).padding(16.dp, 12.dp),
            Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Label(hint, T.body.copy(color = C.quiet))
            inner()
        }
    },
)

@Composable
fun ProgressLine(part: Float) {
    val p by animateFloatAsState(part.coerceIn(0f, 1f), label = "progress")
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(C.field)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape).background(C.accent))
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(color))
