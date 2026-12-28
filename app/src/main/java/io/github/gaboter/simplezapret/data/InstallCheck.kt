package io.github.gaboter.simplezapret.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings.Global
import java.io.File
import java.security.MessageDigest

/** Чем закончилась установка. Блокировку Play Защиты Android передаёт тем же кодом, что и отмену человеком. */
enum class Refusal(val text: String) {
    PROTECT("Play Защита заблокировала установку"),
    CANCELLED("Установка отменена"),
    MISMATCH("Android не принял обновление: другая подпись или версия"),
    STORAGE("Не хватает места для установки"),
    OTHER("Android не установил обновление");

    companion object {
        fun of(status: Int, message: String?): Refusal = when {
            message.orEmpty().contains("VERIFICATION") -> PROTECT
            status == PackageInstaller.STATUS_FAILURE_ABORTED -> CANCELLED
            status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> MISMATCH
            status == PackageInstaller.STATUS_FAILURE_STORAGE -> STORAGE
            else -> OTHER
        }
    }
}

/**
 * Разбор отказа для отчёта. Причину Play Защита приложениям не сообщает,
 * поэтому здесь точный ответ Android, проверка файла и признаки, которые могли её насторожить.
 */
class InstallCheck(private val context: Context) {
    private val pm = context.packageManager

    fun report(refusal: Refusal, status: Int, legacy: Int, message: String?, apk: File): String = buildString {
        appendLine("Ответ Android: $status / $legacy, ${message ?: "без пояснения"}")
        appendLine("Установка из приложения разрешена: ${yes(pm.canRequestPackageInstalls())}")
        appendLine("Проверка приложений: ${global("package_verifier_enable")}, согласие: ${global("package_verifier_user_consent")}")
        appendLine("Google Play: ${version("com.android.vending")}, сервисы Google: ${version("com.google.android.gms")}")
        val old = info { pm.getPackageInfo(context.packageName, FLAGS) }
        val new = if (apk.exists()) info { pm.getPackageArchiveInfo(apk.path, FLAGS) } else null
        if (new == null) {
            append("Скачанный файл прочитать не удалось")
            return@buildString
        }
        appendLine("Файл: ${apk.length()} байт, SHA-256 ${sha256(apk.readBytes())}")
        appendLine("Версия: ${old?.versionName} → ${new.versionName}")
        appendLine("Подпись совпадает с установленной: ${old?.let { yes(certs(it) == certs(new) && certs(new).isNotEmpty()) } ?: "неизвестно"}")
        val was = old?.requestedPermissions.orEmpty().toSet()
        val now = new.requestedPermissions.orEmpty().toSet()
        appendLine("Новые разрешения: ${names(now - was)}")
        appendLine("Убранные разрешения: ${names(was - now)}")
        if (refusal == Refusal.PROTECT) {
            append("Причину Play Защита не называет. Могло насторожить (предположение):")
            for (s in suspects(now)) append("\n- $s")
        }
    }.trim()

    private fun info(get: () -> PackageInfo?) = try { get() } catch (_: PackageManager.NameNotFoundException) { null }

    private fun version(id: String) = info { pm.getPackageInfo(id, 0) }?.versionName ?: "нет"

    private fun global(name: String) = try {
        Global.getString(context.contentResolver, name) ?: "не задано"
    } catch (_: SecurityException) {
        "Android не показывает"
    }

    private fun certs(p: PackageInfo): Set<String> {
        @Suppress("DEPRECATION")
        val list = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures
        return list.orEmpty().filterNotNull().map { sha256(it.toByteArray()) }.toSet()
    }

    private fun names(set: Set<String>) = set.joinToString { it.substringAfterLast('.') }.ifEmpty { "нет" }

    private fun yes(b: Boolean) = if (b) "да" else "нет"

    companion object {
        @Suppress("DEPRECATION")
        private val FLAGS = PackageManager.GET_PERMISSIONS or
            if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

        fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun suspects(permissions: Set<String>): List<String> {
            val short = permissions.map { it.substringAfterLast('.') }
            return listOfNotNull(
                "приложение само ставит APK".takeIf { "REQUEST_INSTALL_PACKAGES" in short },
                "видит все установленные программы".takeIf { "QUERY_ALL_PACKAGES" in short },
                "запускается вместе с устройством".takeIf { "RECEIVE_BOOT_COMPLETED" in short },
                "пропускает трафик через себя, как VPN",
                "запускает отдельную программу (движок ByeDPI)",
                "не из Google Play, подпись мало кому известна",
            )
        }
    }
}
