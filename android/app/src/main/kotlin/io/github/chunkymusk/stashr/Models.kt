package io.github.chunkymusk.stashr

import kotlinx.serialization.Serializable

/** Something in the library. Its id is the id of the download that made it. */
@Serializable
data class Item(
    val id: String,
    val title: String,
    val uploader: String = "",
    val pageUrl: String = "",
    val uri: String,
    val type: String = VIDEO,
    val label: String = "",
    val size: Long = 0,
    val duration: Double = 0.0,
    val thumb: String = "",
    val addedAt: Long = 0,
    val position: Long = 0,
    val lastPlayed: Long = 0,
    val watched: Boolean = false,
    val starred: Boolean = false,
    val music: Boolean = false,
) {
    val isSong get() = type == AUDIO || music

    /** Songs start from the beginning; long mixes and podcasts keep their place. */
    val isShortSong get() = isSong && duration > 0 && duration < 900
}

const val VIDEO = "video"
const val AUDIO = "audio"

/** Auto-fill rule of a playlist. where: any | channel | title, type: any | video | audio */
@Serializable
data class Rule(
    val enabled: Boolean = false,
    val music: Boolean = false, // all music, by itself
    val words: List<String> = emptyList(),
    val where: String = "any",
    val type: String = "any",
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val color: String = "",
    val rule: Rule = Rule(),
    val itemIds: List<String> = emptyList(),
    val createdAt: Long = 0,
)

@Serializable
enum class Status { QUEUED, RUNNING, PAUSED, FAILED, DONE }

@Serializable
data class Job(
    val id: String,
    val url: String,
    val title: String,
    val uploader: String = "",
    val thumb: String = "",
    val type: String = VIDEO,
    val quality: String = "1080",
    val audioFormat: String = "mp3",
    val playlistIds: List<String> = emptyList(),
    val status: Status = Status.QUEUED,
    val error: String = "",
    val addedAt: Long = 0,
)

@Serializable
data class Settings(
    // Look
    val theme: String = "system", // system | light | dark
    val palette: String = "stashr",
    val accent: String = "#10b981",
    val corners: String = "rounded", // sharp | rounded | soft
    val textScale: Int = 100,
    val startTab: String = "download", // download | library | music | playlists
    val libraryView: String = "grid", // grid | list
    val columns: Int = 2,
    val showContinue: Boolean = true,
    val sort: String = "newest",

    // Downloads
    val type: String = VIDEO,
    val quality: String = "1080",
    val codec: String = "compatible", // compatible (H.264) | efficient (AV1/VP9)
    val audioFormat: String = "mp3",
    val autoMusic: Boolean = true,
    val audioCover: Boolean = true,
    val saveTo: String = "downloads", // downloads | media
    val parallel: Int = 2,
    val wifiOnly: Boolean = false,
    val rateLimit: String = "",
    val subtitles: Boolean = false,
    val subLang: String = "en",
    val sponsorblock: Boolean = false,
    val notifyDone: Boolean = true,

    // Player
    val resume: Boolean = true,
    val autoplayNext: Boolean = false,
    val skipSeconds: Int = 10,
    val backgroundVideo: Boolean = false,
    val pip: Boolean = true,

    // Updates
    val checkUpdates: Boolean = true,
    val lastEngineCheck: Long = 0,
    val engineVersion: String = "",
)
