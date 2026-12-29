package io.github.gaboter.simplezapret.core

import kotlinx.serialization.Serializable

/** Один способ обмануть DPI: набор параметров ByeDPI для одной группы. */
@Serializable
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
        // отобраны замерами на TLS 1.2 и 1.3 из списка приложения ByeByeDPI
        r("b-far", "Перестановка в имени и дальний разрез", "-d1+s -s50+s"),
        r("b-ds", "Перестановка и разрез в имени", "-d1 -s3+s"),
        r("b-ladder", "Лесенка перестановок и разрезов", "-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s"),
        r("b-long", "Длинная лесенка с подписью MD5", "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S"),
        r("b-tail", "Перестановка с фейком в конце", "-d1 -s4+sm -s8+sh -f-300 -d6+sh"),
        r("b-mix", "Перестановка, фейк и лишний байт", "-n www.google.com -Qr -d5+sm -f3+sm -o2 -t4"),
        r("b-dq", "Разрезы и лишний байт с перестановкой", "-d1 -s3+s -s5+s -q7"),
        r("b-seven", "Семь разрезов", "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s"),
        r("b-rec2", "Запись TLS и дальний разрез", "-r5+s -s25+s"),
        r("b-s35", "Два разреза в имени", "-s5+s -s35+s"),
        r("b-rec9", "Запись TLS и подпись MD5", "-s4+sn -r9+s -Qr -n www.google.com -S"),
        // найдены случайным перебором: без SACK сервер не выдаёт провайдеру, что часть запроса опоздала
        r("y-mid", "Перестановка посередине имени без SACK", "-d0+sm -Y"),
        r("y-far", "Дальние перестановки без SACK", "-d50+s -d100 -Y"),
        r("y-end", "Перестановка в конце имени без SACK", "-d1+se -d50 -Y"),
    )

    fun byId(id: String?): Recipe? = if (id == NONE.id) NONE else ALL.firstOrNull { it.id == id }
}
