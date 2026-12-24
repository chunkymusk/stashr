package io.github.chunkymusk.stashr

import java.text.Normalizer
import java.util.Locale

/** Playlist auto-fill. Same behaviour as src/main/playlists.js in the desktop app. */
object Rules {
    private val other = Regex("[^\\p{L}\\p{N}]+")

    /** Lower case, letters and digits only, so "CaseOh", "caseoh_" and "Case Oh" all match each other. */
    fun squash(text: String?): String =
        Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFKD).lowercase(Locale.ROOT).replace(other, "")

    fun parseWords(text: String): List<String> =
        text.split(',', '\n').map { it.trim().take(60) }.filter { squash(it).isNotEmpty() }.distinctBy { squash(it) }.take(20)

    fun matches(rule: Rule, item: Item): Boolean {
        if (!rule.enabled) return false
        if (rule.type != "any" && rule.type != item.type) return false
        if (rule.music && item.music) return true
        val channel = squash(item.uploader)
        val title = squash(item.title)
        return rule.words.any { word ->
            val needle = squash(word)
            needle.isNotEmpty() &&
                ((rule.where != "title" && channel.contains(needle)) || (rule.where != "channel" && title.contains(needle)))
        }
    }

    private val named = Regex("\\bofficial\\s+(?:\\w+\\s+)?(?:music|lyrics?)\\s+video\\b|\\bofficial\\s+(?:music|lyrics?)\\b", RegexOption.IGNORE_CASE)
    private val looksLike = Regex(
        "\\bofficial\\s+(?:\\w+\\s+)?(?:video|audio|visuali[sz]er)\\b|\\b(?:music|lyrics?)\\s+video\\b|[(\\[](?:official|lyrics?|audio|m/?v|visuali[sz]er)[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val musicChannel = Regex("\\s-\\sTopic$|VEVO$", RegexOption.IGNORE_CASE)
    private val musicSite = Regex("^https?://(?:music\\.youtube\\.com|(?:[\\w-]+\\.)?soundcloud\\.com|[\\w-]+\\.bandcamp\\.com)/", RegexOption.IGNORE_CASE)

    /** Is this a song or music video? The site's own category decides when there is one. Same as src/main/music.js. */
    fun isMusic(title: String, uploader: String = "", url: String = "", categories: List<String> = emptyList()): Boolean = when {
        musicChannel.containsMatchIn(uploader) || musicSite.containsMatchIn(url) || named.containsMatchIn(title) -> true
        categories.isNotEmpty() -> categories.any { it.equals("music", ignoreCase = true) }
        else -> looksLike.containsMatchIn(title)
    }

    fun hasMusic(playlists: List<Playlist>) = playlists.any { it.rule.enabled && it.rule.music }

    /** Adds the playlist that collects music, unless there is one. */
    fun withMusic(playlists: List<Playlist>, library: List<Item>, id: String, now: Long): List<Playlist> =
        if (hasMusic(playlists)) playlists
        else playlists + applyRule(Playlist(id, uniqueName("Music", playlists), "#ec4899", Rule(enabled = true, music = true), createdAt = now), library)

    /** Puts a new item into the chosen playlists and every playlist whose rule matches it. */
    fun place(playlists: List<Playlist>, item: Item, chosen: List<String>): List<Playlist> = playlists.map { p ->
        if (item.id !in p.itemIds && (p.id in chosen || matches(p.rule, item))) p.copy(itemIds = p.itemIds + item.id) else p
    }

    fun applyRule(playlist: Playlist, library: List<Item>): Playlist {
        val have = playlist.itemIds.toSet()
        val fresh = library.filter { it.id !in have && matches(playlist.rule, it) }.sortedBy { it.addedAt }.map { it.id }
        return playlist.copy(itemIds = playlist.itemIds + fresh)
    }

    fun uniqueName(wanted: String, playlists: List<Playlist>, exceptId: String? = null): String {
        val base = wanted.trim().take(80).ifEmpty { "New playlist" }
        val taken = playlists.filter { it.id != exceptId }.map { it.name.lowercase() }.toSet()
        if (base.lowercase() !in taken) return base
        return generateSequence(2) { it + 1 }.map { "$base $it" }.first { it.lowercase() !in taken }
    }
}
