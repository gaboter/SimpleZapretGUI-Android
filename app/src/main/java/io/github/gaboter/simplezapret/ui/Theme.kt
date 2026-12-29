package io.github.gaboter.simplezapret.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gaboter.simplezapret.R

/** Значения из коллекции «SimpleZapret Android» в Figma. */
object C {
    val screen = Color(0xFF0C0F13)
    val panel = Color(0xFF11151A)
    val card = Color(0xFF161B21)
    val field = Color(0xFF20272F)
    val line = Color(0xFF262E37)
    val text = Color(0xFFECEFF3)
    val second = Color(0xFFA3AEBB)
    val quiet = Color(0xFF83909F)
    val accent = Color(0xFF5AB0FF)
    val accentBack = Color(0xFF17293A)
    val onAccent = Color(0xFF06111D)
    val ok = Color(0xFF3FD49B)
    val warn = Color(0xFFF0B44C)
    val warnBack = Color(0xFF2C2415)
    val error = Color(0xFFF2747F)
    val errorBack = Color(0xFF301A1E)
    /** Части пакета, где нет имени сайта. */
    val data = Color(0xFF3A4653)
    val dim = Color(0xB305070A)
    val switchOff = Color(0xFFDD4C4C)
    val switchBusy = Color(0xFF3B506B)
}

@OptIn(ExperimentalTextApi::class)
private fun golos(weight: FontWeight) =
    Font(R.font.golos, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

object T {
    private val golos = FontFamily(golos(FontWeight.Normal), golos(FontWeight.Medium))
    val small = TextStyle(color = C.second, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = golos)
    val body = TextStyle(color = C.text, fontSize = 16.sp, lineHeight = 24.sp, fontFamily = golos)
    val title = TextStyle(color = C.text, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, fontFamily = golos)
    val screen = TextStyle(color = C.text, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium, fontFamily = golos)
    val caption = TextStyle(color = C.second, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, fontFamily = golos)
    val mono = TextStyle(color = C.second, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace)
}

fun TextStyle.of(color: Color) = copy(color = color)
fun TextStyle.medium() = copy(fontWeight = FontWeight.Medium)

object D {
    val field = 12.dp
    val card = 16.dp
}

/** Планшет: слева всегда главный экран, справа разделы в две колонки. */
val LocalWide = compositionLocalOf { false }
