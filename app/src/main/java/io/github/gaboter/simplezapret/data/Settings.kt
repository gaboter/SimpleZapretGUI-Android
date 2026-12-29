package io.github.gaboter.simplezapret.data

import android.util.AtomicFile
import io.github.gaboter.simplezapret.core.BuildItem
import io.github.gaboter.simplezapret.core.Recipe
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.Score
import io.github.gaboter.simplezapret.core.TestReport
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** У Wi-Fi и мобильного интернета разные провайдеры и разный DPI, поэтому подбор хранится отдельно. */
enum class Network(val title: String) { WIFI("Wi-Fi"), MOBILE("LTE") }

/** Стратегия, которую собрал автоподбор. */
@Serializable
data class Mine(
    val id: String, val title: String, val args: List<String>, val time: Long, val network: Network,
    val scores: Map<String, Score> = emptyMap(),
) {
    val recipe: Recipe get() = Recipe(id, title, args)
    val total: Score get() = scores.values.fold(Score()) { a, b -> a + b }
}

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
    val mine: List<Mine> = emptyList(),
) {
    fun recipe(id: String?): Recipe? = Recipes.byId(id) ?: mine.firstOrNull { it.id == id }?.recipe

    /** Автотест в этой сети уже был. Выбор без оценок остаётся от автоподбора с нуля. */
    fun tested(network: Network): Boolean = reports[network]?.scores?.isNotEmpty() == true

    /** Результат автоподбора: сохраняет новые стратегии и, если нужно, включает их для своих сервисов. */
    fun withBuilt(network: Network, items: List<BuildItem>, enable: Boolean, now: Long): Settings {
        val good = items.filter { it.better }.groupBy { it.recipe!! }
        val list = mine.toMutableList()
        for ((r, own) in good) {
            if (Recipes.byId(r.id) != null) continue
            val scores = own.associate { it.service to it.after }
            val i = list.indexOfFirst { it.id == r.id }
            if (i >= 0) list[i] = list[i].copy(time = now, network = network, scores = list[i].scores + scores)
            else list += Mine(r.id, freeTitle(list, network), r.args, now, network, scores)
        }
        val next = copy(mine = list)
        return if (!enable) next else good.entries.fold(next) { s, (r, own) -> own.fold(s) { a, b -> a.assign(network, b.service, r.id, true) } }
            .copy(strategy = AUTO)
    }

    /** Включает или убирает стратегию у одного сервиса. Прежние остаются запасными. */
    fun assign(network: Network, service: String, id: String, on: Boolean): Settings {
        val report = report(network) ?: TestReport(0, emptyMap(), emptyMap())
        val old = report.picks[service]?.order.orEmpty() - id
        val order = if (on) (listOf(id) + old).take(3) else old
        val picks = if (order.isEmpty()) report.picks - service else report.picks + (service to TestReport.Pick(order))
        // выбор для этой сети, оценки другой сети сюда не переносим
        val base = reports[network] ?: TestReport(0, emptyMap(), emptyMap())
        return copy(reports = reports + (network to base.copy(picks = picks)))
    }

    /** Стратегия и оценка, с которыми сервис работает сейчас. */
    fun score(network: Network, service: String, id: String): Score? =
        report(network)?.scores?.get(id)?.get(service) ?: mine.firstOrNull { it.id == id }?.scores?.get(service)

    /** Свежая проверка одной стратегии заменяет старую оценку. */
    fun checked(network: Network, id: String, scores: Map<String, Score>): Settings = copy(
        mine = mine.map { if (it.id == id) it.copy(scores = it.scores + scores) else it },
        reports = if (tested(network)) reports + (network to reports[network]!!.let { r ->
            r.copy(scores = r.scores + (id to r.scores[id].orEmpty() + scores))
        }) else reports,
    )

    fun rename(id: String, title: String) = copy(mine = mine.map { if (it.id == id) it.copy(title = title) else it })

    fun delete(id: String) = copy(
        mine = mine.filter { it.id != id },
        strategy = if (strategy == id) AUTO else strategy,
        reports = reports.mapValues { (_, r) ->
            r.copy(scores = r.scores - id, picks = r.picks.mapNotNull { (s, p) ->
                (p.order - id).takeIf { it.isNotEmpty() }?.let { s to TestReport.Pick(it) }
            }.toMap())
        }.filterValues { it.picks.isNotEmpty() || it.scores.isNotEmpty() },
    )

    private fun freeTitle(list: List<Mine>, n: Network): String {
        val name = if (n == Network.WIFI) "Моя для Wi-Fi" else "Моя для LTE"
        return generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { t -> list.none { it.title == t } }
    }

    /** Подбор для этой сети, а если его нет — для другой: это лучше, чем ничего. */
    fun report(network: Network): TestReport? = reports[network] ?: reports.values.firstOrNull()

    val strategyTitle: String
        get() = when (strategy) {
            AUTO -> when {
                reports.isEmpty() -> "Обычная, без автотеста"
                reports.values.any { r -> r.picks.values.any { p -> mine.any { it.id == p.main } } } -> "Подобрана автоподбором"
                else -> "Подобрана автотестом"
            }
            Recipes.CUSTOM_ID -> "Своя"
            else -> recipe(strategy)?.title ?: "Обычная"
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
