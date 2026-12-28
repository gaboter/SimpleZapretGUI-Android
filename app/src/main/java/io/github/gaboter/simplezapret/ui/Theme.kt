package io.github.gaboter.simplezapret.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Значения из коллекции «SimpleZapret Android» в Figma. */
object C {
    val screen = Color(0xFF0E141B)
    val panel = Color(0xFF0B1016)
    val card = Color(0xFF151D27)
    val field = Color(0xFF1C2632)
    val line = Color(0xFF263241)
    val text = Color(0xFFE7EDF3)
    val second = Color(0xFF8A9AAD)
    val quiet = Color(0xFF73849A)
    val accent = Color(0xFF5AB0FF)
    val accentBack = Color(0xFF1A3047)
    val onAccent = Color(0xFF06111D)
    val ok = Color(0xFF3FD49B)
    val warn = Color(0xFFF0B44C)
    val error = Color(0xFFF06A77)
    val switchOff = Color(0xFFDD4C4C)
    val switchBusy = Color(0xFF3B506B)
}

object T {
    val small = TextStyle(color = C.second, fontSize = 13.sp, lineHeight = 18.sp)
    val body = TextStyle(color = C.text, fontSize = 15.sp, lineHeight = 21.sp)
    val title = TextStyle(color = C.text, fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
    val screen = TextStyle(color = C.text, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium)
}

object D {
    val field = 8.dp
    val card = 12.dp
}
