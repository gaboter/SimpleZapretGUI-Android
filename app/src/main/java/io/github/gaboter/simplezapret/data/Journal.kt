package io.github.gaboter.simplezapret.data

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Последние события. Переживают перезапуск, чтобы было видно, что случилось перед сбоем. Адресов сайтов тут нет. */
object Journal {
    private const val MAX = 500
    private val state = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = state
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "journal").apply { isDaemon = true } }
    @Volatile private var file: File? = null

    fun open(file: File) {
        val old = try { file.readLines() } catch (_: IOException) { emptyList() }
        state.update { (old + it).takeLast(MAX) }
        this.file = file
    }

    fun add(text: String) {
        val time = SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT).format(Date())
        state.update { (it + "$time  ${text.replace('\n', ' ')}").takeLast(MAX) }
        val target = file ?: return
        writer.execute {
            try { target.writeText(state.value.joinToString("\n")) } catch (_: IOException) { /* нет места */ }
        }
    }
}
