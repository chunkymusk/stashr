package io.github.chunkymusk.stashr.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import io.github.chunkymusk.stashr.*
import java.io.File

@Composable
fun Picture(source: String, type: String, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Icon(if (type == AUDIO) Ico.Music else Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f))
        if (source.isNotEmpty()) AsyncImage(
            model = if (source.startsWith("/")) File(source) else source,
            contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun Thumb(item: Item, modifier: Modifier = Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.medium)) {
        Picture(item.thumb, item.type, Modifier.fillMaxSize())
        if (item.duration > 0) Badge(clock(item.duration), Modifier.align(Alignment.BottomEnd))
        if (item.starred) Icon(Icons.Filled.Star, "Starred", Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp), tint = Color(0xFFFBBF24))
        if (item.position > 0 && item.duration > 0) LinearProgressIndicator(
            progress = { (item.position / 1000f / item.duration.toFloat()).coerceIn(0f, 1f) },
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp), gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

@Composable
fun Badge(text: String, modifier: Modifier = Modifier) = Text(
    text, color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium,
    modifier = modifier.padding(6.dp).background(Color.Black.copy(alpha = .72f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
)

@Composable
fun Empty(icon: ImageVector, title: String, text: String, action: (@Composable () -> Unit)? = null) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 56.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
    }
    Spacer(Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Spacer(Modifier.height(4.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    if (action != null) {
        Spacer(Modifier.height(16.dp))
        action()
    }
}

@Composable
fun PageTitle(text: String, actions: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
    actions()
}

/** A row of choices that scrolls sideways when it doesn't fit. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Choices(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onPick: (T) -> Unit) = Row(
    modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    options.forEach { (value, label) ->
        FilterChip(selected = value == selected, onClick = { onPick(value) }, label = { Text(label, maxLines = 1) }, shape = MaterialTheme.shapes.small)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemRow(
    item: Item, selected: Boolean, selecting: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, onLong: () -> Unit,
    trailing: @Composable () -> Unit,
) = Row(
    modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLong).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Thumb(item, Modifier.width(112.dp).aspectRatio(16f / 9f))
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(describe(item), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (selecting) Checkbox(selected, { onClick() }) else trailing()
}

fun describe(item: Item) = listOf(item.uploader, item.label, if (item.size > 0) bytes(item.size) else "").filter { it.isNotEmpty() }.joinToString(" · ")

/** Everything that can be done with one or more items. */
@Composable
fun ItemMenu(item: Item, app: AppState, playlistId: String? = null) {
    var open by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Box {
        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, "More options for ${item.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        DropdownMenu(open, { open = false }) {
            @Composable fun entry(label: String, icon: ImageVector, action: () -> Unit) =
                DropdownMenuItem({ Text(label) }, { open = false; action() }, leadingIcon = { Icon(icon, null) })
            entry("Play next", Ico.PlaylistAdd) { PlayerHub.playNext(ctx, listOf(item)); app.say("Playing next") }
            entry("Add to queue", Ico.Rows) { PlayerHub.addToQueue(ctx, listOf(item)); app.say("Added to the queue") }
            entry("Add to playlist", Ico.Playlists) { app.pickPlaylistFor = setOf(item.id) }
            entry(if (item.starred) "Remove star" else "Star", if (item.starred) Ico.StarOutline else Icons.Filled.Star) { Store.editItem(item.id) { it.copy(starred = !it.starred) } }
            entry(if (item.watched) "Mark as unwatched" else "Mark as watched", Icons.Filled.Check) { Store.editItem(item.id) { it.copy(watched = !it.watched, position = 0) } }
            entry("Rename", Icons.Filled.Edit) { app.renaming = item }
            entry("Share", Icons.Filled.Share) { app.guard { MediaFiles.share(ctx, listOf(item)) } }
            if (item.pageUrl.startsWith("http")) entry("Open web page", Icons.Filled.Info) { app.browse(ctx, item.pageUrl) }
            if (playlistId != null) entry("Remove from playlist", Icons.Filled.Clear) { Store.removeFromPlaylist(playlistId, setOf(item.id)) }
            entry("Delete", Icons.Filled.Delete) { app.deleting = setOf(item.id) }
        }
    }
}

@Composable
fun PlaylistPicker(chosen: Set<String>, onChange: (Set<String>) -> Unit, onNew: () -> Unit, modifier: Modifier = Modifier) {
    val playlists by Store.playlists.flow.collectAsState()
    Column(modifier) {
        playlists.forEach { p ->
            Row(
                Modifier.fillMaxWidth().clickable { onChange(if (p.id in chosen) chosen - p.id else chosen + p.id) }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(p.id in chosen, null, Modifier.padding(end = 12.dp))
                Dot(p, Modifier.padding(end = 10.dp))
                Text(p.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p.rule.enabled) Icon(Ico.Magic, "Fills itself", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        TextButton(onNew) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("New playlist") }
    }
}

@Composable
fun Dot(p: Playlist, modifier: Modifier = Modifier) =
    Box(modifier.size(10.dp).background(if (p.color.isEmpty()) MaterialTheme.colorScheme.primary else hex(p.color), CircleShape))

@Composable
fun AddToPlaylistDialog(ids: Set<String>, app: AppState) {
    var chosen by remember { mutableStateOf(setOf<String>()) }
    AlertDialog(
        onDismissRequest = { app.pickPlaylistFor = null },
        title = { Text("Add to playlist") },
        text = {
            PlaylistPicker(chosen, { chosen = it }, {
                app.pickPlaylistFor = null
                app.editPlaylist = EditPlaylist(null, ids.toList())
            }, Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton({
                chosen.forEach { Store.addToPlaylist(it, ids.toList()) }
                app.pickPlaylistFor = null
                app.selection = emptySet()
                app.say("Added")
            }, enabled = chosen.isNotEmpty()) { Text("Add") }
        },
        dismissButton = { TextButton({ app.pickPlaylistFor = null }) { Text("Cancel") } },
    )
}

class EditPlaylist(val playlist: Playlist?, val itemIds: List<String> = emptyList(), val onSaved: (String) -> Unit = {})

/** Lets the tests on the emulator find things by name. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.testable() = semantics { testTagsAsResourceId = true }

@Composable
fun PlaylistDialog(edit: EditPlaylist, onClose: () -> Unit) {
    val p = edit.playlist
    var name by remember { mutableStateOf(p?.name.orEmpty()) }
    var color by remember { mutableStateOf(p?.color.orEmpty()) }
    var auto by remember { mutableStateOf(p?.rule?.enabled ?: false) }
    var words by remember { mutableStateOf(p?.rule?.words?.joinToString(", ").orEmpty()) }
    var music by remember { mutableStateOf(p?.rule?.music ?: false) }
    var where by remember { mutableStateOf(p?.rule?.where ?: "any") }
    var type by remember { mutableStateOf(p?.rule?.type ?: "any") }
    val library by Store.library.flow.collectAsState()
    val parsed = Rules.parseWords(words)
    val rule = Rule(auto && (parsed.isNotEmpty() || music), music, parsed, where, type)
    AlertDialog(
        modifier = Modifier.testable(),
        onDismissRequest = onClose,
        title = { Text(if (p?.id.isNullOrEmpty()) "New playlist" else "Edit playlist") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(80) }, label = { Text("Name") }, placeholder = { Text("caseoh vids") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("playlist-name"))
                Swatches(listOf("") + accents, color) { color = it }
                Row(Modifier.fillMaxWidth().clickable { auto = !auto }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Fill itself")
                        Text("Matching downloads go in by themselves", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(auto, { auto = it }, Modifier.testTag("playlist-auto"))
                }
                if (auto) {
                    Row(Modifier.fillMaxWidth().clickable { music = !music }.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(music, null, Modifier.padding(end = 12.dp))
                        Text("All music: songs and music videos")
                    }
                    OutlinedTextField(
                        words, { words = it }, label = { Text("Words") }, placeholder = { Text("caseoh") }, modifier = Modifier.fillMaxWidth().testTag("playlist-words"),
                        supportingText = {
                            val n = library.count { Rules.matches(rule, it) }
                            Text(if (parsed.isEmpty() && !music) "Separate several with commas" else "$n in your library match now")
                        },
                    )
                    Choices(listOf("any" to "Channel or title", "channel" to "Channel", "title" to "Title"), where) { where = it }
                    Choices(listOf("any" to "Video and audio", VIDEO to "Video", AUDIO to "Audio"), type) { type = it }
                }
            }
        },
        confirmButton = {
            TextButton({
                edit.onSaved(Store.savePlaylist(p?.id?.ifEmpty { null }, name, color, rule, edit.itemIds))
                onClose()
            }, Modifier.testTag("playlist-save"), enabled = name.isNotBlank()) { Text(if (p?.id.isNullOrEmpty()) "Create" else "Save") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun Swatches(colors: List<String>, selected: String, onPick: (String) -> Unit) = Row(
    Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    colors.forEach { c ->
        val shown = if (c.isEmpty()) MaterialTheme.colorScheme.primary else hex(c)
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Use color $c") { onPick(c) }.padding(6.dp)
                .border(2.dp, if (c == selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape).padding(4.dp).background(shown, CircleShape),
        )
    }
}

@Composable
fun RenameDialog(item: Item, onClose: () -> Unit) {
    var title by remember { mutableStateOf(item.title) }
    AlertDialog(
        onDismissRequest = onClose, title = { Text("Rename") },
        text = { OutlinedTextField(title, { title = it.take(300) }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ Store.editItem(item.id) { it.copy(title = title.trim()) }; onClose() }, enabled = title.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}

@Composable
fun QueueList(now: Now, modifier: Modifier = Modifier) {
    val library by Store.library.flow.collectAsState()
    val byId = remember(library) { library.associateBy { it.id } }
    var order by remember(now.queue) { mutableStateOf(now.queue) }
    val list = rememberLazyListState(now.index)
    val drag = remember(list) { Dragging(list) { from, to -> order = order.toMutableList().apply { add(indexOf(to), removeAt(indexOf(from))) } } }
    LazyColumn(modifier, state = list) {
        items(order, key = { it }, contentType = { "row" }) { id ->
            val item = byId[id] ?: return@items
            val held = drag.key == id
            SongRow(
                item, id == now.id, held, { PlayerHub.controller.value?.run { seekTo(now.queue.indexOf(id), PlaybackService.startPosition(id)); play() } }, {},
                Modifier.zIndex(if (held) 1f else 0f).graphicsLayer { translationY = if (held) drag.offset else 0f },
            ) {
                if (id != now.id) IconButton({ PlayerHub.remove(now.queue.indexOf(id)) }) { Icon(Icons.Filled.Clear, "Remove from queue", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                Icon(Ico.Drag, "Drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp).padding(8.dp).pointerInput(id, now.queue) {
                    detectDragGestures(
                        onDragStart = { drag.key = id; drag.offset = 0f },
                        onDragEnd = { drag.key = null; PlayerHub.move(now.queue.indexOf(id), order.indexOf(id)) },
                        onDragCancel = { drag.key = null; order = now.queue },
                    ) { change, amount -> change.consume(); drag.by(amount.y) }
                })
            }
        }
    }
}
