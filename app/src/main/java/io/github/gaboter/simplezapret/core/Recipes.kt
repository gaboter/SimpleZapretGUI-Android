package io.github.gaboter.simplezapret.core

/** Один способ обмануть DPI: набор параметров ByeDPI для одной группы. */
data class Recipe(val id: String, val title: String, val args: List<String>)

object Recipes {
    val NONE = Recipe("none", "Без обхода", emptyList())
    const val CUSTOM_ID = "custom"

    private fun r(id: String, title: String, args: String) = Recipe(id, title, args.split(' '))

    /** Порядок важен: при равном результате выигрывает тот, что выше (проще и быстрее). */
    val ALL: List<Recipe> = listOf(
        r("d1", "Перестановка", "-d1"),
        r("d1-mid", "Перестановка и разрез имени", "-d1 -s0+sm"),
        r("dmid", "Перестановка посередине имени", "-d0+sm"),
        r("s1-d3", "Разрез и перестановка", "-s1 -d3+s"),
        r("d1-rec", "Перестановка и запись TLS", "-d1 -r1+s"),
        r("d-many", "Много перестановок", "-d1 -s2+s -d5+s -s9+s -d14+s -s22+s"),
        r("rec-mid", "Разрез записи TLS", "-r0+sm"),
        r("rec-split", "Запись TLS и разрез имени", "-r1+s -s0+sm"),
        r("rec-d", "Запись TLS и перестановка", "-r0+sm -d1"),
        r("s-many", "Много разрезов", "-s1:6:3+s"),
        r("o1", "Лишний байт", "-o1"),
        r("o-sni", "Лишний байт в имени", "-o2+s"),
        r("o1-d", "Лишний байт и перестановка", "-o1 -d2+s"),
        r("o1-rec", "Лишний байт и запись TLS", "-o1 -r1+s"),
        r("q1", "Лишний байт с перестановкой", "-q1"),
        r("q-sni", "Лишний байт с перестановкой в имени", "-q2+s"),
        r("q1-rec", "Перестановка с лишним байтом и запись TLS", "-q1 -r1+s"),
        r("f-t4", "Фейк с TTL 4", "-n www.google.com -Qr -f-1 -t4"),
        r("f-t6", "Фейк с TTL 6", "-n www.google.com -Qr -f-1 -t6"),
        r("f-t9", "Фейк с TTL 9", "-n www.google.com -Qr -f-1 -t9"),
        r("f-md5", "Фейк с подписью MD5", "-n www.google.com -Qr -f-1 -S"),
        r("d1-f5", "Перестановка и фейк с TTL 5", "-n www.google.com -Qr -d1 -f-1 -t5"),
        r("d1-f8", "Перестановка и фейк с TTL 8", "-n www.google.com -Qr -d1 -f-1 -t8"),
        r("f-mid", "Фейк до середины имени", "-n www.google.com -Qr -f0+sm -t6"),
        r("f-rec", "Фейк и запись TLS", "-n www.google.com -Qr -r1+s -f-1 -t7"),
    )

    fun byId(id: String?): Recipe? = if (id == NONE.id) NONE else ALL.firstOrNull { it.id == id }
}
