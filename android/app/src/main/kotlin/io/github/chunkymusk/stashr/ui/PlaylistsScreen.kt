package io.github.chunkymusk.stashr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.chunkymusk.stashr.*

private fun length(items: List<Item>): String {
    val minutes = (items.sumOf { it.duration } / 60).toInt()
    val time = if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
    return "${items.size} ${if (items.size == 1) "item" else "items"}" + if (minutes > 0) " · $time" else ""
}

@Composable
fun PlaylistsScreen(app: AppState) {
    val ctx = LocalContext.current
    val playlists by Store.playlists.flow.collectAsState()
    val library by Store.library.flow.collectAsState()
    val byId = remember(library) { library.associateBy { it.id } }
    val open = playlists.find { it.id == app.openPlaylist }
    if (open != null) return PlaylistPage(open, open.itemIds.mapNotNull { byId[it] }, app)

    Column(Modifier.fillMaxSize()) {
        PageTitle("Playlists") { IconButton({ app.editPlaylist = EditPlaylist(null) }, Modifier.testTag("new-playlist")) { Icon(Icons.Filled.Add, "New playlist") } }
        if (playlists.isEmpty()) return@Column Empty(Ico.Playlists, "Make your first playlist", "Give it a word like “caseoh” and matching downloads go in by themselves.") {
            Button({ app.editPlaylist = EditPlaylist(null) }) { Text("New playlist") }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(playlists, key = { it.id }) { p ->
                val items = p.itemIds.mapNotNull { byId[it] }
                Row(Modifier.fillMaxWidth().clickable { app.openPlaylist = p.id }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(p, items, Modifier.size(64.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            if (p.rule.enabled) Icon(Ico.Magic, "Fills itself", Modifier.padding(start = 6.dp).size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Text(length(items), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (items.isNotEmpty()) IconButton({ if (items.all { it.isSong }) app.playSongs(ctx, items) else app.play(ctx, items) }) { Icon(Icons.Filled.PlayArrow, "Play ${p.name}", tint = MaterialTheme.colorScheme.primary) }
                }
            }
        }
    }
}

@Composable
fun Cover(p: Playlist, items: List<Item>, modifier: Modifier) = Box(modifier.clip(MaterialTheme.shapes.medium)) {
    val color = if (p.color.isEmpty()) MaterialTheme.colorScheme.primary else hex(p.color)
    if (items.isEmpty()) Box(Modifier.fillMaxSize().background(color.copy(alpha = .25f)), contentAlignment = Alignment.Center) { Icon(Ico.Playlists, null, tint = color) }
    else Picture(items.first().thumb, items.first().type, Modifier.fillMaxSize())
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(color))
}

/** Moves the row under the finger; rows are recognised by their String key. */
class Dragging(val list: LazyListState, val move: (String, String) -> Unit) {
    var key by mutableStateOf<String?>(null)
    var offset by mutableFloatStateOf(0f)

    fun by(dy: Float) {
        offset += dy
        val rows = list.layoutInfo.visibleItemsInfo
        val me = rows.find { it.key == key } ?: return
        val middle = me.offset + offset + me.size / 2
        val edge = when {
            middle > list.layoutInfo.viewportEndOffset - me.size -> 16f
            middle < list.layoutInfo.viewportStartOffset + me.size -> -16f
            else -> 0f
        }
        if (edge != 0f) offset += list.dispatchRawDelta(edge)
        val over = rows.find { it.key != key && it.contentType == "row" && middle.toInt() in it.offset..(it.offset + it.size) } ?: return
        offset += me.offset - over.offset
        move(key!!, over.key as String)
    }
}

@Composable
private fun PlaylistPage(p: Playlist, items: List<Item>, app: AppState) {
    val ctx = LocalContext.current
    var order by remember(items) { mutableStateOf(items) }
    val list = rememberLazyListState()
    val drag = remember(list) {
        Dragging(list) { from, to ->
            order = order.toMutableList().apply { add(indexOfFirst { it.id == to }, removeAt(indexOfFirst { it.id == from })) }
        }
    }
    var menu by remember { mutableStateOf(false) }
    val selecting = app.selection.isNotEmpty()
    val toggle = { i: Item -> app.selection = if (i.id in app.selection) app.selection - i.id else app.selection + i.id }
    // A playlist of songs plays like music, not like videos.
    val play = { start: Item?, shuffle: Boolean -> if (items.all { it.isSong }) app.playSongs(ctx, order, start, shuffle) else app.play(ctx, order, start, shuffle) }

    Column(Modifier.fillMaxSize()) {
        if (selecting) SelectionBar(app, items)
        else Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ app.openPlaylist = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to playlists") }
            Spacer(Modifier.weight(1f))
            TextButton({ app.addingTo = p.id }, Modifier.testTag("add-to")) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Add") }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Playlist options") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Add links") }, { menu = false; app.linksFor = p.id }, Modifier.testTag("add-links"), leadingIcon = { Icon(Ico.Paste, null) })
                    DropdownMenuItem({ Text("Edit") }, { menu = false; app.editPlaylist = EditPlaylist(p) }, leadingIcon = { Icon(Icons.Filled.Edit, null) })
                    DropdownMenuItem({ Text("Delete playlist") }, { menu = false; app.deletePlaylist = p }, leadingIcon = { Icon(Icons.Filled.Delete, null) })
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize().testTag("playlist"), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = 0, contentType = "header") {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cover(p, items, Modifier.size(96.dp))
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(p.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(length(items), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (p.rule.enabled) Text("Fills itself with: ${(listOfNotNull("music".takeIf { p.rule.music }) + p.rule.words).joinToString(", ")}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ play(null, false) }, Modifier.weight(1f).height(48.dp).testTag("play-all"), enabled = items.isNotEmpty(), shape = MaterialTheme.shapes.medium) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play all") }
                        OutlinedButton({ play(null, true) }, Modifier.weight(1f).height(48.dp), enabled = items.isNotEmpty(), shape = MaterialTheme.shapes.medium) { Icon(Ico.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Shuffle") }
                    }
                }
            }
            if (items.isEmpty()) item(key = 1, contentType = "header") {
                Empty(Ico.Playlists, "Nothing here yet", if (p.rule.enabled) "Matching downloads will show up here by themselves." else "Tap Add to pick from your library.")
            }
            items(order, key = { it.id }, contentType = { "row" }) { i ->
                val held = drag.key == i.id
                ItemRow(
                    i, i.id in app.selection || held, selecting,
                    Modifier.zIndex(if (held) 1f else 0f).graphicsLayer { translationY = if (held) drag.offset else 0f },
                    onClick = { if (selecting) toggle(i) else play(i, false) }, onLong = { toggle(i) },
                ) {
                    Row {
                        ItemMenu(i, app, p.id)
                        Icon(Ico.Drag, "Drag to reorder", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(40.dp).padding(8.dp).align(Alignment.CenterVertically).pointerInput(i.id) {
                            detectDragGestures(
                                onDragStart = { drag.key = i.id; drag.offset = 0f },
                                onDragEnd = { drag.key = null; Store.reorderPlaylist(p.id, order.map { it.id }) },
                                onDragCancel = { drag.key = null; order = items },
                            ) { change, amount -> change.consume(); drag.by(amount.y) }
                        })
                    }
                }
            }
        }
    }
}
