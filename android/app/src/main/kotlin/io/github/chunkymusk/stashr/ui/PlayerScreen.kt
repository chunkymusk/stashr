package io.github.chunkymusk.stashr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import io.github.chunkymusk.stashr.*
import kotlinx.coroutines.delay

@Composable
fun rememberPosition(now: Now): State<Pair<Long, Long>> {
    val out = remember { mutableStateOf(0L to 0L) }
    LaunchedEffect(now.id, now.playing, now.ended) {
        while (true) {
            PlayerHub.controller.value?.let { out.value = it.currentPosition.coerceAtLeast(0) to it.duration.coerceAtLeast(0) }
            delay(if (now.playing) 250 else 500)
        }
    }
    return out
}

@Composable
fun MiniPlayer(app: AppState, now: Now) {
    val library by Store.library.flow.collectAsState()
    val item = library.find { it.id == now.id } ?: return
    val position by rememberPosition(now)
    Column(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest).clickable(onClickLabel = "Open player") { app.playerOpen = true }.testTag("mini")) {
        LinearProgressIndicator({ if (position.second > 0) position.first.toFloat() / position.second else 0f }, Modifier.fillMaxWidth().height(2.dp), gapSize = 0.dp, drawStopIndicator = {})
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Picture(item.thumb, item.type, (if (now.showsVideo) Modifier.width(72.dp).aspectRatio(16f / 9f) else Modifier.size(46.dp)).clip(MaterialTheme.shapes.small))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (item.uploader.isNotEmpty()) Text(item.uploader, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton({ PlayerHub.toggle() }) { Icon(if (now.playing) Ico.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play") }
            if (now.hasNext) IconButton({ PlayerHub.controller.value?.seekToNextMediaItem() }) { Icon(Ico.Next, "Next") }
            IconButton({ PlayerHub.stop() }) { Icon(Icons.Filled.Close, "Close player") }
        }
    }
}

@Composable
fun VideoSurface(modifier: Modifier = Modifier) {
    val controller by PlayerHub.controller.collectAsState()
    val now by PlayerHub.now.collectAsState()
    AndroidView(
        factory = { PlayerView(it).apply { useController = false; setShutterBackgroundColor(android.graphics.Color.BLACK) } },
        update = { it.player = controller; it.keepScreenOn = now.playing },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

@Composable
fun PlayerScreen(app: AppState, now: Now) {
    val library by Store.library.flow.collectAsState()
    val item = library.find { it.id == now.id }
    val video = item?.type != AUDIO && !now.cover
    if (item == null) return Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        IconButton({ app.playerOpen = false }) { Icon(Icons.Filled.KeyboardArrowDown, "Close player", tint = Color.White) }
        CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
    if (app.fullscreen && video) return Box(Modifier.fillMaxSize().background(Color.Black)) { VideoArea(app, now, item, Modifier.fillMaxSize()) }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().testTag("player")) {
        val wide = maxWidth > 700.dp && maxWidth > maxHeight
        val height = maxHeight
        if (wide) Row {
            Column(Modifier.weight(1.4f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Media(app, now, item, video, Modifier.fillMaxWidth().weight(1f))
                Controls(app, now, item)
            }
            Column(Modifier.weight(1f)) { QueuePart(now) }
        } else Column {
            // Tall videos get most of the screen, but the controls always stay visible.
            val shape = Modifier.fillMaxWidth().aspectRatio(if (video) now.aspect.coerceIn(0.8f, 2.4f) else 1.12f).heightIn(max = height * 0.52f)
            Media(app, now, item, video, shape)
            Controls(app, now, item)
            QueuePart(now)
        }
    }
}

@Composable
private fun QueuePart(now: Now) {
    if (now.queue.size < 2) return
    Text("Queue", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
    QueueList(now, Modifier.fillMaxWidth())
}

@Composable
private fun Media(app: AppState, now: Now, item: Item, video: Boolean, modifier: Modifier) {
    if (video) VideoArea(app, now, item, modifier.background(Color.Black))
    else Box(modifier) {
        Picture(item.thumb, AUDIO, Modifier.align(Alignment.Center).fillMaxHeight(.88f).aspectRatio(1f).clip(MaterialTheme.shapes.large))
        IconButton({ app.playerOpen = false }, Modifier.padding(4.dp)) { Icon(Icons.Filled.KeyboardArrowDown, "Close player") }
    }
}

@Composable
private fun VideoArea(app: AppState, now: Now, item: Item, modifier: Modifier) {
    val ctx = LocalContext.current
    val skip = Store.settings.collectAsStateNow().skipSeconds
    var shown by remember { mutableStateOf(true) }
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shown, now.playing, now.id) { if (shown && now.playing) { delay(3500); shown = false } }
    LaunchedEffect(hint) { if (hint != null) { delay(700); hint = null } }
    Box(modifier) {
        VideoSurface(Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().pointerInput(skip) {
            detectTapGestures(
                onTap = { shown = !shown },
                onDoubleTap = { p ->
                    val back = p.x < size.width / 2
                    PlayerHub.skip(if (back) -skip else skip)
                    hint = if (back) "−$skip s" else "+$skip s"
                },
            )
        })
        hint?.let { Badge(it, Modifier.align(if (it.startsWith("+")) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 40.dp).scale(1.6f)) }
        if (now.buffering) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
        if (shown) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .35f)).then(if (app.fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ if (app.fullscreen) app.fullscreen = false else app.playerOpen = false }) { Icon(Icons.Filled.KeyboardArrowDown, if (app.fullscreen) "Leave full screen" else "Close player", tint = Color.White) }
                Text(if (app.fullscreen) item.title else "", Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (now.hasText) IconButton({ PlayerHub.captions(!now.textOn) }) { Icon(Ico.Captions, if (now.textOn) "Turn captions off" else "Turn captions on", tint = if (now.textOn) MaterialTheme.colorScheme.primary else Color.White) }
                IconButton({ (ctx as? MainActivity)?.enterPip() }) { Icon(Ico.Pip, "Small window", tint = Color.White) }
                IconButton({ app.fullscreen = !app.fullscreen }) { Icon(Ico.Fullscreen, if (app.fullscreen) "Leave full screen" else "Full screen", tint = Color.White) }
            }
            if (app.fullscreen) Column(Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = .45f)).windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Seek(now)
                    Transport(now)
                }
            }
        }
    }
}

@Composable
private fun Seek(now: Now) {
    val position by rememberPosition(now)
    var drag by remember { mutableStateOf<Float?>(null) }
    val length = position.second.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(clock((drag?.let { (it * length).toLong() } ?: position.first) / 1000.0), fontSize = 12.sp, modifier = Modifier.widthIn(min = 40.dp).testTag("position"))
        Slider(
            drag ?: (position.first.toFloat() / length).coerceIn(0f, 1f), { drag = it }, Modifier.weight(1f).padding(horizontal = 8.dp),
            onValueChangeFinished = { drag?.let { PlayerHub.controller.value?.seekTo((it * length).toLong()) }; drag = null },
        )
        Text(clock(position.second / 1000.0), fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 40.dp))
    }
}

@Composable
private fun Transport(now: Now) {
    val skip = Store.settings.collectAsStateNow().skipSeconds
    val c = PlayerHub.controller.collectAsState().value
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton({ c?.seekToPrevious() }) { Icon(Ico.Previous, "Previous") }
        IconButton({ PlayerHub.skip(-skip) }) { SkipIcon(skip, false) }
        PlayButton(now, 60)
        IconButton({ PlayerHub.skip(skip) }) { SkipIcon(skip, true) }
        IconButton({ c?.seekToNextMediaItem() }, enabled = now.hasNext) { Icon(Ico.Next, "Next") }
    }
}

@Composable
private fun PlayButton(now: Now, size: Int) = FilledIconButton({ PlayerHub.toggle() }, Modifier.size(size.dp).testTag("toggle")) {
    Icon(if (now.playing) Ico.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play", Modifier.size((size / 2 + 2).dp))
}

@Composable
private fun SkipIcon(seconds: Int, forward: Boolean) = Box(contentAlignment = Alignment.Center) {
    Icon(Ico.Back, if (forward) "Forward $seconds seconds" else "Back $seconds seconds", Modifier.size(32.dp).scale(if (forward) -1f else 1f, 1f))
    Text("$seconds", fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
}

@Composable
private fun Controls(app: AppState, now: Now, item: Item) {
    val c = PlayerHub.controller.collectAsState().value
    var speeds by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (item.uploader.isNotEmpty()) Text(item.uploader, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ItemMenu(item, app)
        }
        val on = MaterialTheme.colorScheme.primary
        val off = MaterialTheme.colorScheme.onSurfaceVariant
        val song = !now.showsVideo
        val shuffle = @Composable { IconButton({ PlayerHub.shuffle(!now.shuffle) }) { Icon(Ico.Shuffle, if (now.shuffle) "Turn shuffle off" else "Shuffle", tint = if (now.shuffle) on else off) } }
        val repeat = @Composable {
            IconButton({
                c?.repeatMode = when (now.repeat) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Ico.Repeat, when (now.repeat) { Player.REPEAT_MODE_ONE -> "Repeating one"; Player.REPEAT_MODE_ALL -> "Repeating all"; else -> "Repeat" }, tint = if (now.repeat != Player.REPEAT_MODE_OFF) on else off)
                    if (now.repeat == Player.REPEAT_MODE_ONE) Text("1", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = on)
                }
            }
        }
        Seek(now)
        // Songs get the buttons people know from music apps; videos get the skip buttons.
        if (song) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            shuffle()
            IconButton({ c?.seekToPrevious() }) { Icon(Ico.Previous, "Previous", Modifier.size(30.dp)) }
            PlayButton(now, 68)
            IconButton({ c?.seekToNextMediaItem() }, enabled = now.hasNext) { Icon(Ico.Next, "Next", Modifier.size(30.dp)) }
            repeat()
        } else Transport(now)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            if (!song) {
                shuffle()
                repeat()
            }
            Box {
                TextButton({ speeds = true }) { Text("${now.speed}×".replace(".0×", "×"), color = if (now.speed == 1f) off else on) }
                DropdownMenu(speeds, { speeds = false }) {
                    listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                        DropdownMenuItem({ Text("$s×".replace(".0×", "×")) }, { speeds = false; c?.setPlaybackSpeed(s) }, leadingIcon = { if (s == now.speed) Icon(Icons.Filled.Check, null) })
                    }
                }
            }
            if (item.music && item.type == VIDEO) IconButton({ PlayerHub.showCover(!now.cover) }, Modifier.testTag("cover")) { Icon(if (now.cover) Ico.Fullscreen else Ico.Music, if (now.cover) "Show video" else "Show cover", tint = off) }
            IconButton({ app.pickPlaylistFor = setOf(item.id) }) { Icon(Ico.PlaylistAdd, "Add to playlist", tint = off) }
            IconButton({ Store.editItem(item.id) { it.copy(starred = !it.starred) } }) { Icon(if (item.starred) Icons.Filled.Star else Ico.StarOutline, if (item.starred) "Remove star" else "Star", tint = if (item.starred) Color(0xFFFBBF24) else off) }
        }
    }
}

@Composable
private fun JsonFile<Settings>.collectAsStateNow(): Settings = flow.collectAsState().value
