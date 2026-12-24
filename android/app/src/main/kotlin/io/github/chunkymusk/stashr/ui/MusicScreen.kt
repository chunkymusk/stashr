package io.github.chunkymusk.stashr.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chunkymusk.stashr.*

/** Songs and music videos, played with their cover instead of a picture. */
@Composable
fun MusicScreen(app: AppState) {
    val ctx = LocalContext.current
    val library by Store.library.flow.collectAsState()
    val playlists by Store.playlists.flow.collectAsState()
    val now by PlayerHub.now.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var order by rememberSaveable { mutableStateOf("newest") }
    val songs = remember(library) { library.filter { it.isSong } }
    val shown = remember(songs, query, order) {
        val kept = if (order == "starred") songs.filter { it.starred } else songs
        sorted(search(kept, query), if (order == "starred") "newest" else order)
    }
    val byId = remember(library) { library.associateBy { it.id } }
    val covers = remember(playlists, byId) {
        playlists.map { p -> p to p.itemIds.mapNotNull { byId[it] } }.filter { (p, items) -> p.rule.music || items.isEmpty() || items.any { it.isSong } }
    }
    val selecting = app.selection.isNotEmpty()
    val toggle = { i: Item -> app.selection = if (i.id in app.selection) app.selection - i.id else app.selection + i.id }
    val newPlaylist = {
        app.editPlaylist = EditPlaylist(null) { id ->
            app.tab = "playlists"
            app.openPlaylist = id
            app.addingTo = id
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (selecting) SelectionBar(app, shown) else PageTitle("Music")
        if (songs.isEmpty()) return@Column Empty(Ico.Music, "No music yet", "Share a link to Stashr and choose Audio. Music videos are collected here too.") {
            Button({ app.tab = "download" }) { Text("Download something") }
        }
        LazyColumn(Modifier.fillMaxSize().testTag("music"), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "top", contentType = "top") {
                Column {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ app.playSongs(ctx, shown) }, Modifier.weight(1f).height(48.dp).testTag("music-play"), enabled = shown.isNotEmpty(), shape = MaterialTheme.shapes.medium) {
                            Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play all")
                        }
                        OutlinedButton({ app.playSongs(ctx, shown, shuffle = true) }, Modifier.weight(1f).height(48.dp), enabled = shown.isNotEmpty(), shape = MaterialTheme.shapes.medium) {
                            Icon(Ico.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Shuffle")
                        }
                    }
                    LazyRow(Modifier.padding(top = 16.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(covers, key = { it.first.id }) { (p, items) ->
                            Tile(p.name, "${items.size} ${if (items.size == 1) "item" else "items"}", { app.tab = "playlists"; app.openPlaylist = p.id }) { Cover(p, items, Modifier.fillMaxSize()) }
                        }
                        item(key = "new") {
                            Tile("New playlist", "Pick your songs", newPlaylist) {
                                Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, null) }
                            }
                        }
                    }
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp), placeholder = { Text("Search songs and artists") }, singleLine = true,
                        shape = MaterialTheme.shapes.large, leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Filled.Clear, "Clear search") } },
                    )
                    Choices(listOf("newest" to "Newest", "title" to "Title", "channel" to "Artist", "starred" to "Starred"), order, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { order = it }
                }
            }
            if (shown.isEmpty()) item(key = "none", contentType = "top") { Empty(Icons.Filled.Search, "Nothing found", "Try another word.") }
            items(shown, key = { it.id }, contentType = { "row" }) { i ->
                SongRow(i, i.id == now.id, i.id in app.selection, { if (selecting) toggle(i) else if (i.id == now.id) app.playerOpen = true else app.playSongs(ctx, shown, i) }, { toggle(i) }) {
                    if (selecting) Checkbox(i.id in app.selection, { toggle(i) }) else ItemMenu(i, app)
                }
            }
        }
    }
}

@Composable
private fun Tile(title: String, hint: String, onClick: () -> Unit, picture: @Composable () -> Unit) = Column(Modifier.width(124.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick)) {
    Box(Modifier.size(124.dp)) { picture() }
    Text(title, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    Text(hint, Modifier.padding(bottom = 4.dp), maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(item: Item, playing: Boolean, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) = Row(
    modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLong).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Picture(item.thumb, AUDIO, Modifier.size(50.dp).clip(MaterialTheme.shapes.small))
    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
        Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, color = if (playing) MaterialTheme.colorScheme.primary else Color.Unspecified)
        Text(listOf(item.uploader, clock(item.duration)).filter { it.isNotEmpty() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    trailing()
}

/** Ticks what goes into a playlist. Songs come first when the playlist is about music. */
@Composable
fun AddItemsDialog(p: Playlist, app: AppState) {
    val library by Store.library.flow.collectAsState()
    var query by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    val list = remember(library, query, p) {
        val songs = p.rule.music || p.itemIds.isEmpty() || library.any { it.id in p.itemIds && it.isSong }
        search(library, query).filter { it.id !in p.itemIds }.sortedWith(compareByDescending<Item> { songs && it.isSong }.thenByDescending { it.addedAt })
    }
    AlertDialog(
        modifier = Modifier.testable(), onDismissRequest = { app.addingTo = null }, title = { Text("Add to “${p.name}”", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search your library") }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) })
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp).padding(top = 8.dp)) {
                    if (list.isEmpty()) item { Text(if (query.isEmpty()) "Everything in your library is already in here." else "Nothing found", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(list, key = { it.id }) { i ->
                        val on = i.id in chosen
                        Row(Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - i.id else chosen + i.id }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Picture(i.thumb, i.type, Modifier.size(44.dp).clip(MaterialTheme.shapes.small))
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(i.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(i.uploader.ifEmpty { clock(i.duration) }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(on, null)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ Store.addToPlaylist(p.id, library.map { it.id }.filter { it in chosen }); app.addingTo = null }, Modifier.testTag("add-items"), enabled = chosen.isNotEmpty()) { Text(if (chosen.isEmpty()) "Add" else "Add ${chosen.size}") } },
        dismissButton = { TextButton({ app.addingTo = null }) { Text(if (p.itemIds.isEmpty()) "Later" else "Cancel") } },
    )
}
