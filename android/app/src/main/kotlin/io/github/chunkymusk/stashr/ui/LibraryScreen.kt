package io.github.chunkymusk.stashr.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chunkymusk.stashr.*

private val sorts = listOf("newest" to "Newest", "oldest" to "Oldest", "title" to "Title", "channel" to "Channel", "longest" to "Longest", "largest" to "Largest")

fun sorted(items: List<Item>, by: String): List<Item> = when (by) {
    "oldest" -> items.sortedBy { it.addedAt }
    "title" -> items.sortedBy { it.title.lowercase() }
    "channel" -> items.sortedBy { it.uploader.lowercase() }
    "longest" -> items.sortedByDescending { it.duration }
    "largest" -> items.sortedByDescending { it.size }
    else -> items.sortedByDescending { it.addedAt }
}

fun search(items: List<Item>, text: String): List<Item> {
    val words = text.lowercase().split(' ').filter { it.isNotBlank() }
    return if (words.isEmpty()) items else items.filter { i -> words.all { w -> i.title.lowercase().contains(w) || i.uploader.lowercase().contains(w) } }
}

@Composable
fun LibraryScreen(app: AppState) {
    val ctx = LocalContext.current
    val library by Store.library.flow.collectAsState()
    val settings by Store.settings.flow.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sorting by remember { mutableStateOf(false) }
    val shown = remember(library, query, filter, settings.sort) {
        val kept = library.filter {
            when (filter) {
                VIDEO, AUDIO -> it.type == filter
                "starred" -> it.starred
                "unwatched" -> !it.watched
                "all" -> true
                else -> Sites.of(it.pageUrl) == filter.removePrefix("site:")
            }
        }
        sorted(search(kept, query), settings.sort)
    }
    // Sites join the filters once there is more than one.
    val sites = remember(library) { library.groupingBy { Sites.of(it.pageUrl) }.eachCount().filterKeys { it.isNotEmpty() }.entries.sortedByDescending { it.value }.map { it.key }.takeIf { it.size > 1 }.orEmpty() }
    LaunchedEffect(sites) { if (filter.startsWith("site:") && filter.removePrefix("site:") !in sites) filter = "all" }
    val unfinished = remember(library) { library.filter { it.position > 5000 }.sortedByDescending { it.lastPlayed }.take(10) }
    val grid = settings.libraryView == "grid"
    val selecting = app.selection.isNotEmpty()
    val toggle = { i: Item -> app.selection = if (i.id in app.selection) app.selection - i.id else app.selection + i.id }
    val open = { i: Item ->
        if (selecting) toggle(i)
        else app.play(ctx, if (settings.autoplayNext) shown else listOf(i), i)
    }

    Column(Modifier.fillMaxSize()) {
        if (selecting) SelectionBar(app, shown)
        else PageTitle("Library") {
            Box {
                IconButton({ sorting = true }) { Icon(Ico.Sort, "Sort") }
                DropdownMenu(sorting, { sorting = false }) {
                    sorts.forEach { (key, label) ->
                        DropdownMenuItem({ Text(label) }, { sorting = false; Store.settings.update { it.copy(sort = key) } }, leadingIcon = { if (key == settings.sort) Icon(Icons.Filled.Check, null) })
                    }
                }
            }
            IconButton({ Store.settings.update { it.copy(libraryView = if (grid) "list" else "grid") } }) { Icon(if (grid) Ico.Rows else Ico.Grid, if (grid) "Show as list" else "Show as grid") }
        }
        if (library.isEmpty()) {
            Empty(Ico.Library, "Your library is empty", "Everything you download shows up here, ready to play offline.") {
                Button({ app.tab = "download" }) { Text("Download something") }
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (grid) settings.columns.coerceIn(1, 4) else 1), modifier = Modifier.fillMaxSize().testTag("library"),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), placeholder = { Text("Search your library") }, singleLine = true,
                        shape = MaterialTheme.shapes.large, leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Filled.Clear, "Clear search") } },
                    )
                    Choices(listOf("all" to "All", VIDEO to "Video", AUDIO to "Audio", "starred" to "Starred", "unwatched" to "Unwatched") + sites.map { "site:$it" to it }, filter, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { filter = it }
                }
            }
            if (settings.showContinue && unfinished.isNotEmpty() && query.isEmpty() && filter == "all" && !selecting) item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.padding(bottom = 12.dp)) {
                    Text("Continue", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(unfinished, key = { it.id }) { i ->
                            Column(Modifier.width(180.dp).clip(MaterialTheme.shapes.medium).clickable { app.play(ctx, listOf(i), i) }) {
                                Thumb(i, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                                Text(i.title, Modifier.padding(4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Empty(Icons.Filled.Search, "Nothing found", "Try another word or filter.") }
            itemsIndexed(shown, key = { _, i -> i.id }) { index, i ->
                if (grid) GridCard(i, i.id in app.selection, selecting, index % settings.columns.coerceIn(1, 4), settings.columns.coerceIn(1, 4), app, { open(i) }, { toggle(i) })
                else ItemRow(i, i.id in app.selection, selecting, onClick = { open(i) }, onLong = { toggle(i) }) { ItemMenu(i, app) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridCard(item: Item, selected: Boolean, selecting: Boolean, column: Int, columns: Int, app: AppState, onClick: () -> Unit, onLong: () -> Unit) = Column(
    Modifier.padding(start = if (column == 0) 16.dp else 6.dp, end = if (column == columns - 1) 16.dp else 6.dp, bottom = 12.dp).clip(MaterialTheme.shapes.medium)
        .background(if (selected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLong),
) {
    Thumb(item, Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier))
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f).padding(start = 4.dp, top = 6.dp)) {
            Text(item.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(listOf(item.uploader, item.label).filter { it.isNotEmpty() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!selecting) ItemMenu(item, app) else Checkbox(selected, { onClick() })
    }
}

@Composable
fun SelectionBar(app: AppState, shown: List<Item>) {
    val ctx = LocalContext.current
    val ids = app.selection
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ app.selection = emptySet() }) { Icon(Icons.Filled.Close, "Stop selecting") }
        Text("${ids.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        IconButton({ app.selection = shown.map { it.id }.toSet() }) { Icon(Icons.Filled.CheckCircle, "Select all") }
        IconButton({ app.pickPlaylistFor = ids }) { Icon(Ico.PlaylistAdd, "Add to playlist") }
        IconButton({
            val star = !Store.library.value.filter { it.id in ids }.all { it.starred }
            Store.editItems(ids) { it.copy(starred = star) }
            app.selection = emptySet()
        }) { Icon(Icons.Filled.Star, "Star") }
        IconButton({ app.guard { MediaFiles.share(ctx, Store.library.value.filter { it.id in ids }) } }) { Icon(Icons.Filled.Share, "Share") }
        IconButton({ app.deleting = ids }) { Icon(Icons.Filled.Delete, "Delete") }
    }
}
