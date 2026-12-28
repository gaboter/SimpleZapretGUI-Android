package io.github.gaboter.simplezapret.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.Build
import io.github.gaboter.simplezapret.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Сборщик ошибок. Всё лежит на телефоне и само никуда не уходит: отчёт отправляет человек.
 * Адреса сайтов в отчёт не попадают.
 */
class Reports(private val context: Context, private val settings: () -> Settings) {
    private val file = File(context.filesDir, "errors.txt")
    private val mark = File(context.filesDir, "crashed")
    private val mutable = MutableStateFlow(false)
    /** Приложение упало в прошлый раз, и об этом ещё не сказали. */
    val crashed: StateFlow<Boolean> = mutable

    fun install() {
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                record("Падение, поток ${thread.name}", e)
                mark.createNewFile()
            } catch (_: Throwable) {
                // писать уже некуда
            }
            system?.uncaughtException(thread, e)
        }
        systemCrashes()
        mutable.value = mark.exists()
    }

    fun record(title: String, e: Throwable) = write(title, e.stackTraceToString().take(6000))

    fun note(title: String, text: String) = write(title, text)

    @Synchronized
    private fun write(title: String, text: String) {
        val time = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.ROOT).format(Date())
        val old = if (file.exists()) file.readText() else ""
        file.writeText(("$time  $title\n${text.trim()}\n\n" + old).take(20_000))
    }

    /** Падения в C-коде и зависания обработчик выше не видит, о них рассказывает сам Android. */
    private fun systemCrashes() {
        if (Build.VERSION.SDK_INT < 30) return
        val seen = File(context.filesDir, "exits")
        val last = if (seen.exists()) seen.readText().toLongOrNull() ?: 0 else 0
        val exits = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 10).filter { it.timestamp > last }
        for (x in exits.sortedBy { it.timestamp }) {
            val kind = when (x.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "Падение в движке"
                ApplicationExitInfo.REASON_ANR -> "Зависание"
                else -> null
            } ?: continue
            write(kind, x.description.orEmpty())
            mark.createNewFile()
        }
        exits.maxOfOrNull { it.timestamp }?.let { seen.writeText("$it") }
    }

    fun seen() {
        mark.delete()
        mutable.value = false
    }

    private fun device() = "SimpleZapret ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, " +
        "${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.firstOrNull()}"

    private fun errors() = if (file.exists()) file.readText().trim() else ""

    fun text(): String {
        val s = settings()
        val picks = s.reports.entries.joinToString("\n") { (n, r) ->
            "${n.title}: " + r.picks.entries.joinToString("; ") { (id, p) -> "$id ${p.order.joinToString()}" }
        }
        return listOf(
            device(),
            "Стратегия: ${s.strategy}. Только список: ${yes(s.onlyListed)}, защищённый DNS: ${yes(s.secureDns)}, " +
                "без QUIC: ${yes(s.blockQuic)}, автозапуск: ${yes(s.autostart)}, своих сайтов: ${s.mySites.size}, " +
                "приложений мимо обхода: ${s.excludedApps.size}",
            "Автотест\n" + picks.ifEmpty { "ещё не запускали" },
            "Ошибки\n" + errors().ifEmpty { "нет" },
            "Журнал\n" + Journal.lines.value.takeLast(100).joinToString("\n").ifEmpty { "пусто" },
        ).joinToString("\n\n")
    }

    /** Страница нового обращения на GitHub. Полный отчёт в ссылку не влезает, он уходит в буфер обмена. */
    fun issue(): Uri = Uri.parse("${Updates.REPO}/issues/new").buildUpon()
        .appendQueryParameter("title", "Ошибка в SimpleZapret ${BuildConfig.VERSION_NAME}")
        .appendQueryParameter("body", "Что произошло:\n\n\n${device()}\n\nПолный отчёт уже скопирован, вставьте его сюда:\n\n```\n\n```\n")
        .build()

    private fun yes(b: Boolean) = if (b) "да" else "нет"
}
