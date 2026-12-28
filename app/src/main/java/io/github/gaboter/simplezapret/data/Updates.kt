package io.github.gaboter.simplezapret.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object Updates {
    /** page — страница релиза, если есть новая версия. */
    data class Result(val text: String, val page: String? = null)

    private const val LATEST = "https://api.github.com/repos/gaboter/SimpleZapretGUI-Android/releases/latest"

    fun check(current: String): Result = try {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        if (c.responseCode == 404) Result("Версия $current, новых пока нет")
        else {
            val release = Json.parseToJsonElement(c.inputStream.use { it.readBytes().decodeToString() }).jsonObject
            val version = release.getValue("tag_name").jsonPrimitive.content.removePrefix("v")
            val page = release.getValue("html_url").jsonPrimitive.content
            if (newer(version, current) && page.startsWith("https://github.com/gaboter/")) Result("Есть версия $version. Нажмите, чтобы скачать", page)
            else Result("Версия $current, это последняя")
        }
    } catch (_: Exception) {
        Result("Не удалось проверить. Нажмите, чтобы повторить")
    }

    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
            if (d != 0) return d > 0
        }
        return false
    }
}
