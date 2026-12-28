package io.github.gaboter.simplezapret.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Knob(val x: Float, val w: Float, val color: Color, val glyph: String?, val stroke: Float, val label: String) {
    OFF(6f, 40f, C.switchOff, Icons.CROSS, 5f, "Отключено"),
    ON(18f, 40f, C.ok, Icons.GLOBE, 4f, "Работает"),
    BUSY(6f, 52f, C.switchBusy, null, 0f, "Подключается"),
}

private val OutCubic = CubicBezierEasing(.33f, 1f, .68f, 1f)
private val InOutCubic = CubicBezierEasing(.65f, 0f, .35f, 1f)

/** Свич обхода: макет 64×64, клавиша на ходу вытягивается, пока подключается — по краю бежит отрезок. */
@Composable
fun PowerSwitch(state: Knob, size: Dp = 160.dp, onClick: () -> Unit) {
    var from by remember { mutableStateOf(state) }
    var shown by remember { mutableStateOf(state) }
    val move = remember { Animatable(1f) }
    LaunchedEffect(state) {
        if (state != shown) {
            from = shown
            shown = state
            move.snapTo(0f)
            move.animateTo(1f, tween(380, easing = LinearEasing))
        }
    }
    val phase = if (state == Knob.BUSY) {
        rememberInfiniteTransition(label = "busy")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase").value
    } else 0f
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val glyphs = remember { Knob.entries.associateWith { k -> k.glyph?.let { PathParser().parsePathString(it).toPath() } } }

    Canvas(
        Modifier.size(size)
            .clickable(touch, null, onClickLabel = if (state == Knob.OFF) "Включить обход" else "Отключить обход",
                role = Role.Switch, onClick = onClick)
            .semantics { stateDescription = state.label },
    ) {
        val u = this.size.width / 64
        val t = move.value
        drawRoundRect(C.card, cornerRadius = CornerRadius(10 * u))
        drawRoundRect(Color.White.copy(alpha = .06f), topLeft = Offset(.4f * u, .4f * u),
            size = Size(63.2f * u, 63.2f * u), cornerRadius = CornerRadius(9.6f * u), style = Stroke(.5f * u))

        // край по ходу движения уходит раньше, задний догоняет
        val lead = OutCubic.transform(t)
        val tail = InOutCubic.transform(t)
        val right = shown.x + shown.w >= from.x + from.w
        val l = mix(from.x, shown.x, if (right) tail else lead)
        val r = mix(from.x + from.w, shown.x + shown.w, if (right) lead else tail)
        val inset = if (pressed) 1f else 0f
        val knob = Rect((l + inset) * u, (6 + inset) * u, (r - inset) * u, (58 - inset) * u)
        val shape = Path().apply { addRoundRect(RoundRect(knob, CornerRadius(4 * u))) }
        drawPath(shape, from.color)
        // новый цвет вливается со стороны движения
        val w = knob.width * tail
        clipRect(if (right) knob.right - w else knob.left, knob.top, if (right) knob.right else knob.left + w, knob.bottom) {
            drawPath(shape, shown.color)
        }
        clipPath(shape) {
            if (from.glyph != shown.glyph && t < 1f) {
                glyph(glyphs[from], from, knob, u, (1 - t / .45f).coerceIn(0f, 1f))
                glyph(glyphs[shown], shown, knob, u, ((t - .4f) / .6f).coerceIn(0f, 1f))
            } else {
                glyph(glyphs[shown], shown, knob, u, 1f)
            }
        }
        if (state == Knob.BUSY) {
            val track = Path().apply {
                addRoundRect(RoundRect(Rect(3 * u, 3 * u, 61 * u, 61 * u), CornerRadius(7 * u)))
            }
            val measure = PathMeasure().apply { setPath(track, true) }
            val part = Path()
            val len = measure.length
            val a = phase * len
            val b = a + .28f * len
            measure.getSegment(a, minOf(b, len), part)
            if (b > len) measure.getSegment(0f, b - len, part)
            drawPath(part, C.accent, style = Stroke(4 * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private fun DrawScope.glyph(path: Path?, k: Knob, knob: Rect, u: Float, alpha: Float) {
    if (path == null || alpha <= .01f) return
    val s = u * (.75f + .25f * alpha)
    withTransform({
        translate(knob.center.x - 20 * s, knob.center.y - 20 * s)
        scale(s, s, Offset.Zero)
    }) {
        drawPath(path, C.card, alpha = alpha, style = Stroke(k.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
