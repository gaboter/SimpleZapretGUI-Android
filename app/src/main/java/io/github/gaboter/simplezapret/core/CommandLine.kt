package io.github.gaboter.simplezapret.core

/** Стратегии сервиса: первая основная, остальные на случай, если она не сработала. */
data class Choice(val service: Service, val order: List<Recipe>) {
    constructor(service: Service, vararg recipes: Recipe) : this(service, recipes.toList())
}

/**
 * Параметры запуска ByeDPI.
 *
 * Каждая попытка — отдельная группа, ByeDPI после сбоя ищет следующую подходящую вниз по списку. Стратегии
 * сервиса чередуются и повторяются: DPI пропускает соединения через раз, одна и та же стратегия на одном адресе
 * то проходит, то нет. При удаче в половине случаев восемь попыток дают 99,6%. Последняя группа без ограничений: без неё ByeDPI разрывал бы соединения
 * с остальными сайтами.
 */
object CommandLine {
    private const val ON_FAIL = "-At,r,s"
    private const val OTHERWISE = "-An"
    private const val ATTEMPTS = 8

    fun base(port: Int) = listOf(
        "-i", "127.0.0.1", "-p", "$port", "-I", "0.0.0.0",
        "-c", "4096",      // телефон держит сотни соединений, стандартных 512 не хватает
        "-T", "5",         // если пропадают и подтверждения; молчание сайта ловит SZG_RESPONSE_MS
    )

    /** Одна стратегия на всё — для подбора. */
    fun single(port: Int, recipe: Recipe) = base(port) + recipe.args

    /** Все попытки одного сервиса подряд. */
    fun chain(order: List<Recipe>) = (0 until ATTEMPTS).flatMap { i -> (if (i == 0) emptyList() else listOf(ON_FAIL)) + order[i % order.size].args }

    /** Своя строка параметров: порт и адрес задаёт приложение. */
    fun custom(port: Int, args: String) = base(port) + split(args)

    /**
     * @param hostsFile путь к файлу со списком адресов сервиса
     * @param others стратегия для остальных сайтов, если они не открылись; null — не трогать их
     */
    fun combined(port: Int, choices: List<Choice>, others: Recipe?, hostsFile: (Service) -> String): List<String> {
        val cmd = base(port).toMutableList()
        // голос в Discord: перед первым UDP-пакетом уходят пустышки, которые не доходят до сервера
        cmd += listOf("-Ku", "-a2", "-t5")
        for (c in choices) {
            val file = hostsFile(c.service)
            val order = c.order.distinct()
            for (i in 0 until ATTEMPTS) {
                cmd += listOf(if (i == 0) OTHERWISE else ON_FAIL, "-H", file) + order[i % order.size].args
            }
        }
        cmd += OTHERWISE
        if (others != null && others.args.isNotEmpty()) repeat(ATTEMPTS / 2) { cmd += listOf(ON_FAIL) + others.args }
        return cmd
    }

    fun split(text: String): List<String> =
        Regex("\"([^\"]*)\"|'([^']*)'|(\\S+)").findAll(text).map { m ->
            (m.groups[1] ?: m.groups[2] ?: m.groups[3])!!.value
        }.toList()

    /** Параметры, которыми управляет приложение: в своей стратегии им не место. */
    fun forbidden(text: String): List<String> =
        split(text).filter { a ->
            a.startsWith("--") && a.substringBefore('=') in FORBIDDEN_LONG ||
                a.length >= 2 && a[0] == '-' && a[1] in FORBIDDEN_SHORT
        }

    private const val FORBIDDEN_SHORT = "ipDwEyhv"
    private val FORBIDDEN_LONG = setOf("--ip", "--port", "--daemon", "--pidfile", "--transparent", "--cache-dump",
        "--help", "--version")
}
