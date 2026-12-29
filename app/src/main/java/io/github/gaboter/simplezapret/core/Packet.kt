package io.github.gaboter.simplezapret.core

/**
 * Как стратегия разрежет начало соединения — для рисунка и объяснения словами.
 * Настоящий размер частей не важен, важно, где проходит разрез и что уходит с опозданием.
 */
object Packet {
    enum class Kind { DATA, NAME, FAKE, EXTRA, RECORD }
    data class Piece(val kind: Kind, val text: String)
    data class Part(val pieces: List<Piece>, val late: Boolean = false)

    private data class Cut(val letter: Char, val num: Int, val flags: String, val repeat: Int, val step: Int)

    private const val HEAD = 40
    private const val TAIL = 80
    private val spec = Regex("""-([sdoqfr])(-?\d+)(?::(\d+))?(?::(\d+))?(?:\+([a-z]+))?""")

    private fun cuts(args: List<String>) = args.mapNotNull { a ->
        spec.matchEntire(a)?.destructured?.let { (l, n, r, st, f) ->
            Cut(l[0], n.toInt(), f, r.toIntOrNull() ?: 1, st.toIntOrNull() ?: 1)
        }
    }

    fun of(args: List<String>, host: String = "discord.com"): List<Part> {
        val end = HEAD + host.length
        val total = end + TAIL
        fun place(c: Cut, i: Int): Int = i * c.step + c.num + when {
            c.flags.isEmpty() -> if (c.num < 0) total else 0
            'm' in c.flags -> HEAD + host.length / 2
            'e' in c.flags -> end
            else -> HEAD
        }
        val all = cuts(args)
        val records = all.filter { it.letter == 'r' }.flatMap { c -> List(c.repeat) { place(c, it) } }.filter { it in 1 until total }.toSet()
        val parts = mutableListOf<Part>()

        fun pieces(from: Int, to: Int) = buildList {
            var a = from
            while (a < to) {
                val b = listOf(HEAD, end, total, to).plus(records).filter { it > a }.min()
                add(when {
                    a < HEAD -> Piece(Kind.DATA, if (a == 0) "начало" else "")
                    a < end -> Piece(Kind.NAME, host.substring(a - HEAD, b - HEAD))
                    else -> Piece(Kind.DATA, if (a == end) "дальше" else "")
                })
                if (b in records && b < to) add(Piece(Kind.RECORD, ""))
                a = b
            }
            // мелкая нарезка до и после имени ничего не объясняет
            removeAll { it.kind == Kind.DATA && it.text.isEmpty() }
        }

        var last = 0
        for (c in all.filter { it.letter != 'r' }) for (i in 0 until c.repeat) {
            val pos = place(c, i)
            if (pos <= last || pos >= total) continue
            if (c.letter == 'f') parts += Part(listOf(Piece(Kind.FAKE, "фейк")))
            pieces(last, pos).takeIf { it.isNotEmpty() }?.let { parts += Part(it, c.letter in "dq") }
            if (c.letter in "oq") parts += Part(listOf(Piece(Kind.EXTRA, "")))
            last = pos
        }
        pieces(last, total).takeIf { it.isNotEmpty() }?.let { parts += Part(it) }
        val tail = parts.indexOfFirst { p -> p.pieces.any { it.text == "дальше" } }
        return if (tail < 0) parts else parts.take(tail + 1)
    }

    /** Короткое название приёма, собранного автоподбором. */
    fun title(args: List<String>): String {
        val list = cuts(args)
        val named = list.map { c ->
            val what = when (c.letter) {
                'd' -> "перестановка"; 's' -> "разрез"; 'o' -> "лишний байт"; 'q' -> "лишний байт с перестановкой"
                'f' -> "фейк"; else -> "разрез записи TLS"
            }
            val where = when {
                c.letter == 'f' && c.flags.isEmpty() -> ttl(args)?.let { " с TTL $it" } ?: if ("-S" in args) " с подписью MD5" else ""
                c.flags.isEmpty() -> ""
                'm' in c.flags -> " посередине имени"
                'e' in c.flags || c.num > 11 -> " после имени"
                c.num <= 0 -> " перед именем"
                else -> " после ${c.num}-й буквы"
            }
            what to where
        }.distinct()
        // один приём в нескольких местах называем один раз
        return named.groupBy({ it.first }, { it.second }).map { (what, places) ->
            if (places.size == 1) what + places[0]
            else what + places.map { it.ifEmpty { " в начале" } }.let { it.dropLast(1).joinToString(",") + " и" + it.last() }
        }.joinToString(", ").replaceFirstChar(Char::uppercase).ifEmpty { "Без обхода" }
    }

    /** Что происходит, обычными словами. */
    fun explain(args: List<String>): String {
        val parts = of(args)
        val names = parts.count { p -> p.pieces.any { it.kind == Kind.NAME } }
        return buildList {
            if (parts.any { p -> p.pieces.any { it.kind == Kind.FAKE } }) add("Сначала уходит обманка, которую сайт не примет.")
            if (names > 1) add("Имя сайта разрезано на части: $names.")
            if (parts.any { it.late }) add("Часть соединения уходит с опозданием.")
            if (parts.any { p -> p.pieces.any { it.kind == Kind.EXTRA } }) add("Между частями вставлен лишний байт, сайт его отбросит.")
            if (parts.any { p -> p.pieces.any { it.kind == Kind.RECORD } }) add("Начало разбито на две записи TLS.")
            add(if (size == 0) "Соединение уходит целиком, имя сайта на виду." else "Провайдер не видит имя целиком, а сайт собирает всё обратно.")
        }.joinToString(" ")
    }

    private fun ttl(args: List<String>) = args.firstOrNull { it.matches(Regex("-t\\d+")) }?.drop(2)
}
