package io.github.gaboter.simplezapret.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Те же линейные значки, что в SimpleZapretGUI. */
object Icons {
    private fun icon(path: String, box: Float = 24f, stroke: Float = 1.8f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = box, viewportHeight = box)
            .addPath(
                addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()

    private fun circle(x: Double, y: Double, r: Double) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    val power = icon("M12 3v8M6.3 6.8a8 8 0 1 0 11.4 0")
    val gauge = icon("M4.5 17a8.5 8.5 0 1 1 15 0M12 13l4 -4" + circle(12.0, 13.0, 1.2))
    val search = icon(circle(11.0, 11.0, 6.0) + "M20 20l-4.5 -4.5")
    val sliders = icon("M4 7h10M18 7h2M4 17h4M12 17h8" + circle(16.0, 7.0, 2.0) + circle(10.0, 17.0, 2.0))
    val chevron = icon("M9 6l6 6l-6 6")
    val back = icon("M15 6l-6 6l6 6")
    val close = icon("M6 6l12 12M18 6L6 18")
    val check = icon("M5 12.5l4.5 4.5L19 7.5")
    val refresh = icon("M20 11a8 8 0 0 0 -14.7 -4.3L4 8M4 4v4h4M4 13a8 8 0 0 0 14.7 4.3L20 16M20 20v-4h-4")
    val list = icon("M8 6h12M8 12h12M8 18h12" + circle(4.0, 6.0, .8) + circle(4.0, 12.0, .8) + circle(4.0, 18.0, .8))
    val shield = icon("M12 3l7 3v5c0 4.3 -3 7.5 -7 9c-4 -1.5 -7 -4.7 -7 -9V6zM9 12l2 2l4 -4")
    val log = icon("M14 2.5H6.5a2 2 0 0 0 -2 2v15a2 2 0 0 0 2 2h11a2 2 0 0 0 2 -2V8zM14 2.5V8h5.5M8.5 12.5h7M8.5 16h7")
    val download = icon("M12 4v11M7 10l5 5l5 -5M5 20h14")
    val help = icon("M9 9.2a3 3 0 1 1 4.4 2.7c-.9 .5 -1.4 1.1 -1.4 2.1" + circle(12.0, 17.0, .4) + circle(12.0, 12.0, 9.0))
    val warning = icon("M12 4L21 19.5H3zM12 10v4" + circle(12.0, 16.8, .3))
    val open = icon("M13 4h7v7M20 4l-9 9M17 14v4a2 2 0 0 1 -2 2H6a2 2 0 0 1 -2 -2V9a2 2 0 0 1 2 -2h4")
    val phone = icon("M8.5 2.5h7a2 2 0 0 1 2 2v15a2 2 0 0 1 -2 2h-7a2 2 0 0 1 -2 -2v-15a2 2 0 0 1 2 -2zM11 18.5h2")

    // глифы клавиши, макет 40×40
    const val CROSS = "M32 8L8 32M8 8L32 32"
    const val GLOBE = "M34 20C34 27.732 27.732 34 20 34M34 20C34 12.268 27.732 6 20 6M34 20H6M20 34C12.268 34 6 27.732 6 20" +
        "M20 34C16.148 30.225 14 25.213 14 20C14 14.787 16.148 9.775 20 6M20 34C23.852 30.225 26 25.213 26 20" +
        "C26 14.787 23.852 9.775 20 6M6 20C6 12.268 12.268 6 20 6"
}

@Composable
fun Icon(icon: ImageVector, color: Color = C.second, size: Dp = 24.dp, label: String? = null) =
    Image(rememberVectorPainter(icon), label, Modifier.size(size), colorFilter = ColorFilter.tint(color))
