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
        val channel = squash(item.uploader)
        val title = squash(item.title)
        return rule.words.any { word ->
            val needle = squash(word)
            needle.isNotEmpty() &&
                ((rule.where != "title" && channel.contains(needle)) || (rule.where != "channel" && title.contains(needle)))
        }
    }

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
