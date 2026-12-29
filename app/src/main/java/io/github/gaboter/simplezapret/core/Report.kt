package io.github.gaboter.simplezapret.core

import kotlin.math.sqrt
import kotlinx.serialization.Serializable

@Serializable
data class Score(val ok: Int = 0, val total: Int = 0) {
    val percent: Int get() = (rate * 100).toInt()
    val rate: Double get() = if (total == 0) 0.0 else ok.toDouble() / total
    operator fun plus(o: Score) = Score(ok + o.ok, total + o.total)

    /** Нижняя граница доли удач: 60 из 60 надёжнее, чем 4 из 4. */
    val sure: Double get() {
        if (total == 0) return 0.0
        val z = 1.64
        val n = total.toDouble()
        return (rate + z * z / (2 * n) - z * sqrt(rate * (1 - rate) / n + z * z / (4 * n * n))) / (1 + z * z / n)
    }
}

fun Iterable<Score>.sum(): Score = fold(Score()) { a, b -> a + b }

/** Итог подбора: оценка каждой стратегии по каждому сервису и выбранные цепочки. */
@Serializable
data class TestReport(
    val time: Long,
    val scores: Map<String, Map<String, Score>>,
    val picks: Map<String, Pick>,
) {
    @Serializable
    /** Стратегии сервиса: основная, потом запасные. */
    data class Pick(val order: List<String>) {
        constructor(vararg ids: String) : this(ids.toList())
        val main: String get() = order.first()
    }

    fun total(recipe: String): Score = scores[recipe].orEmpty().values.sum()
}

class NoNetwork : Exception("Нет интернета или не отвечает DNS")
