package io.github.gaboter.simplezapret.core

import java.net.InetAddress
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Один проверяемый случай. Провайдер режет один и тот же сайт по-разному на разных версиях TLS. */
data class Case(val service: String, val target: Target, val tls: String) {
    val key = "$service|${target.host}|$tls"
}

/** Сколько проверок прошло и сколько миллисекунд заняли удачные. */
data class Got(val scores: Map<String, Score>, val ms: Long)

/** Один замер: запускает ByeDPI со стратегией и открывает через него сайты. */
class Meter(
    /** Запускает ByeDPI со стратегией, отдаёт порт и останавливает после блока. */
    private val withProxy: suspend (Recipe, suspend (Int) -> Unit) -> Unit,
    /** Одна проверка сайта через порт. */
    private val check: suspend (Target, InetAddress, Int, String?) -> Code,
    private val ips: Map<String, List<InetAddress>>,
) {
    /** Сотня соединений разом забивает канал, и хорошие стратегии начинают выглядеть плохими. */
    private val gate = Semaphore(24)

    suspend fun run(r: Recipe, cases: List<Case>, turn: Int): Got {
        val result = HashMap<String, Score>()
        var ms = 0L
        withProxy(r) { port ->
            coroutineScope {
                cases.mapIndexed { i, c ->
                    async {
                        val list = ips[c.target.host].orEmpty()
                        if (list.isEmpty()) return@async null
                        gate.withPermit {
                            val start = System.nanoTime()
                            // каждый круг берёт следующий адрес сайта: провайдер режет их по-разному
                            val code = check(c.target, list[(turn + i) % list.size], port, c.tls)
                            Triple(c.key, code, (System.nanoTime() - start) / 1_000_000)
                        }
                    }
                }.awaitAll().filterNotNull().forEach { (key, code, spent) ->
                    if (code.neutral) return@forEach
                    result[key] = (result[key] ?: Score()) + Score(if (code == Code.OK) 1 else 0, 1)
                    if (code == Code.OK) ms += spent
                }
            }
        }
        return Got(result, ms)
    }
}

/** Адреса всех сайтов сразу. Если не нашёлся ни один, значит, нет интернета. */
suspend fun addresses(services: List<Service>, resolve: suspend (String) -> List<InetAddress>): Map<String, List<InetAddress>> = coroutineScope {
    val ips = services.flatMap { it.targets }.map { it.host }.distinct().map { h -> async { h to resolve(h) } }.awaitAll().toMap()
    if (ips.values.all { it.isEmpty() }) throw NoNetwork()
    ips
}

fun cases(services: List<Service>, versions: List<String>): List<Case> =
    services.flatMap { s -> s.targets.flatMap { t -> versions.distinct().map { Case(s.id, t, it) } } }
