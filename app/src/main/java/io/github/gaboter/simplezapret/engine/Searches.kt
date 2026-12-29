package io.github.gaboter.simplezapret.engine

import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.data.Network
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

sealed interface SearchRun {
    data object Idle : SearchRun
    data class Working(val progress: SearchProgress, val network: Network) : SearchRun
    /** Сеть пропала или сменилась: ждёт возвращения. */
    data class Paused(val network: Network) : SearchRun
    /** Android закрыл приложение посреди подбора. */
    data class Interrupted(val network: Network) : SearchRun
    /** Лучшее уже включено. */
    data class Done(val result: SearchResult) : SearchRun
    data class Failed(val reason: String) : SearchRun
}

/** Начатый подбор на диске: всё, что уже измерено. */
@Serializable
data class SavedSearch(val network: Network, val time: Long, val minutes: Int, val tried: List<Tried> = emptyList(), val spent: Long = 0)

/** Подбор стратегии: переживает смену сети и закрытие приложения. */
class Searches(private val app: App) {
    private val file = File(app.filesDir, "search.json")
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var saved: SavedSearch? = load()
    @Volatile private var search: Search? = null
    private var job: Job? = null

    private val state = MutableStateFlow(saved?.let { SearchRun.Interrupted(it.network) } ?: SearchRun.Idle)
    val run: StateFlow<SearchRun> = state
    val busy: Boolean get() = job?.isActive == true

    fun start() { if (!busy) launch(SavedSearch(Bypass.network(app), System.currentTimeMillis(), app.settings.value.searchMinutes)) }

    fun resume() { if (!busy) saved?.let(::launch) }

    private fun launch(from: SavedSearch) {
        store(from)
        state.value = SearchRun.Working(SearchProgress(), from.network)
        SearchService.start(app)
        job = app.scope.launch {
            Journal.add("Подбор начат, ${from.network.title}")
            try {
                while (true) {
                    if (!here(from.network)) {
                        state.value = SearchRun.Paused(from.network)
                        Journal.add("Подбор на паузе: сеть сменилась")
                        while (!here(from.network)) delay(2000)
                        Journal.add("Подбор продолжен")
                    }
                    val result = attempt(from.network, from.minutes) ?: continue
                    app.settings.update { it.withResult(from.network, result, System.currentTimeMillis()) }
                    store(null)
                    state.value = SearchRun.Done(result)
                    Journal.add("Подбор готов, проверено ${result.tried}: " + result.items.joinToString {
                        "${it.title} ${if (it.better) it.change else "прежняя"}, " + it.order.joinToString(" | ") { r -> r.args.joinToString(" ").ifEmpty { "без обхода" } }
                    })
                    Bypass.reload(app)
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store(null)
                state.value = SearchRun.Failed(e.message ?: "Подбор не удался")
                Journal.add("Подбор не удался: ${e.message}")
                if (e !is NoNetwork) app.reports.record("Подбор не удался", e)
            }
        }
    }

    private fun here(network: Network) = Bypass.online(app) && Bypass.network(app) == network

    /** null — сеть сменилась посреди работы. */
    private suspend fun attempt(network: Network, minutes: Int): SearchResult? = coroutineScope {
        val s = app.settings.value
        val ready = s.mine.map { it.recipe } + Recipes.ALL
        // своя строка в отчёте должна остаться сама собой, даже если строку потом поменяют
        val previous = Launcher.current(s, network).mapValues { (_, l) -> l.map { r -> if (r.id == Recipes.CUSTOM_ID) Search.recipe(r.args) else r } }
        val next = app.checks.search(Services.enabled(s.disabledServices, s.mySites), ready, previous, minutes,
            saved?.tried.orEmpty(), saved?.spent ?: 0) { tried, spent ->
            // замеры без сети испортили бы продолжение
            if (here(network)) saved?.let { store(it.copy(time = System.currentTimeMillis(), tried = tried, spent = spent)) }
        }
        search = next
        val work = async { next.run { p -> if (busy) state.value = SearchRun.Working(p, network) } }
        var moved = false
        val watch = launch {
            while (here(network)) delay(1500)
            moved = true
            work.cancel()
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            if (moved) null else throw e
        } finally {
            watch.cancel()
            search = null
        }
    }

    /** Хватит искать: сравнить найденное с прежним и включить лучшее. */
    fun finish() {
        if (state.value is SearchRun.Paused) cancel() else search?.finish()
    }

    /** Бросить совсем: всё остаётся как было. */
    fun cancel() {
        job?.cancel()
        store(null)
        state.value = SearchRun.Idle
        Journal.add("Подбор остановлен")
    }

    /** Итог прочитан. */
    fun close() { if (!busy) { store(null); state.value = SearchRun.Idle } }

    @Synchronized
    private fun store(s: SavedSearch?) {
        saved = s
        try {
            if (s == null) file.delete() else file.writeText(json.encodeToString(SavedSearch.serializer(), s))
        } catch (e: IOException) {
            Journal.add("Не удалось записать ход подбора: ${e.message}")
        }
    }

    private fun load(): SavedSearch? = try {
        // провайдер меняет настройки, вчерашние замеры уже ничего не значат
        json.decodeFromString(SavedSearch.serializer(), file.readText()).takeIf { System.currentTimeMillis() - it.time < 12 * 3600_000L }
    } catch (_: Exception) {
        null
    }
}
