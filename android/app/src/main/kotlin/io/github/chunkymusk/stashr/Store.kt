package io.github.chunkymusk.stashr

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

/** A value kept in a JSON file, with a backup copy it falls back to if the file is damaged. */
class JsonFile<T>(private val file: File, private val serializer: KSerializer<T>, default: T, scope: CoroutineScope) {
    private val backup = File(file.path + ".bak")
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val state = MutableStateFlow(load(default))
    val flow: StateFlow<T> = state
    val value: T get() = state.value

    init {
        scope.launch { for (x in changed) runCatching { save() } }
    }

    private fun load(default: T): T {
        for (f in listOf(file, backup)) {
            if (!f.exists()) continue
            runCatching { return json.decodeFromString(serializer, f.readText()) }
            runCatching { f.copyTo(File("${f.path}.corrupt-${System.currentTimeMillis()}")) }
        }
        return default
    }

    fun update(change: (T) -> T) {
        state.update(change)
        changed.trySend(Unit)
    }

    @Synchronized
    private fun save() {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(serializer, state.value))
        if (file.exists()) file.renameTo(backup)
        tmp.renameTo(file)
    }
}

/** Everything Stashr remembers. */
object Store {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var library: JsonFile<List<Item>>
    lateinit var playlists: JsonFile<List<Playlist>>
    lateinit var jobs: JsonFile<List<Job>>
    lateinit var settings: JsonFile<Settings>
    lateinit var thumbs: File

    fun open(ctx: Context) {
        fun at(name: String) = File(ctx.filesDir, name)
        thumbs = at("thumbs").apply { mkdirs() }
        library = JsonFile(at("library.json"), ListSerializer(Item.serializer()), emptyList(), scope)
        playlists = JsonFile(at("playlists.json"), ListSerializer(Playlist.serializer()), emptyList(), scope)
        jobs = JsonFile(at("jobs.json"), ListSerializer(Job.serializer()), emptyList(), scope)
        settings = JsonFile(at("settings.json"), Settings.serializer(), Settings(), scope)
    }

    fun item(id: String?) = library.value.find { it.id == id }

    fun editItem(id: String, change: (Item) -> Item) =
        library.update { list -> list.map { if (it.id == id) change(it) else it } }

    fun editItems(ids: Set<String>, change: (Item) -> Item) =
        library.update { list -> list.map { if (it.id in ids) change(it) else it } }

    fun editJob(id: String, change: (Job) -> Job) =
        jobs.update { list -> list.map { if (it.id == id) change(it) else it } }

    /** Takes items out of the library and every playlist. The files are deleted by the caller. */
    fun forget(ids: Set<String>) {
        library.value.filter { it.id in ids && it.thumb.startsWith("/") }.forEach { File(it.thumb).delete() }
        library.update { list -> list.filter { it.id !in ids } }
        playlists.update { list -> list.map { p -> p.copy(itemIds = p.itemIds.filter { it !in ids }) } }
    }

    /** Whoever deletes or switches off the music playlist doesn't want it back with the next song. */
    private fun keepMusicChoice(change: () -> Unit) {
        val had = Rules.hasMusic(playlists.value)
        change()
        if (had && !Rules.hasMusic(playlists.value)) settings.update { it.copy(autoMusic = false) }
    }

    fun savePlaylist(id: String?, name: String, color: String, rule: Rule, itemIds: List<String> = emptyList()): String {
        val key = id ?: UUID.randomUUID().toString()
        val lib = library.value
        keepMusicChoice { playlists.update { list ->
            val unique = Rules.uniqueName(name, list, id)
            val old = list.find { it.id == id }
            val next = (old ?: Playlist(key, unique, createdAt = System.currentTimeMillis()))
                .let { it.copy(name = unique, color = color, rule = rule, itemIds = (it.itemIds + itemIds).distinct()) }
                .let { Rules.applyRule(it, lib) }
            if (old == null) list + next else list.map { if (it.id == id) next else it }
        } }
        return key
    }

    fun deletePlaylist(id: String) = keepMusicChoice { playlists.update { list -> list.filter { it.id != id } } }

    fun addToPlaylist(id: String, itemIds: List<String>) = playlists.update { list ->
        list.map { if (it.id == id) it.copy(itemIds = (it.itemIds + itemIds).distinct()) else it }
    }

    fun removeFromPlaylist(id: String, itemIds: Set<String>) = playlists.update { list ->
        list.map { if (it.id == id) it.copy(itemIds = it.itemIds.filter { i -> i !in itemIds }) else it }
    }

    fun reorderPlaylist(id: String, order: List<String>) = playlists.update { list ->
        list.map { p -> if (p.id == id) p.copy(itemIds = order.filter { it in p.itemIds } + p.itemIds.filter { it !in order }) else p }
    }
}
