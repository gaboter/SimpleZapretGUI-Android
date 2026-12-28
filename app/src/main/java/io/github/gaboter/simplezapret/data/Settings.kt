package io.github.gaboter.simplezapret.data

import android.util.AtomicFile
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.TestReport
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** У Wi-Fi и мобильного интернета разные провайдеры и разный DPI, поэтому подбор хранится отдельно. */
enum class Network(val title: String) { WIFI("Wi-Fi"), MOBILE("мобильная сеть") }

@Serializable
data class Settings(
    /** AUTO — по автотесту, Recipes.CUSTOM_ID — своя строка, иначе id стратегии. */
    val strategy: String = AUTO,
    val customArgs: String = "",
    val disabledServices: Set<String> = emptySet(),
    val mySites: List<String> = emptyList(),
    val onlyListed: Boolean = true,
    val secureDns: Boolean = true,
    val blockQuic: Boolean = true,
    val autostart: Boolean = false,
    val excludedApps: Set<String> = emptySet(),
    /** Обход работал перед обновлением, после установки его надо вернуть. */
    val resume: Boolean = false,
    val reports: Map<Network, TestReport> = emptyMap(),
) {
    /** Подбор для этой сети, а если его нет — для другой: это лучше, чем ничего. */
    fun report(network: Network): TestReport? = reports[network] ?: reports.values.firstOrNull()

    val strategyTitle: String
        get() = when (strategy) {
            AUTO -> if (reports.isEmpty()) "Обычная, автотеста ещё не было" else "Подобрана автотестом"
            Recipes.CUSTOM_ID -> "Своя"
            else -> Recipes.byId(strategy)?.title ?: "Обычная"
        }

    companion object { const val AUTO = "auto" }
}

class SettingsStore(file: File) {
    private val atomic = AtomicFile(file)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val state = MutableStateFlow(load())
    val flow: StateFlow<Settings> = state
    val value: Settings get() = state.value

    fun update(change: (Settings) -> Settings) {
        state.update(change)
        save(state.value)
    }

    private fun load(): Settings = try {
        json.decodeFromString(atomic.readFully().decodeToString())
    } catch (_: Exception) {
        Settings()
    }

    @Synchronized
    private fun save(s: Settings) {
        val out = atomic.startWrite()
        try {
            out.write(json.encodeToString(Settings.serializer(), s).encodeToByteArray())
            atomic.finishWrite(out)
        } catch (e: java.io.IOException) {
            atomic.failWrite(out)
            Journal.add("Не удалось сохранить настройки: ${e.message}")
        }
    }
}
