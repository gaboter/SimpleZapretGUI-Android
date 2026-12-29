package io.github.gaboter.simplezapret.core

import java.net.InetAddress
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Один замер: запускает ByeDPI со стратегией и открывает через него адреса сервисов. */
class Meter(
    /** Запускает ByeDPI со стратегией, отдаёт порт и останавливает после блока. */
    private val withProxy: suspend (Recipe, suspend (Int) -> Unit) -> Unit,
    /** Одна проверка сайта через порт. */
    private val check: suspend (Target, InetAddress, Int, String?) -> Code,
    /** Версии TLS для двух проверок каждого сайта. */
    private val versions: List<String>,
) {
    /** Сервис → адрес → сколько проверок прошло. */
    suspend fun hosts(r: Recipe, list: List<Service>, ips: Map<String, List<InetAddress>>, turn: Int): Map<String, Map<String, Score>> {
        val result = HashMap<String, MutableMap<String, Score>>()
        withProxy(r) { port ->
            coroutineScope {
                val jobs = list.flatMap { s ->
                    s.targets.flatMap { t ->
                        val addresses = ips[t.host].orEmpty()
                        if (addresses.isEmpty()) emptyList()
                        // каждый круг берёт следующий адрес сайта: провайдер режет их по-разному
                        else versions.mapIndexed { i, tls ->
                            async { Triple(s.id, t.host, check(t, addresses[(turn * versions.size + i) % addresses.size], port, tls)) }
                        }
                    }
                }
                for ((id, host, code) in jobs.awaitAll()) if (!code.neutral) {
                    val m = result.getOrPut(id) { mutableMapOf() }
                    m[host] = (m[host] ?: Score()) + Score(if (code == Code.OK) 1 else 0, 1)
                }
            }
        }
        return result
    }

    suspend fun services(r: Recipe, list: List<Service>, ips: Map<String, List<InetAddress>>, turn: Int): Map<String, Score> =
        hosts(r, list, ips, turn).mapValues { (_, m) -> m.values.fold(Score()) { a, b -> a + b } }
}

/** Адреса всех сайтов сразу. Если не нашёлся ни один, значит, нет интернета. */
suspend fun addresses(services: List<Service>, resolve: suspend (String) -> List<InetAddress>): Map<String, List<InetAddress>> = coroutineScope {
    val ips = services.flatMap { it.targets }.map { it.host }.distinct().map { h -> async { h to resolve(h) } }.awaitAll().toMap()
    if (ips.values.all { it.isEmpty() }) throw AutoTest.NoNetwork()
    ips
}
