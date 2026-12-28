package io.github.gaboter.simplezapret.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Последние события. Живут в памяти: адреса посещённых сайтов сюда не попадают. */
object Journal {
    private val state = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = state

    fun add(text: String) {
        val time = SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(Date())
        state.update { (it + "$time  $text").takeLast(500) }
    }

    fun clear() { state.value = emptyList() }
}
