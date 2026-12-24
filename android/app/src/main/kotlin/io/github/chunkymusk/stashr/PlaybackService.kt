package io.github.chunkymusk.stashr

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Plays the library. Being a service, it keeps going with the screen off and shows media controls. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = remember(player)

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (old.mediaItemIndex != new.mediaItemIndex) {
                    val finished = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                    old.mediaItem?.mediaId?.let { id -> save(id, old.positionMs, finished) }
                }
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    startPosition(item?.mediaId).takeIf { it > 0 }?.let { player.seekTo(it) }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) player.currentMediaItem?.let { save(it.mediaId, 0, true) }
            }
        })
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_PLAYER), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(object : MediaSession.Callback {
            // File addresses are dropped on the way here, so they are filled in again from the library.
            override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> =
                Futures.immediateFuture(items.mapNotNull { Store.item(it.mediaId)?.let(::mediaItem) }.toMutableList())
        }).build()
        scope.launch {
            while (true) {
                delay(5000)
                if (player.isPlaying) remember(player)
            }
        }
    }

    private fun remember(player: Player) {
        if (player.playbackState == Player.STATE_ENDED) return
        player.currentMediaItem?.let { save(it.mediaId, player.currentPosition, false) }
    }

    private fun save(id: String, position: Long, finished: Boolean) {
        Store.editItem(id) {
            val length = (it.duration * 1000).toLong()
            val atEnd = finished || (length > 30_000 && position > length * 95 / 100)
            it.copy(position = if (atEnd || (it.isShortSong && it.type == AUDIO)) 0 else position, watched = it.watched || atEnd, lastPlayed = System.currentTimeMillis())
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    companion object {
        fun startPosition(id: String?): Long {
            val item = Store.item(id) ?: return 0
            return if (Store.settings.value.resume && !(item.isShortSong && item.type == AUDIO) && item.position > 5000) item.position else 0
        }

        fun mediaItem(item: Item): MediaItem = MediaItem.Builder()
            .setMediaId(item.id)
            .setUri(item.uri)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(item.title).setArtist(item.uploader)
                    .setArtworkUri(item.thumb.takeIf { it.isNotEmpty() }?.let { if (it.startsWith("/")) Uri.fromFile(File(it)) else Uri.parse(it) })
                    .build()
            ).build()
    }
}
