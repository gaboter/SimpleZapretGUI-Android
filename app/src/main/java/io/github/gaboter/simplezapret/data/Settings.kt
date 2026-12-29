package io.github.gaboter.simplezapret.data

import android.util.AtomicFile
import io.github.gaboter.simplezapret.core.Recipe
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.Score
import io.github.gaboter.simplezapret.core.SearchResult
import io.github.gaboter.simplezapret.core.TestReport
import io.github.gaboter.simplezapret.core.sum
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** У Wi-Fi и мобильного интернета разные провайдеры и разный DPI, поэтому подбор хранится отдельно. */
enum class Network(val title: String) { WIFI("Wi-Fi"), MOBILE("LTE") }

/** Стратегия, которую собрал подбор. */
@Serializable
data class Mine(
    val id: String, val title: String, val args: List<String>, val time: Long, val network: Network,
    val scores: Map<String, Score> = emptyMap(),
) {
    val recipe: Recipe get() = Recipe(id, title, args)
    val total: Score get() = scores.values.sum()
}

@Serializable
data class Settings(
    /** AUTO — лучшая для каждого сервиса, Recipes.CUSTOM_ID — своя строка, иначе id стратегии. */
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
    /** Сколько минут искать стратегии, 0 — пока не найдётся стратегия на 100%. */
    val searchMinutes: Int = 0,
) {
    fun recipe(id: String?): Recipe? = Recipes.byId(id) ?: mine.firstOrNull { it.id == id }?.recipe

    /** Итог подбора: оценки, новые стратегии и лучшая цепочка для каждого сервиса. */
    fun withResult(network: Network, r: SearchResult, now: Long): Settings {
        val good = r.items.filter { it.order.isNotEmpty() }
        val chosen = good.flatMap { it.order }
        val measured = r.measured.associateBy { it.recipe.args }
        // кроме выбранных оставляем несколько лучших на случай, если захочется сменить вручную
        val spare = r.measured.filter { it.rounds >= 3 }.sortedByDescending { it.byService.values.sum().sure }.map { it.recipe }
        val new = (chosen + spare).distinct().filter { x -> x.args.isNotEmpty() && recipe(x.id) == null }.take(FOUND)
        var list = mine.map { m -> measured[m.args]?.let { m.copy(scores = it.byService) } ?: m }
        for (x in new) list = list + Mine(x.id, freeTitle(list), x.args, now, network, measured[x.args]?.byService.orEmpty())
        val picks = reports[network]?.picks.orEmpty() + good.associate { it.service to TestReport.Pick(it.order.map { x -> x.id }) }
        val known = Recipes.ALL.map { it.id } + Recipes.NONE.id + list.map { it.id }
        val scores = r.measured.associate { it.recipe.id to it.byService }.filterKeys { it in known } +
            (AUTO to good.associate { it.service to it.after })
        val next = copy(strategy = if (good.isEmpty()) strategy else AUTO,
            reports = reports + (network to TestReport(now, reports[network]?.scores.orEmpty() + scores, picks)))
        // старые и невыбранные уходят, иначе список рос бы с каждым подбором
        val used = next.reports.values.flatMap { x -> x.picks.values.flatMap { it.order } }.toSet()
        val (keep, rest) = list.partition { it.id in used }
        return next.copy(mine = keep + rest.sortedByDescending { it.total.sure }.take(maxOf(0, MINE - keep.size)))
    }

    /** Оценки стратегии по сервисам. В другой сети они ничего не значат. */
    fun scores(network: Network, id: String): Map<String, Score> =
        reports[network]?.scores?.get(id) ?: mine.firstOrNull { it.id == id && it.network == network }?.scores.orEmpty()

    /** Свежая проверка одной стратегии заменяет старую оценку. */
    fun checked(network: Network, id: String, scores: Map<String, Score>): Settings {
        val r = reports[network] ?: TestReport(0, emptyMap(), emptyMap())
        return copy(mine = mine.map { if (it.id == id) it.copy(scores = it.scores + scores) else it },
            reports = reports + (network to r.copy(scores = r.scores + (id to r.scores[id].orEmpty() + scores))))
    }

    /** Общая оценка стратегии в этой сети. */
    fun total(network: Network, id: String): Score? =
        scores(network, id).values.sum().takeIf { it.total > 0 }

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

    private fun freeTitle(list: List<Mine>): String =
        generateSequence(1) { it + 1 }.map { "Подбор №$it" }.first { t -> list.none { it.title == t } }

    /** Подбор для этой сети, а если его нет — для другой: это лучше, чем ничего. */
    fun report(network: Network): TestReport? = reports[network]?.takeIf { it.picks.isNotEmpty() } ?: reports.values.firstOrNull { it.picks.isNotEmpty() }

    val strategyTitle: String
        get() = when (strategy) {
            AUTO -> "Лучшая для каждого сервиса"
            Recipes.CUSTOM_ID -> "Своя строка"
            else -> recipe(strategy)?.title ?: "Обычная"
        }

    companion object {
        const val AUTO = "auto"
        /** Сколько новых стратегий сохраняет один подбор и сколько их хранится всего. */
        private const val FOUND = 6
        private const val MINE = 15
    }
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
