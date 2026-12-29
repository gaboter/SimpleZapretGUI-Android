package io.github.gaboter.simplezapret.engine

import io.github.gaboter.simplezapret.App
import io.github.gaboter.simplezapret.core.AutoTest
import io.github.gaboter.simplezapret.core.BuildItem
import io.github.gaboter.simplezapret.core.BuildProgress
import io.github.gaboter.simplezapret.core.BuildResult
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.Score
import io.github.gaboter.simplezapret.core.Services
import io.github.gaboter.simplezapret.core.Stage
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

sealed interface BuildRun {
    data object Idle : BuildRun
    data class Working(val progress: BuildProgress, val network: Network) : BuildRun
    /** Сеть пропала или сменилась: ждёт возвращения. */
    data class Paused(val stage: Stage, val network: Network) : BuildRun
    /** Android закрыл приложение посреди подбора. */
    data class Interrupted(val stage: Stage, val network: Network) : BuildRun
    data class Done(val result: BuildResult, val network: Network) : BuildRun
    data class Failed(val reason: String) : BuildRun
}

/** Начатый подбор на диске: замеры по этапам, а в конце итог, который ещё не включили. */
@Serializable
data class SavedBuild(
    val network: Network, val services: Set<String>, val time: Long, val stage: Stage = Stage.BLOCKED,
    val scores: Map<String, Map<String, Score>> = emptyMap(), val result: BuildResult? = null,
)

/** Автоподбор: переживает смену сети и закрытие приложения. */
class Builds(private val app: App) {
    private val file = File(app.filesDir, "build.json")
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var saved: SavedBuild? = load()
    private var job: Job? = null

    private val state = MutableStateFlow(saved.let { s ->
        when {
            s == null -> BuildRun.Idle
            s.result != null -> BuildRun.Done(s.result, s.network)
            else -> BuildRun.Interrupted(s.stage, s.network)
        }
    })
    val run: StateFlow<BuildRun> = state
    val busy: Boolean get() = job?.isActive == true

    fun start(services: Set<String>) {
        if (busy || app.checks.test.value.running || services.isEmpty()) return
        launch(SavedBuild(Bypass.network(app), services, System.currentTimeMillis()))
    }

    fun resume() { if (!busy) saved?.takeIf { it.result == null }?.let(::launch) }

    /** Заново в той сети, которая есть сейчас. */
    fun restart() {
        val services = saved?.services ?: return
        job?.cancel()
        launch(SavedBuild(Bypass.network(app), services, System.currentTimeMillis()))
    }

    private fun launch(from: SavedBuild) {
        store(from)
        state.value = BuildRun.Working(BuildProgress(from.stage), from.network)
        BuildService.start(app)
        val before = job
        job = app.scope.launch {
            before?.join()
            Journal.add("Автоподбор начат, ${from.network.title}")
            try {
                while (true) {
                    if (!here(from.network)) {
                        state.value = BuildRun.Paused(saved?.stage ?: Stage.BLOCKED, from.network)
                        Journal.add("Автоподбор на паузе: сеть сменилась")
                        while (!here(from.network)) delay(2000)
                        Journal.add("Автоподбор продолжен")
                    }
                    val result = attempt(from.network, from.services) ?: continue
                    store(saved!!.copy(result = result, scores = emptyMap()))
                    state.value = BuildRun.Done(result, from.network)
                    Journal.add("Автоподбор готов: " + result.items.joinToString { "${it.title} ${it.before.percent}% → ${it.after.percent}%, ${it.recipe?.args?.joinToString(" ") ?: "без замены"}" })
                    break
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store(null)
                state.value = BuildRun.Failed(e.message ?: "Автоподбор не удался")
                Journal.add("Автоподбор не удался: ${e.message}")
                if (e !is AutoTest.NoNetwork) app.reports.record("Автоподбор не удался", e)
            }
        }
    }

    private fun here(network: Network) = Bypass.online(app) && Bypass.network(app) == network

    /** null — сеть сменилась посреди работы. */
    private suspend fun attempt(network: Network, ids: Set<String>): BuildResult? = coroutineScope {
        val s = app.settings.value
        val services = Services.enabled(emptySet(), s.mySites).filter { it.id in ids }
        val known = s.reports[network]?.scores?.keys.orEmpty().mapNotNull { s.recipe(it)?.args }.toSet()
        val builder = app.checks.builder(services, Launcher.current(s, network), known, saved?.scores.orEmpty()) { stage, key, got ->
            // замеры без сети испортили бы продолжение
            if (here(network)) change { it.copy(stage = maxOf(it.stage, stage), scores = it.scores + (key to got)) }
        }
        val work = async { builder.run { if (busy) state.value = BuildRun.Working(it, network) } }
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
        }
    }

    /** Что уже можно сохранить, если остановиться сейчас. */
    fun found(): List<BuildItem> = (state.value as? BuildRun.Working)?.progress?.found.orEmpty().map { (id, f) ->
        BuildItem(id, id, after = f.score, recipe = f.recipe)
    }.filter { it.better && Recipes.byId(it.recipe!!.id) == null }

    fun stop(keep: Boolean) {
        val network = saved?.network
        val items = if (keep) found() else emptyList()
        job?.cancel()
        store(null)
        state.value = BuildRun.Idle
        if (network != null && items.isNotEmpty()) {
            app.settings.update { it.withBuilt(network, items, false, System.currentTimeMillis()) }
        }
        Journal.add("Автоподбор остановлен")
    }

    /** Итог принят: включить или только сохранить. */
    fun accept(enable: Boolean) {
        val done = state.value as? BuildRun.Done ?: return
        app.settings.update { it.withBuilt(done.network, done.result.items, enable, System.currentTimeMillis()) }
        if (enable) Bypass.reload(app)
        close()
    }

    fun close() {
        if (busy) return
        store(null)
        state.value = BuildRun.Idle
    }

    @Synchronized
    private fun change(edit: (SavedBuild) -> SavedBuild) { saved?.let { store(edit(it)) } }

    @Synchronized
    private fun store(s: SavedBuild?) {
        saved = s
        try {
            if (s == null) file.delete() else file.writeText(json.encodeToString(SavedBuild.serializer(), s))
        } catch (e: IOException) {
            Journal.add("Не удалось записать ход подбора: ${e.message}")
        }
    }

    private fun load(): SavedBuild? = try {
        // провайдер меняет настройки, вчерашние замеры уже ничего не значат
        json.decodeFromString(SavedBuild.serializer(), file.readText()).takeIf { System.currentTimeMillis() - it.time < 12 * 3600_000L }
    } catch (_: Exception) {
        null
    }
}
