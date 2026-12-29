package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.gaboter.simplezapret.core.Packet
import io.github.gaboter.simplezapret.core.Packet.Kind

private fun DrawScope.dashed(at: Offset, size: Size, radius: Float) = drawRoundRect(
    C.quiet, at, size, CornerRadius(radius),
    Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))),
)

/** Маленький рисунок пакета в строке списка: что разрезано и что уходит с опозданием. */
@Composable
fun PacketMark(args: List<String>) {
    val parts = remember(args) { Packet.of(args) }
    val names = parts.sumOf { p -> p.pieces.count { it.kind == Kind.NAME } }
    Canvas(Modifier.size(72.dp, 20.dp)) {
        fun width(k: Kind) = when (k) {
            Kind.DATA, Kind.FAKE -> 12f; Kind.NAME -> if (names == 1) 24f else 11f; Kind.EXTRA -> 4f; Kind.RECORD -> 1f
        }
        val all = parts.flatMap { p -> p.pieces.map { it.kind to p.late } }
        val gap = 2.dp.toPx()
        val need = all.sumOf { width(it.first).dp.toPx().toDouble() }.toFloat()
        // длинная лесенка сжимается, чтобы колонка осталась ровной
        val k = minOf(1f, (size.width - gap * (all.size - 1)) / need)
        var x = 0f
        for ((kind, late) in all) {
            val w = width(kind).dp.toPx() * k
            val at = Offset(x, if (late) 8.dp.toPx() else 0f)
            val box = Size(w, 12.dp.toPx())
            when (kind) {
                Kind.RECORD -> drawRect(C.text, Offset(x, 0f), Size(w, size.height))
                Kind.FAKE -> dashed(at + Offset(.5f, .5f), Size(w - 1, box.height - 1), gap)
                else -> drawRoundRect(when (kind) { Kind.DATA -> C.data; Kind.NAME -> C.accent; else -> C.text }, at, box, CornerRadius(gap))
            }
            x += w + gap
        }
    }
}

/** Большой рисунок с настоящим именем сайта. */
@Composable
fun PacketView(args: List<String>, host: String = "discord.com") {
    val parts = remember(args, host) { Packet.of(args, host) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).heightIn(min = 64.dp)
            .clearAndSetSemantics { contentDescription = Packet.explain(args) },
        Arrangement.spacedBy(4.dp),
    ) {
        for (p in parts) for (piece in p.pieces) {
            val shape = RoundedCornerShape(6.dp)
            val base = Modifier.padding(top = if (p.late) 20.dp else 0.dp).height(44.dp)
            when (piece.kind) {
                Kind.RECORD -> Box(Modifier.width(2.dp).height(64.dp).background(C.text))
                Kind.EXTRA -> Box(base.width(8.dp).clip(shape).background(C.text))
                Kind.FAKE -> Box(base.drawBehind { dashed(Offset.Zero, size, 6.dp.toPx()) }.padding(horizontal = 10.dp), Alignment.Center) {
                    Label(piece.text, T.mono, maxLines = 1)
                }
                else -> Box(base.clip(shape).background(if (piece.kind == Kind.NAME) C.accent else C.data).padding(horizontal = 10.dp), Alignment.Center) {
                    Label(piece.text, T.mono.of(if (piece.kind == Kind.NAME) C.onAccent else C.text), maxLines = 1)
                }
            }
        }
    }
}

/** Параметры без обманки в начале: её адрес у всех одинаковый и только мешает читать. */
fun shortArgs(args: List<String>) = args.joinToString(" ").removePrefix("-n www.google.com -Qr ")
