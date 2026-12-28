package io.github.gaboter.simplezapret.data

import java.io.File
import java.io.IOException
import java.time.YearMonth
import java.util.Locale

/** Сколько данных прошло через обход за текущий месяц, в обе стороны. Первого числа счёт начинается заново. */
class Traffic(private val file: File, private val now: () -> YearMonth = YearMonth::now) {
    private var month = now()
    private var bytes = 0L
    private var saved = 0L

    init {
        try {
            val (m, b) = file.readText().trim().split(' ')
            month = YearMonth.parse(m)
            bytes = b.toLong()
            saved = bytes
        } catch (_: Exception) {
            // файла ещё нет или он испорчен: считаем с нуля
        }
    }

    @Synchronized
    fun month(): Long {
        val current = now()
        if (current != month) {
            month = current
            bytes = 0
            saved = -1
        }
        return bytes
    }

    @Synchronized
    fun add(count: Long) {
        month()
        bytes += count
    }

    @Synchronized
    fun save() {
        if (bytes == saved) return
        try {
            val fresh = File(file.path + ".new")
            fresh.writeText("$month $bytes")
            if (fresh.renameTo(file)) saved = bytes
        } catch (_: IOException) {
            // нет места: попробуем в следующий раз
        }
    }

    companion object {
        private const val WRAP = 1L shl 32
        private val MONTHS = listOf("январь", "февраль", "март", "апрель", "май", "июнь", "июль", "август", "сентябрь", "октябрь", "ноябрь", "декабрь")

        /** Прирост счётчика туннеля. В 32-битной сборке он после 4 ГБ начинается с нуля. */
        fun growth(last: Long, value: Long, wide: Boolean): Long = when {
            value >= last -> value - last
            wide -> value
            else -> value + WRAP - last
        }

        /** Как в настройках Android: гигабайт — это миллиард байт. */
        fun gigabytes(bytes: Long): String = String.format(Locale.forLanguageTag("ru"), "%.2f ГБ", bytes / 1e9)

        fun monthName(month: YearMonth = YearMonth.now()): String = MONTHS[month.monthValue - 1]
    }
}
