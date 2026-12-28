package io.github.gaboter.simplezapret.engine

import io.github.gaboter.simplezapret.core.Choice
import io.github.gaboter.simplezapret.core.CommandLine
import io.github.gaboter.simplezapret.core.Recipe
import io.github.gaboter.simplezapret.core.Recipes
import io.github.gaboter.simplezapret.core.Service
import io.github.gaboter.simplezapret.core.Services
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Settings
import java.io.File

/** Превращает настройки в параметры ByeDPI. */
object Launcher {
    fun choices(s: Settings, network: Network): List<Choice> {
        val report = s.report(network)
        return Services.enabled(s.disabledServices, s.mySites).map { service ->
            val fixed = if (s.strategy == Settings.AUTO) null else Recipes.byId(s.strategy)
            val pick = report?.picks?.get(service.id)
            when {
                fixed != null -> Choice(service, fixed)
                pick != null -> Choice(service, pick.order.mapNotNull(Recipes::byId).ifEmpty { DEFAULT })
                else -> Choice(service, DEFAULT)
            }
        }
    }

    fun command(s: Settings, network: Network, port: Int, dir: File): List<String> {
        if (s.strategy == Recipes.CUSTOM_ID && s.customArgs.isNotBlank()) return CommandLine.custom(port, s.customArgs)
        val choices = choices(s, network)
        val others = if (s.onlyListed) null else choices.flatMap { it.order }.firstOrNull { it != Recipes.NONE } ?: DEFAULT.first()
        return CommandLine.combined(port, choices, others) { hostsFile(dir, it).path }
    }

    private fun hostsFile(dir: File, s: Service) = File(dir, "hosts-${s.id}.txt").apply {
        writeText(s.hosts.joinToString("\n"))
    }

    /** Пока автотеста не было. Эти открывали YouTube и не ломали Discord. */
    val DEFAULT: List<Recipe> = listOf("o1-d", "dmid", "f-mid").map { Recipes.byId(it)!! }
}
