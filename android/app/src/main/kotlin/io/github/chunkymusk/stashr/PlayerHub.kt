package io.github.chunkymusk.stashr

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.flow.MutableStateFlow

data class Now(
    val id: String? = null,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val queue: List<String> = emptyList(),
    val index: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val speed: Float = 1f,
    val hasNext: Boolean = false,
    val hasText: Boolean = false,
    val textOn: Boolean = false,
    val aspect: Float = 16f / 9f,
    val ended: Boolean = false,
    /** A music video that shows its cover instead of the picture. */
    val cover: Boolean = false,
) {
    val showsVideo get() = Store.item(id)?.type == VIDEO && !cover
}

/** The screens' handle on the playback service. Main thread only. */
object PlayerHub {
    val now = MutableStateFlow(Now())
    val controller = MutableStateFlow<MediaController?>(null)
    val error = MutableStateFlow<String?>(null)
    private var shuffled = false
    private var base = listOf<String>() // the order without shuffle
    private var added = listOf<String>() // put in the queue by hand, these play first
    private var covers = false
    private var connecting = false
    private val waiting = mutableListOf<(MediaController) -> Unit>()

    fun with(ctx: Context, action: (MediaController) -> Unit) {
        controller.value?.takeIf { it.isConnected }?.let { return action(it) }
        waiting += action
        if (connecting) return
        connecting = true
        val app = ctx.applicationContext
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(c: MediaController) {
                    controller.value = null
                    now.value = Now()
                }
            }).buildAsync()
        future.addListener({
            connecting = false
            val c = runCatching { future.get() }.getOrNull()
            if (c == null) {
                waiting.clear()
                error.value = "The player couldn’t start. Try again."
                return@addListener
            }
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = read(c)
                override fun onPlayerError(e: PlaybackException) {
                    val gone = c.currentMediaItem?.let { m -> Store.item(m.mediaId)?.let { !MediaFiles.exists(app, it.uri) } } ?: false
                    error.value = if (gone) "This file is no longer on your phone." else "Your phone couldn’t play this file (${e.errorCodeName}). Try downloading it with “Compatible” video in Settings."
                }
            })
            controller.value = c
            read(c)
            waiting.toList().also { waiting.clear() }.forEach { it(c) }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun read(c: MediaController) {
        val size = c.videoSize
        val id = c.currentMediaItem?.mediaId
        if (id in added) added = added - id!!
        val cover = covers && Store.item(id)?.let { it.isSong && it.type == VIDEO } == true
        // Nobody sees the picture then, so the phone doesn't have to work for it.
        if (cover != (C.TRACK_TYPE_VIDEO in c.trackSelectionParameters.disabledTrackTypes))
            c.trackSelectionParameters = c.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, cover).build()
        now.value = Now(
            id = id,
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            queue = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId },
            index = c.currentMediaItemIndex,
            shuffle = shuffled,
            repeat = c.repeatMode,
            speed = c.playbackParameters.speed,
            hasNext = c.hasNextMediaItem(),
            hasText = c.currentTracks.containsType(C.TRACK_TYPE_TEXT),
            textOn = c.currentTracks.isTypeSelected(C.TRACK_TYPE_TEXT),
            aspect = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f,
            ended = c.playbackState == Player.STATE_ENDED,
            cover = cover,
        )
    }

    fun play(ctx: Context, items: List<Item>, start: Item? = null, shuffle: Boolean = false, cover: Boolean = false) {
        if (items.isEmpty()) return
        val first = start ?: if (shuffle) items.random() else items[0]
        with(ctx) { c ->
            covers = cover
            shuffled = shuffle
            base = items.map { it.id }
            // What was queued by hand stays next, also when another list starts.
            val queued = added.filter { it != first.id }.mapNotNull(Store::item)
            val rest = items.filter { i -> queued.none { it.id == i.id } }
            val order = Order.start(rest, first, queued, shuffle)
            c.shuffleModeEnabled = false
            c.setMediaItems(order.map(PlaybackService::mediaItem), order.indexOf(first), if (cover && first.isShortSong) 0 else PlaybackService.startPosition(first.id))
            c.prepare()
            c.play()
        }
    }

    fun playNext(ctx: Context, items: List<Item>) = queue(ctx, items, true)

    /** Plays after the current one and whatever was queued before. */
    fun addToQueue(ctx: Context, items: List<Item>) = queue(ctx, items, false)

    private fun queue(ctx: Context, items: List<Item>, first: Boolean) = with(ctx) { c ->
        val current = c.currentMediaItem?.mediaId ?: return@with play(ctx, items, cover = items.all { it.isSong })
        val ids = items.map { it.id }.filter { it != current }
        added = if (first) ids + (added - ids.toSet()) else (added - ids.toSet()) + ids
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId in added) c.removeMediaItem(i)
        c.addMediaItems(c.currentMediaItemIndex + 1, added.mapNotNull(Store::item).map(PlaybackService::mediaItem))
        read(c)
    }

    /** Shuffles what comes next. The song that plays isn't interrupted. */
    fun shuffle(on: Boolean) = controller.value?.let { c ->
        val current = Store.item(c.currentMediaItem?.mediaId) ?: return@let
        shuffled = on
        val all = (base + List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId }).distinct().filter { it !in added }.mapNotNull(Store::item)
        val order = Order.start(all, current, added.mapNotNull(Store::item), on)
        val at = order.indexOf(current)
        c.removeMediaItems(0, c.currentMediaItemIndex)
        c.removeMediaItems(1, c.mediaItemCount)
        c.addMediaItems(order.drop(at + 1).map(PlaybackService::mediaItem))
        c.addMediaItems(0, order.take(at).map(PlaybackService::mediaItem))
        read(c)
    }

    fun move(from: Int, to: Int) = controller.value?.moveMediaItem(from, to)

    fun remove(index: Int) = controller.value?.let { c ->
        val id = c.getMediaItemAt(index).mediaId
        base = base - id
        added = added - id
        c.removeMediaItem(index)
    }

    /** Switches a music video between its cover and its picture. */
    fun showCover(on: Boolean) = controller.value?.let { c ->
        covers = on
        read(c)
    }

    fun toggle() = controller.value?.let { c ->
        when {
            c.playbackState == Player.STATE_ENDED -> { c.seekTo(0); c.play() }
            c.playbackState == Player.STATE_IDLE -> { c.prepare(); c.play() }
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }

    fun skip(seconds: Int) = controller.value?.let { c ->
        val end = c.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        c.seekTo((c.currentPosition + seconds * 1000L).coerceIn(0, end))
    }

    fun captions(on: Boolean) = controller.value?.let { c ->
        c.trackSelectionParameters = c.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !on)
            .setPreferredTextLanguage(if (on) Store.settings.value.subLang.take(2) else null)
            .setSelectUndeterminedTextLanguage(on)
            .build()
    }

    fun stop() = controller.value?.let { c ->
        added = emptyList()
        c.pause()
        c.clearMediaItems()
    }

    /** Deleted items leave the queue too. */
    fun forget(ids: Set<String>) {
        base = base - ids
        added = added - ids
        val c = controller.value ?: return
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId in ids) c.removeMediaItem(i)
    }
}
