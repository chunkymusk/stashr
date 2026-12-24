package io.github.chunkymusk.stashr

/** The order things play in. */
object Order {
    /** The list around [current], with what was queued by hand right after it. Shuffled, everything else comes after. */
    fun <T> start(list: List<T>, current: T, queued: List<T>, shuffle: Boolean): List<T> {
        val rest = list.filter { it !in queued || it == current }
        val at = rest.indexOf(current)
        if (shuffle) return listOf(current) + queued.filter { it != current } + rest.filter { it != current }.shuffled()
        return rest.take(maxOf(at, 0)) + current + queued.filter { it != current } + rest.drop(at + 1)
    }
}

/** Names of the sites things come from, for the filter in the library. */
object Sites {
    private val names = mapOf(
        "youtube" to "YouTube", "youtu" to "YouTube", "tiktok" to "TikTok", "twitter" to "X", "x" to "X", "instagram" to "Instagram", "soundcloud" to "SoundCloud", "twitch" to "Twitch",
        "vimeo" to "Vimeo", "reddit" to "Reddit", "redd" to "Reddit", "facebook" to "Facebook", "fb" to "Facebook", "dailymotion" to "Dailymotion", "bilibili" to "Bilibili", "bandcamp" to "Bandcamp",
    )

    fun of(url: String): String {
        val host = Regex("^https?://([^/:?#]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase() ?: return ""
        val parts = host.split('.')
        return names[parts.getOrNull(parts.size - 2)] ?: host.removePrefix("www.").removePrefix("m.")
    }
}
