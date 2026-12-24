package io.github.chunkymusk.stashr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

data class Entry(val url: String, val title: String, val uploader: String, val duration: Double, val thumb: String)

/** What a link turned out to be: one video, or a list of them. */
data class Lookup(
    val url: String,
    val title: String,
    val uploader: String = "",
    val duration: Double = 0.0,
    val thumb: String = "",
    val isLive: Boolean = false,
    val hasVideo: Boolean = true,
    val maxHeight: Int = 0,
    val sizes: Map<String, Long> = emptyMap(),
    val entries: List<Entry> = emptyList(),
) {
    val isList get() = entries.isNotEmpty()
}

/** Reading yt-dlp's answers and choosing formats. Pure code, so it can be tested without a phone. */
object Formats {
    /** best is "Max graphics", 1080 "Default", 720 "Fast". */
    val QUALITIES = listOf("best", "1080", "720")

    /** "Max graphics · 4K", with what a video really has when that is less. */
    fun qualityLabel(quality: String, max: Int = 0): String {
        val wanted = quality.toIntOrNull()
        val name = when (quality) { "best" -> "Max graphics"; "1080" -> "Default"; else -> "Fast" }
        val h = if (max <= 0) wanted ?: 0 else minOf(wanted ?: MAX_HEIGHT, max)
        return if (h <= 0) name else "$name · " + if (h >= 2000) "4K" else "${h}p"
    }
    val AUDIO_FORMATS = listOf("mp3", "m4a", "opus", "flac")
    const val MAX_HEIGHT = 2160 // Max graphics stops at 4K
    private val json = Json { ignoreUnknownKeys = true }

    fun videoSpec(quality: String): String {
        val q = quality.toIntOrNull() ?: MAX_HEIGHT
        // Tall videos (Shorts, TikTok) are 1080 wide and 1920 high: "1080p" is about the short side.
        val fit = listOf("[aspect_ratio>=1][height<=$q]", "[aspect_ratio<1][width<=$q]", "[height<=$q]")
        return (fit.map { "bv*$it+ba" } + fit.map { "b$it" } + listOf("bv*+ba", "b")).joinToString("/")
    }

    /** "Compatible" prefers H.264, which every phone can play; "efficient" keeps the smaller AV1/VP9. */
    fun videoSort(codec: String): String = if (codec == "efficient") "res,acodec:m4a" else "res,vcodec:h264,acodec:m4a"

    fun audioSpec(format: String): String = when (format) {
        "m4a" -> "ba[ext=m4a]/ba/b"
        "opus" -> "ba[acodec=opus]/ba/b"
        else -> "ba/b"
    }

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.num(key: String): Double = (this[key] as? JsonPrimitive)?.doubleOrNull ?: 0.0
    private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun thumbOf(e: JsonObject): String {
        e.str("thumbnail").takeIf { it.isNotEmpty() }?.let { return it }
        val list = e.objects("thumbnails").filter { it.str("url").isNotEmpty() }
        val sized = list.filter { it.num("width") > 0 }
        return (sized.minByOrNull { kotlin.math.abs(it.num("width") - 480) } ?: list.lastOrNull())?.str("url").orEmpty()
    }

    private fun uploaderOf(e: JsonObject) = e.str("uploader").ifEmpty { e.str("channel") }.ifEmpty { e.str("creator") }

    fun parse(text: String, sourceUrl: String, settings: Settings): Lookup {
        val info = json.parseToJsonElement(text).jsonObject
        if (info.str("_type") == "playlist" || info["entries"] is JsonArray) {
            val entries = info.objects("entries").map { e ->
                Entry(
                    url = e.str("webpage_url").ifEmpty { e.str("url") }.ifEmpty { e.str("original_url") },
                    title = e.str("title").ifEmpty { e.str("id") }.ifEmpty { "Untitled" },
                    uploader = uploaderOf(e).ifEmpty { uploaderOf(info) },
                    duration = e.num("duration"),
                    thumb = thumbOf(e),
                )
            }.filter { it.url.startsWith("http", ignoreCase = true) }
            return Lookup(
                url = info.str("webpage_url").ifEmpty { sourceUrl },
                title = info.str("title").ifEmpty { "Playlist" },
                uploader = uploaderOf(info),
                thumb = thumbOf(info).ifEmpty { entries.firstOrNull()?.thumb.orEmpty() },
                entries = entries,
            )
        }
        val formats = info.objects("formats")
        val heights = formats.filter(::hasVideo).map { shortSide(it).toInt() }.filter { it > 0 }
        val max = heights.maxOrNull() ?: shortSide(info).toInt()
        return Lookup(
            url = info.str("webpage_url").ifEmpty { sourceUrl },
            title = info.str("title").ifEmpty { "Untitled" },
            uploader = uploaderOf(info),
            duration = info.num("duration"),
            thumb = thumbOf(info),
            isLive = (info["is_live"] as? JsonPrimitive)?.booleanOrNull == true,
            hasVideo = max > 0 || formats.isEmpty() || formats.any(::hasVideo),
            maxHeight = max,
            sizes = sizes(formats, info.num("duration"), settings),
        )
    }

    /** The number people mean by "1080p": the short side of the picture. */
    private fun shortSide(f: JsonObject): Double = f.num("width").let { w -> if (w > 0) minOf(w, f.num("height")) else f.num("height") }

    private fun hasVideo(f: JsonObject) = f.str("vcodec") != "none"
    private fun hasAudio(f: JsonObject) = f.str("acodec") != "none"

    private fun sizeOf(f: JsonObject?, duration: Double): Long {
        if (f == null) return 0
        val known = f.num("filesize").takeIf { it > 0 } ?: f.num("filesize_approx")
        return (if (known > 0) known else f.num("tbr") * 1000 * duration / 8).toLong()
    }

    /** Sizes for every choice, worked out from the format list the way yt-dlp will pick (its list goes worst to best). */
    private fun sizes(formats: List<JsonObject>, duration: Double, settings: Settings): Map<String, Long> {
        val out = mutableMapOf<String, Long>()
        val videos = formats.filter { hasVideo(it) && it.num("height") > 0 }
        val audios = formats.filter { hasAudio(it) && it.str("vcodec") == "none" }
        val m4a = audios.lastOrNull { it.str("ext") == "m4a" } ?: audios.lastOrNull()
        for (key in QUALITIES) {
            val limit = key.toIntOrNull() ?: MAX_HEIGHT
            val fitting = videos.filter { shortSide(it) <= limit }
            val top = fitting.maxOfOrNull { shortSide(it) } ?: continue
            val atTop = fitting.filter { shortSide(it) == top }
            val pick = atTop.lastOrNull { settings.codec != "efficient" && it.str("vcodec").startsWith("avc") } ?: atTop.last()
            val bytes = sizeOf(pick, duration) + if (hasAudio(pick)) 0 else sizeOf(m4a, duration)
            if (bytes > 0) out[key] = bytes
        }
        sizeOf(m4a, duration).takeIf { it > 0 }?.let { out["m4a"] = it }
        sizeOf(audios.lastOrNull { it.str("acodec") == "opus" } ?: m4a, duration).takeIf { it > 0 }?.let { out["opus"] = it }
        if (duration > 0) {
            out["mp3"] = (duration * 245_000 / 8).toLong()
            out["flac"] = (duration * 48_000 * 4 * 0.55).toLong()
        }
        return out
    }

    data class Result(val file: String = "", val title: String = "", val uploader: String = "", val duration: Double = 0.0, val height: Int = 0, val pageUrl: String = "", val categories: List<String> = emptyList())

    fun parseResult(line: String): Result {
        val o = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return Result()
        return Result(o.str("filepath"), o.str("title"), uploaderOf(o), o.num("duration"), shortSide(o).toInt(), o.str("webpage_url"), (o["categories"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
    }

    /** Every link in a text, each one once. */
    fun allUrls(text: String?): List<String> =
        Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE).findAll(text.orEmpty()).map { it.value.trimEnd('.', ',', ')', ']', '!', ';') }.distinct().toList()

    /** Pulls the first link out of shared text such as "Look at this! https://…". */
    fun firstUrl(text: String?): String? =
        Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE).find(text.orEmpty())?.value?.trimEnd('.', ',', ')', ']', '!', ';')
}

/** Adds up progress over the video and audio parts, so the bar goes from 0 to 100 once. */
class ProgressMeter {
    private var plan = mapOf<String, Long>()
    private var part = ""
    private var partTotal = 0L
    private var before = 0L
    var done = 0L; private set
    var total = 0L; private set
    var speed = 0.0; private set
    var eta = -1L; private set
    val finished get() = total in 1..done

    /** "137=1000|140=200|137+140=1200" */
    fun plan(line: String) {
        val pairs = line.split('|').mapNotNull {
            val id = it.substringBefore('=')
            val size = it.substringAfter('=').toDoubleOrNull()?.toLong() ?: 0
            if (id == "NA" || id.isEmpty()) null else id to size
        }
        val split = pairs.dropLast(1)
        plan = (split.ifEmpty { pairs }).toMap()
        total = if (plan.values.all { it > 0 }) plan.values.sum() else 0
    }

    /** "downloaded|total|estimate|speed|eta|formatId" */
    fun update(line: String) {
        val f = line.split('|')
        if (f.size < 6) return
        fun n(i: Int) = f[i].toDoubleOrNull() ?: 0.0
        if (f[5] != part) {
            if (part.isNotEmpty()) before += partTotal
            part = f[5]
            partTotal = 0
        }
        val now = n(0).toLong()
        partTotal = maxOf(n(1).toLong(), n(2).toLong().takeIf { n(1) <= 0 } ?: 0, now)
        done = maxOf(done, before + now)
        val rest = plan.filterKeys { it != part }.values.sum()
        total = maxOf(before + partTotal, if (before > 0) 0 else partTotal + rest, done)
        speed = n(3)
        eta = if (speed > 0) ((total - done) / speed).toLong() else n(4).toLong().takeIf { it > 0 } ?: -1
    }
}
