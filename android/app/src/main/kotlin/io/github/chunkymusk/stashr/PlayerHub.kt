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
)

/** The screens' handle on the playback service. Main thread only. */
object PlayerHub {
    val now = MutableStateFlow(Now())
    val controller = MutableStateFlow<MediaController?>(null)
    val error = MutableStateFlow<String?>(null)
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
        now.value = Now(
            id = c.currentMediaItem?.mediaId,
            playing = c.isPlaying,
            buffering = c.playbackState == Player.STATE_BUFFERING,
            queue = List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId },
            index = c.currentMediaItemIndex,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            speed = c.playbackParameters.speed,
            hasNext = c.hasNextMediaItem(),
            hasText = c.currentTracks.containsType(C.TRACK_TYPE_TEXT),
            textOn = c.currentTracks.isTypeSelected(C.TRACK_TYPE_TEXT),
            aspect = if (size.width > 0 && size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f,
            ended = c.playbackState == Player.STATE_ENDED,
        )
    }

    fun play(ctx: Context, items: List<Item>, start: Item? = null, shuffle: Boolean = false) {
        if (items.isEmpty()) return
        val first = if (start != null) items.indexOf(start).coerceAtLeast(0) else if (shuffle) items.indices.random() else 0
        with(ctx) { c ->
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(items.map(PlaybackService::mediaItem), first, PlaybackService.startPosition(items[first].id))
            c.prepare()
            c.play()
        }
    }

    fun playNext(ctx: Context, items: List<Item>) = with(ctx) { c ->
        if (c.mediaItemCount == 0) play(ctx, items)
        else c.addMediaItems(c.currentMediaItemIndex + 1, items.map(PlaybackService::mediaItem))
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
        c.pause()
        c.clearMediaItems()
    }

    /** Deleted items leave the queue too. */
    fun forget(ids: Set<String>) {
        val c = controller.value ?: return
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId in ids) c.removeMediaItem(i)
    }
}
