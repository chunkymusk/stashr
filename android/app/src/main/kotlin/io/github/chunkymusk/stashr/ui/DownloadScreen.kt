package io.github.chunkymusk.stashr.ui

import android.content.ClipboardManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chunkymusk.stashr.*

@Composable
fun DownloadScreen(app: AppState) {
    val ctx = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val jobs by Store.jobs.flow.collectAsState()
    val progress by Downloads.progress.collectAsState()
    val waiting by Downloads.waitingForWifi.collectAsState()
    val update by Updater.available.collectAsState()
    val go = { keyboard?.hide(); app.find(app.url) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            PageTitle("Download")
            Column(Modifier.padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    app.url, { app.url = it }, Modifier.fillMaxWidth().testTag("url"),
                    placeholder = { Text("Paste one link, or a bunch") }, maxLines = 4, shape = MaterialTheme.shapes.large,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go() }),
                    trailingIcon = {
                        if (app.url.isNotEmpty()) IconButton({ app.url = "" }) { Icon(Icons.Filled.Clear, "Clear") }
                    },
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({
                        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
                        val links = Formats.allUrls(clip)
                        if (links.isEmpty()) app.say("No link on the clipboard") else { app.url = links.joinToString("\n"); go() }
                    }, Modifier.weight(1f).height(48.dp), shape = MaterialTheme.shapes.medium) { Icon(Ico.Paste, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Paste") }
                    Button({ go() }, Modifier.weight(1f).height(48.dp).testTag("find"), enabled = app.url.isNotBlank() && !app.finding, shape = MaterialTheme.shapes.medium) {
                        if (app.finding) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else Icon(Ico.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp)); Text(if (app.finding) app.findingText else "Download")
                    }
                }
                if (app.finding) TextButton({ app.stopFinding() }, Modifier.align(Alignment.End)) { Text("Cancel") }
                app.findError?.let {
                    Text(it, Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        update?.let { v ->
            item {
                Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer)) {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Stashr ${v.version} is ready", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        UpdateButton(v, app)
                    }
                }
            }
        }
        if (jobs.isEmpty()) item {
            Empty(Ico.Download, "Nothing downloading", "Paste a link above, or tap Share in YouTube or your browser and choose Stashr.")
        } else {
            item {
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Queue", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (jobs.any { it.status == Status.DONE }) TextButton({ Downloads.clearFinished() }) { Text("Clear finished") }
                }
                if (waiting) Text("Waiting for Wi-Fi", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary)
            }
            items(jobs.sortedWith(compareBy({ it.status == Status.DONE }, { it.addedAt })), key = { it.id }) { job -> JobRow(job, progress[job.id], app) }
        }
    }
}

@Composable
private fun JobRow(job: Job, p: Prog?, app: AppState) {
    val ctx = LocalContext.current
    val done = job.status == Status.DONE
    Row(
        Modifier.fillMaxWidth().clickable(enabled = done) {
            Store.item(job.id)?.let { app.play(ctx, listOf(it), it) } ?: app.say("This was deleted from your library")
        }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).testTag("job"), verticalAlignment = Alignment.CenterVertically,
    ) {
        Picture(job.thumb, job.type, Modifier.width(96.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(job.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val text = when (job.status) {
                Status.QUEUED -> "Waiting"
                Status.PAUSED -> "Paused"
                Status.FAILED -> job.error
                Status.DONE -> "Done. Tap to play"
                Status.RUNNING -> when {
                    p == null -> "Starting…"
                    p.processing -> "Finishing…"
                    else -> listOfNotNull(
                        if (p.total > 0) "${bytes(p.done)} of ${bytes(p.total)}" else bytes(p.done),
                        if (p.speed > 0) "${bytes(p.speed.toLong())}/s" else null,
                        if (p.eta > 0) "${clock(p.eta.toDouble())} left" else null,
                    ).joinToString(" · ")
                }
            }
            Text(
                text, maxLines = if (job.status == Status.FAILED) 4 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = if (job.status == Status.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (job.status == Status.RUNNING) {
                Spacer(Modifier.height(6.dp))
                if (p == null || p.processing || p.total <= 0) LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
                else LinearProgressIndicator({ p.fraction }, Modifier.fillMaxWidth().height(4.dp), gapSize = 0.dp, drawStopIndicator = {})
            }
        }
        when (job.status) {
            Status.RUNNING, Status.QUEUED -> IconButton({ Downloads.pause(job.id) }) { Icon(Ico.Pause, "Pause") }
            Status.PAUSED -> IconButton({ Downloads.resume(job.id) }) { Icon(Icons.Filled.PlayArrow, "Resume") }
            Status.FAILED -> IconButton({ Downloads.resume(job.id) }) { Icon(Icons.Filled.Refresh, "Try again") }
            Status.DONE -> {}
        }
        IconButton({ Downloads.remove(job.id) }) { Icon(Icons.Filled.Close, if (done) "Clear from this list" else "Cancel download") }
    }
}

/** A box for a whole list of links that go into a playlist. */
@Composable
fun LinksDialog(p: Playlist, app: AppState) {
    var text by remember { mutableStateOf("") }
    val n = Formats.allUrls(text).size
    AlertDialog(
        modifier = Modifier.testable(), onDismissRequest = { if (text.isBlank()) app.linksFor = null }, title = { Text("Add links to “${p.name}”", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().testTag("links"), placeholder = { Text("Paste your links here, one per line") }, minLines = 5, maxLines = 10)
        },
        confirmButton = {
            TextButton({
                app.linksFor = null
                app.tab = "download"
                app.url = Formats.allUrls(text).joinToString("\n")
                app.find(app.url, p.id)
            }, Modifier.testTag("links-load"), enabled = n > 0 && !app.finding) { Text(if (n > 1) "Load $n links" else "Load") }
        },
        dismissButton = { TextButton({ app.linksFor = null }) { Text("Cancel") } },
    )
}

/** Choose video or audio, quality and playlists for a found link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(found: Lookup, app: AppState) {
    val ctx = LocalContext.current
    val settings by Store.settings.flow.collectAsState()
    var type by remember { mutableStateOf(if (found.hasVideo) settings.type else AUDIO) }
    var quality by remember { mutableStateOf(settings.quality) }
    var audio by remember { mutableStateOf(settings.audioFormat) }
    var playlists by remember { mutableStateOf(setOfNotNull(app.findFor)) }
    var picked by remember { mutableStateOf(found.entries.indices.toSet()) }
    var newName by remember { mutableStateOf(false) }

    ModalBottomSheet({ app.found = null }, Modifier.testable(), sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth()) {
            LazyColumn(Modifier.weight(1f, fill = false).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Picture(found.thumb, type, Modifier.width(128.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(found.title, maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(
                                listOf(found.uploader, if (found.isList) "${found.entries.size} videos" else if (found.duration > 0) clock(found.duration) else "").filter { it.isNotEmpty() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (found.isLive) item { Text("This is live right now. The download runs until the stream ends or you cancel it.", color = MaterialTheme.colorScheme.error) }
                if (found.hasVideo) item {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(VIDEO to "Video", AUDIO to "Audio only").forEachIndexed { i, (v, label) ->
                            SegmentedButton(type == v, { type = v }, SegmentedButtonDefaults.itemShape(i, 2), Modifier.testTag("type-$v")) { Text(label) }
                        }
                    }
                }
                item {
                    fun size(key: String) = found.sizes[key]?.let { "  ~${bytes(it)}" }.orEmpty()
                    if (type == VIDEO) Choices(Formats.QUALITIES.map { k -> k to Formats.qualityLabel(k, found.maxHeight) + size(k) }, quality) { quality = it }
                    else Choices(Formats.AUDIO_FORMATS.map { it to it.uppercase() + size(it) }, audio) { audio = it }
                }
                item {
                    Text("Playlists", style = MaterialTheme.typography.titleSmall)
                    PlaylistPicker(playlists, { playlists = it }, { newName = true })
                }
                if (found.isList) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${picked.size} of ${found.entries.size} chosen", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            TextButton({ picked = if (picked.size == found.entries.size) emptySet() else found.entries.indices.toSet() }) { Text(if (picked.size == found.entries.size) "Choose none" else "Choose all") }
                        }
                    }
                    itemsIndexed(found.entries) { i, e ->
                        Row(Modifier.fillMaxWidth().clickable { picked = if (i in picked) picked - i else picked + i }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(i in picked, null, Modifier.padding(end = 12.dp))
                            Text(e.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (e.duration > 0) Text(clock(e.duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Button(
                {
                    val ids = playlists.toList()
                    val jobs = if (found.isList) found.entries.filterIndexed { i, _ -> i in picked }.map { Downloads.newJob(it.url, it.title, it.uploader, it.thumb, type, quality, audio, ids) }
                    else listOf(Downloads.newJob(found.url, found.title, found.uploader, found.thumb, type, quality, audio, ids))
                    // The last choice is remembered for next time.
                    Store.settings.update { it.copy(type = if (found.hasVideo) type else it.type, quality = if (type == VIDEO) quality else it.quality, audioFormat = if (type == AUDIO) audio else it.audioFormat) }
                    app.url = ""
                    app.found = null
                    app.beforeSaving(ctx) { Downloads.add(jobs) }
                },
                Modifier.fillMaxWidth().padding(16.dp).height(52.dp).testTag("start"), enabled = !found.isList || picked.isNotEmpty(), shape = MaterialTheme.shapes.medium,
            ) { Text(if (found.isList) "Download ${picked.size}" else "Download") }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
    if (newName) PlaylistDialog(EditPlaylist(if (found.isList && found.url.isNotEmpty()) Playlist("", found.title.take(80)) else null) { playlists = playlists + it }) { newName = false }
}
