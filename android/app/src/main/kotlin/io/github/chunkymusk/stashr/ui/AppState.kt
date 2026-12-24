package io.github.chunkymusk.stashr.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import io.github.chunkymusk.stashr.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job as Task
import kotlinx.coroutines.launch

/** What the screens share while the app is open. */
class AppState(val scope: CoroutineScope) {
    val snackbar = SnackbarHostState()
    var tab by mutableStateOf(Store.settings.value.startTab)
    var openPlaylist by mutableStateOf<String?>(null)
    var playerOpen by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var inPip by mutableStateOf(false)

    var url by mutableStateOf("")
    var finding by mutableStateOf(false)
    var findError by mutableStateOf<String?>(null)
    var found by mutableStateOf<Lookup?>(null)
    var findingText by mutableStateOf("Looking…")
    /** The playlist that links go into, when they were added from its page. */
    var findFor by mutableStateOf<String?>(null)
    var linksFor by mutableStateOf<String?>(null)

    var selection by mutableStateOf(setOf<String>())
    var pickPlaylistFor by mutableStateOf<Set<String>?>(null)
    var editPlaylist by mutableStateOf<EditPlaylist?>(null)
    var addingTo by mutableStateOf<String?>(null)
    var deletePlaylist by mutableStateOf<Playlist?>(null)
    var renaming by mutableStateOf<Item?>(null)
    var deleting by mutableStateOf<Set<String>?>(null)

    /** Asks Android for a permission; set by the activity. */
    var ask: (String, (Boolean) -> Unit) -> Unit = { _, done -> done(false) }
    private var lookup: Task? = null

    fun say(text: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text)
        }
    }

    fun guard(action: () -> Unit) = runCatching(action).onFailure { say("That didn’t work. The file may be gone.") }.let { }

    fun browse(ctx: Context, url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { say("No app can open this link") }.let { }

    private fun findMany(links: List<String>) {
        lookup?.cancel()
        finding = true
        findError = null
        findingText = "0 of ${links.size}"
        lookup = scope.launch {
            try {
                val (entries, failed) = Engine.lookupAll(links) { n -> scope.launch { findingText = "$n of ${links.size}" } }
                if (failed.isNotEmpty()) findError = "${failed.size} of ${links.size} links couldn’t be loaded. ${failed.first()}"
                if (entries.isNotEmpty()) found = Lookup("", if (entries.size == 1) "1 item" else "${entries.size} items", thumb = entries.first().thumb, entries = entries)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                findError = e.message ?: "Something went wrong. Try again."
            }
            finding = false
        }
    }

    fun find(text: String, playlistId: String? = null) {
        findFor = playlistId
        findingText = "Looking…"
        Formats.allUrls(text).takeIf { it.size > 1 }?.let { return findMany(it) }
        val link = Formats.firstUrl(text) ?: text.trim().takeIf { Regex("^[\\w-]+(\\.[\\w-]+)+/\\S+$").matches(it) }?.let { "https://$it" }
        if (link == null) {
            findError = "That doesn’t look like a link."
            return
        }
        lookup?.cancel()
        finding = true
        findError = null
        lookup = scope.launch {
            try {
                found = Engine.lookup(link)
                finding = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                findError = e.message ?: "Something went wrong. Try again."
                finding = false
            }
        }
    }

    fun stopFinding() {
        lookup?.cancel()
        finding = false
    }

    fun shared(text: String?) {
        val link = Formats.firstUrl(text) ?: return say("There was no link in what you shared")
        tab = "download"
        playerOpen = false
        fullscreen = false
        found = null
        val all = Formats.allUrls(text)
        url = if (all.size > 1) all.joinToString("\n") else link
        find(url)
    }

    /** Songs start in the bar at the bottom, so browsing goes on. */
    fun playSongs(ctx: Context, items: List<Item>, start: Item? = null, shuffle: Boolean = false) = play(ctx, items, start, shuffle, open = false, cover = true)

    fun play(ctx: Context, items: List<Item>, start: Item? = null, shuffle: Boolean = false, open: Boolean = true, cover: Boolean = false) {
        if (start != null && !MediaFiles.exists(ctx, start.uri)) return say("This file is no longer on your phone")
        PlayerHub.play(ctx, items, start, shuffle, cover)
        playerOpen = open
    }

    /** Asks for what saving and progress notifications need, then goes ahead. */
    fun beforeSaving(ctx: Context, action: () -> Unit) {
        fun missing(p: String) = ContextCompat.checkSelfPermission(ctx, p) != PackageManager.PERMISSION_GRANTED
        when {
            Build.VERSION.SDK_INT < 29 && missing(Manifest.permission.WRITE_EXTERNAL_STORAGE) ->
                ask(Manifest.permission.WRITE_EXTERNAL_STORAGE) { ok -> if (ok) action() else say("Stashr needs storage access to save downloads") }
            // Downloads work without notifications too, so a "no" is fine.
            Build.VERSION.SDK_INT >= 33 && missing(Manifest.permission.POST_NOTIFICATIONS) -> ask(Manifest.permission.POST_NOTIFICATIONS) { action() }
            else -> action()
        }
    }

    fun delete(ctx: Context, ids: Set<String>) {
        val items = Store.library.value.filter { it.id in ids }
        PlayerHub.forget(ids)
        Store.forget(ids)
        selection = emptySet()
        Store.scope.launch { items.forEach { MediaFiles.delete(ctx, it.uri) } }
        say(if (items.size == 1) "Deleted" else "Deleted ${items.size} files")
    }

    /** Handles the back gesture. Returns false when there is nothing left to close. */
    val canGoBack get() = fullscreen || playerOpen || selection.isNotEmpty() || openPlaylist != null || tab != Store.settings.value.startTab

    fun back() {
        when {
            fullscreen -> fullscreen = false
            playerOpen -> playerOpen = false
            selection.isNotEmpty() -> selection = emptySet()
            tab == "playlists" && openPlaylist != null -> openPlaylist = null
            else -> { openPlaylist = null; tab = Store.settings.value.startTab }
        }
    }
}
