package io.github.chunkymusk.stashr.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.chunkymusk.stashr.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(app: AppState) {
    val ctx = LocalContext.current
    val s by Store.settings.flow.collectAsState()
    val engine by Engine.version.collectAsState()
    val update by Updater.available.collectAsState()
    var working by remember { mutableStateOf("") }
    fun set(change: (Settings) -> Settings) = Store.settings.update(change)

    Column(Modifier.fillMaxSize()) {
        PageTitle("Settings")
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            Section("Look", {
                Pick("Corners", listOf("sharp" to "Sharp", "rounded" to "Rounded", "soft" to "Soft"), s.corners) { v -> set { it.copy(corners = v) } }
                Pick("Text size", listOf(85 to "Small", 100 to "Normal", 115 to "Large", 130 to "Largest"), s.textScale) { v -> set { it.copy(textScale = v) } }
                Pick("Open Stashr on", listOf("download" to "Download", "library" to "Library", "music" to "Music", "playlists" to "Playlists"), s.startTab) { v -> set { it.copy(startTab = v) } }
                Pick("Library columns", listOf(1, 2, 3, 4).map { it to "$it" }, s.columns) { v -> set { it.copy(columns = v) } }
                Toggle("Show “Continue”", "Things you started, at the top of the library", s.showContinue) { v -> set { it.copy(showContinue = v) } }
            }) {
                Pick("Theme", listOf("system" to "Same as phone", "light" to "Light", "dark" to "Dark"), s.theme) { v -> set { it.copy(theme = v) } }
                Pick("Colors", paletteNames.toList(), s.palette) { v -> set { it.copy(palette = v) } }
                Labeled("Accent") { Swatches(accents, s.accent) { v -> set { it.copy(accent = v) } } }
            }
            Section("Downloads", {
                Pick("Video type", listOf("compatible" to "Compatible", "efficient" to "Smaller files"), s.codec, "Compatible plays on every phone. Smaller files need a newer phone, about 2021 or later.") { v -> set { it.copy(codec = v) } }
                Pick("At the same time", listOf(1, 2, 3, 4).map { it to "$it" }, s.parallel) { v -> set { it.copy(parallel = v) }; Downloads.pump() }
                Pick("Speed limit", listOf("" to "None", "500K" to "500 KB/s", "1M" to "1 MB/s", "3M" to "3 MB/s", "10M" to "10 MB/s"), s.rateLimit) { v -> set { it.copy(rateLimit = v) } }
                Toggle("Cover in audio files", "For MP3 and M4A", s.audioCover) { v -> set { it.copy(audioCover = v) } }
                Toggle("Cut out sponsors", "Uses SponsorBlock, for YouTube", s.sponsorblock) { v -> set { it.copy(sponsorblock = v) } }
            }) {
                Pick("Video quality", listOf("best" to "Max graphics", "1080" to "Default (1080p)", "720" to "Fast (720p)"), s.quality, "Max graphics is the best a video has, up to 4K, with bigger files.") { v -> set { it.copy(quality = v) } }
                Toggle("Collect music by itself", "Songs and music videos go into a Music playlist", s.autoMusic) { v -> set { it.copy(autoMusic = v) } }
                Pick("Save to", listOf("downloads" to "Download/Stashr", "media" to "Movies and Music"), s.saveTo, "Files stay on your phone if you uninstall Stashr.") { v -> set { it.copy(saveTo = v) } }
                Toggle("Only on Wi-Fi", "Downloads wait while you use mobile data", s.wifiOnly) { v -> set { it.copy(wifiOnly = v) }; Downloads.pump() }
                Toggle("Subtitles", "Added to the video when the site has them", s.subtitles) { v -> set { it.copy(subtitles = v) } }
                if (s.subtitles) Pick("Subtitle language", listOf("en" to "English", "es" to "Spanish", "fr" to "French", "de" to "German", "pt" to "Portuguese", "it" to "Italian", "ja" to "Japanese", "ko" to "Korean"), s.subLang) { v -> set { it.copy(subLang = v) } }
                Toggle("Tell me when a download is done", null, s.notifyDone) { v -> set { it.copy(notifyDone = v) } }
            }
            Section("Player") {
                Toggle("Continue where I stopped", null, s.resume) { v -> set { it.copy(resume = v) } }
                Toggle("Play the next one in the library", "Playlists always continue", s.autoplayNext) { v -> set { it.copy(autoplayNext = v) } }
                Toggle("Small window when I leave", "Videos keep playing in a floating window", s.pip) { v -> set { it.copy(pip = v) } }
                Toggle("Keep videos playing in the background", "Sound only, also with the screen off. Audio always does this.", s.backgroundVideo) { v -> set { it.copy(backgroundVideo = v) } }
                Pick("Skip buttons and double tap", listOf(5, 10, 15, 30).map { it to "$it s" }, s.skipSeconds) { v -> set { it.copy(skipSeconds = v) } }
            }
            Section("Library") {
                Action("Remove missing files", "Takes out items whose file you deleted elsewhere", if (working == "scan") "Checking…" else "Check") {
                    working = "scan"
                    app.scope.launch {
                        val gone = withContext(Dispatchers.IO) { Store.library.value.filter { !MediaFiles.exists(ctx, it.uri) }.map { it.id }.toSet() }
                        if (gone.isNotEmpty()) Store.forget(gone)
                        working = ""
                        app.say(if (gone.isEmpty()) "Nothing is missing" else "Removed ${gone.size}")
                    }
                }
            }
            Section("Updates and about") {
                Toggle("Check for new versions", null, s.checkUpdates) { v -> set { it.copy(checkUpdates = v) } }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Stashr ${BuildConfig.VERSION_NAME}")
                        Hint(update?.let { "Version ${it.version} is ready" } ?: "Your library stays when you update")
                    }
                    val v = update
                    if (v != null) UpdateButton(v, app) else TextButton({
                        working = "app"
                        app.scope.launch {
                            val result = runCatching { Updater.check() }
                            working = ""
                            if (result.isFailure) app.say("Couldn’t check. Look at your internet connection.") else if (result.getOrNull() == null) app.say("You have the newest version")
                        }
                    }, enabled = working != "app") { Text(if (working == "app") "Checking…" else "Check") }
                }
                Action("Download engine", "yt-dlp ${engine.ifEmpty { "(built in)" }}, updated by itself every day", if (working == "engine") "Updating…" else "Update") {
                    working = "engine"
                    app.scope.launch {
                        val result = runCatching { Engine.update() }
                        working = ""
                        app.say(result.fold({ if (it) "The engine is up to date" else "Try again when downloads are finished" }, { "Couldn’t update. Look at your internet connection." }))
                    }
                }
                Action("Source code and licenses", "This app is free software under the GPL-3.0", "Open") { app.browse(ctx, "${Updater.REPO}/tree/main/android") }
                Action("Report a problem", null, "Open") { app.browse(ctx, "${Updater.REPO}/issues") }
            }
        }
    }
}

@Composable
fun UpdateButton(v: NewVersion, app: AppState) {
    val ctx = LocalContext.current
    var progress by remember { mutableStateOf<Float?>(null) }
    TextButton({
        progress = 0f
        app.scope.launch {
            runCatching { Updater.install(ctx, v) { progress = it } }.onFailure { app.say(it.message ?: "The update couldn’t be downloaded") }
            progress = null
        }
    }, enabled = progress == null) { Text(progress?.let { "${(it * 100).toInt()}%" } ?: "Update now") }
}

/** What most people need, with the rest behind "More options". */
@Composable
private fun Section(title: String, more: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Text(title, Modifier.padding(top = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    Card(colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().animateContentSize().padding(horizontal = 16.dp, vertical = 6.dp)) {
            content()
            if (more != null) {
                if (open) more()
                TextButton({ open = !open }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (open) "Fewer options" else "More options")
                    Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Labeled(title: String, hint: String? = null, content: @Composable () -> Unit) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
    Text(title)
    if (hint != null) Hint(hint)
    content()
}

@Composable
private fun <T> Pick(title: String, options: List<Pair<T, String>>, selected: T, hint: String? = null, onPick: (T) -> Unit) = Labeled(title, hint) { Choices(options, selected, onPick = onPick) }

@Composable
private fun Toggle(title: String, hint: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 8.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title)
        if (hint != null) Hint(hint)
    }
    Switch(on, onChange)
}

@Composable
private fun Action(title: String, hint: String?, button: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(title)
        if (hint != null) Hint(hint)
    }
    TextButton(onClick, enabled = !button.endsWith("…")) { Text(button) }
}
