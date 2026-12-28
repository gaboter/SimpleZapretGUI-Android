package io.github.gaboter.simplezapret.core

/** Сервис со своим списком адресов и своей стратегией. */
data class Service(val id: String, val title: String, val hosts: List<String>, val targets: List<Target>)

/** Что проверять: heavy — скачать тело страницы, чтобы поймать обрыв после 16 КБ. */
data class Target(val host: String, val heavy: Boolean = false)

object Services {
    const val YOUTUBE = "youtube"
    const val DISCORD = "discord"
    const val CUSTOM = "my"

    val youtube = Service(
        YOUTUBE, "YouTube",
        listOf(
            "youtube.com", "youtu.be", "youtube-nocookie.com", "youtubekids.com", "ytimg.com", "ggpht.com",
            "googlevideo.com", "youtubei.googleapis.com", "youtube.googleapis.com", "jnn-pa.googleapis.com",
            "youtubeembeddedplayer.googleapis.com", "yt3.googleusercontent.com", "yt.be",
        ),
        listOf(
            Target("www.youtube.com", heavy = true), Target("i.ytimg.com"), Target("youtubei.googleapis.com"),
            Target("redirector.googlevideo.com"), Target("manifest.googlevideo.com"), Target("yt3.ggpht.com"),
        ),
    )
    val discord = Service(
        DISCORD, "Discord",
        listOf(
            "discord.com", "discord.gg", "discord.media", "discordapp.com", "discordapp.net", "discord.app",
            "discord.dev", "discord.gift", "discordcdn.com", "discordstatus.com", "discordactivities.com",
        ),
        listOf(
            Target("discord.com", heavy = true), Target("gateway.discord.gg"), Target("cdn.discordapp.com"),
            Target("media.discordapp.net"), Target("updates.discord.com"),
        ),
    )

    fun custom(hosts: List<String>) =
        Service(CUSTOM, "Мои сайты", hosts, hosts.take(8).map { Target(it, heavy = true) })

    fun enabled(disabled: Set<String>, custom: List<String>): List<Service> =
        listOf(youtube, discord, custom(custom)).filter { it.id !in disabled && it.hosts.isNotEmpty() }
}

object Hosts {
    private val label = Regex("[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?")
    private val ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    fun isIp(host: String) = ipv4.matches(host) && host.split('.').all { it.toInt() <= 255 }

    /** Домен из того, что ввёл человек: ссылка, адрес с портом, кириллица. null — это не адрес. */
    fun clean(input: String): String? {
        var s = input.trim().replace(Regex("^[A-Za-z][A-Za-z0-9+.-]*://"), "")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        s = s.substringBefore(':').removePrefix("*.").trim('.').lowercase()
        if (s.isEmpty()) return null
        s = runCatching { java.net.IDN.toASCII(s) }.getOrNull() ?: return null
        if (isIp(s)) return s
        if (ipv4.matches(s)) return null
        val parts = s.split('.')
        return s.takeIf { parts.size >= 2 && s.length <= 253 && parts.all(label::matches) }
    }

    fun parse(text: String): List<String> = text.split(Regex("[\\s,;]+")).mapNotNull(::clean).distinct()
}
