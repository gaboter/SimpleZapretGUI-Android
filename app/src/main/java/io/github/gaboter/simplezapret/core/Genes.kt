package io.github.gaboter.simplezapret.core

import kotlin.random.Random

/**
 * Стратегия по частям: разрезы и обманки по порядку, отдельно общие параметры. Из частей собираются новые
 * стратегии: скрещиванием удачных, правкой одной части или целиком наугад.
 */
data class Genes(val cuts: List<String>, val common: List<String>) {
    val args: List<String> get() = common.flatMap { it.split(' ') } + cuts

    /** Порядок общих параметров ничего не меняет. */
    val key: String get() = (common.sorted() + cuts).joinToString(" ")

    /** Параметры обманки без самой обманки не нужны. */
    private fun tidy() = Genes(cuts.distinct().take(MAX), if (cuts.any { it[1] == 'f' }) common else common.filter { it[1] !in FAKE })

    fun cross(o: Genes, r: Random): Genes {
        val body = cuts.take(r.nextInt(cuts.size + 1)) + o.cuts.drop(r.nextInt(o.cuts.size + 1))
        val kinds = (common + o.common).groupBy { it[1] }
        // общий параметр обоих родителей остаётся, параметр одного достаётся через раз
        val mix = kinds.values.filter { it.size > 1 || r.nextBoolean() }.map { it.random(r) }
        return Genes(body.ifEmpty { listOf(cut(r)) }, mix).tidy()
    }

    fun mutate(r: Random): Genes {
        val list = cuts.toMutableList()
        var rest = common
        when (r.nextInt(10)) {
            0, 1, 2 -> list.replace(r) { nudge(it, r) }
            3 -> list.replace(r) { "-" + LETTERS.random(r) + it.drop(2) }
            4 -> list.replace(r) { it.take(2) + place(r) }
            5, 6 -> list.add(r.nextInt(list.size + 1), cut(r))
            7 -> if (list.size > 1) list.removeAt(r.nextInt(list.size)) else list += cut(r)
            8 -> rest = if ("-Y" in rest) rest - "-Y" else rest + "-Y"
            else -> rest = rest.filter { it[1] !in FAKE } + fake(r)
        }
        if (list.any { it[1] == 'f' } && rest.none { it[1] in "tS" }) rest = rest.filter { it[1] !in FAKE } + fake(r)
        return Genes(list, rest).tidy()
    }

    companion object {
        private const val CUTS = "dsoqfr"
        private const val FAKE = "tSnQO"
        private const val LETTERS = "ddddsssooqqffrr"
        private const val MAX = 10
        private val NAMES = listOf("www.google.com", "ya.ru", "vk.com", "max.ru", "www.gosuslugi.ru")

        fun of(args: List<String>): Genes {
            val parts = mutableListOf<String>()
            // значение без дефиса относится к параметру перед ним
            for (a in args) if (a.startsWith("-") || parts.isEmpty()) parts += a else parts[parts.lastIndex] += " $a"
            val (cuts, common) = parts.partition { it.length > 2 && it[0] == '-' && it[1] in CUTS }
            return Genes(cuts, common)
        }

        fun random(r: Random): Genes {
            val cuts = List(listOf(1, 1, 2, 2, 2, 3, 3, 4, 5, 6).random(r)) { cut(r) }
            val common = (if (cuts.any { it[1] == 'f' }) fake(r) else emptyList()) + if (r.nextInt(4) == 0) listOf("-Y") else emptyList()
            return Genes(cuts, common).tidy()
        }

        private fun cut(r: Random) = "-" + LETTERS.random(r) + place(r)

        /** Место разреза: от начала запроса, от конца, от имени сайта, от его середины или конца, лесенкой. */
        private fun place(r: Random): String = when (r.nextInt(20)) {
            in 0..4 -> "" + listOf(1, 1, 2, 3, 4, 5, 7, 10, 20, 50, 100).random(r)
            in 5..6 -> "-" + listOf(1, 2, 5, 10, 50).random(r)
            in 7..14 -> "" + listOf(-5, -2, -1, 0, 1, 1, 2, 3, 4, 5, 6, 7, 9, 12, 15, 20, 30, 50).random(r) + "+s"
            in 15..17 -> "" + listOf(-2, -1, 0, 0, 1, 2, 4).random(r) + "+sm"
            18 -> "" + listOf(-2, -1, 0, 1).random(r) + "+se"
            else -> "" + (1..3).random(r) + ":" + listOf(2, 3, 4, 6).random(r) + ":" + listOf(1, 3, 5, 8).random(r)
        }

        private fun nudge(cut: String, r: Random): String {
            val m = Regex("^(-.)(-?\\d+)(.*)$").matchEntire(cut) ?: return cut
            val (head, n, tail) = m.destructured
            // у лесенки первое число ноль или меньше не имеет смысла
            val next = n.toInt() + listOf(-5, -3, -2, -1, 1, 2, 3, 5, 10).random(r)
            return head + (if (tail.startsWith(":") || tail.isEmpty() && next == 0) maxOf(1, next) else next) + tail
        }

        private fun fake(r: Random): List<String> = buildList {
            val far = "-t" + (1..14).random(r)
            when (r.nextInt(5)) { 0 -> add("-S"); 1 -> { add("-S"); add(far) }; else -> add(far) }
            if (r.nextInt(5) > 0) add("-n " + NAMES.random(r))
            if (r.nextInt(5) > 1) add("-Q" + listOf("r", "o", "r,o").random(r))
            if (r.nextInt(7) == 0) add("-O" + place(r))
        }

        private fun MutableList<String>.replace(r: Random, change: (String) -> String) {
            if (isEmpty()) add(cut(r)) else r.nextInt(size).let { this[it] = change(this[it]) }
        }
        private fun String.random(r: Random) = this[r.nextInt(length)]
    }
}
