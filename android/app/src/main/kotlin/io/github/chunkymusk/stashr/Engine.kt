package io.github.chunkymusk.stashr

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Runs yt-dlp and FFmpeg, which are unpacked from the app itself. */
object Engine {
    private lateinit var ctx: Context
    private val setup = Mutex()
    private val gate = Mutex() // held while yt-dlp is being replaced
    private val busy = AtomicInteger(0)
    private var ready = false
    val version = MutableStateFlow("")

    private const val DAY = 24 * 60 * 60 * 1000L
    private const val INFO_TTL = 60 * 60 * 1000L
    private const val ALT_CLIENTS = "youtube:player_client=default,tv,web_safari,mweb"
    private const val PROGRESS = "STASHR|"
    private const val PLAN = "STASHR_PLAN|"
    private const val META = "STASHR_META|"

    fun attach(context: Context) {
        ctx = context.applicationContext
    }

    suspend fun prepare() = setup.withLock {
        if (ready) return@withLock
        withContext(Dispatchers.IO) {
            try {
                YoutubeDL.init(ctx)
                FFmpeg.init(ctx)
            } catch (e: YoutubeDLException) {
                throw EngineException(Kind.RETRY, "The download engine couldn’t start. Restart Stashr, or free some storage and try again.")
            }
            version.value = Store.settings.value.engineVersion
        }
        ready = true
    }

    private const val RELEASES = "https://github.com/yt-dlp/yt-dlp/releases"

    private fun open(url: String, follow: Boolean = true) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = follow
        setRequestProperty("User-Agent", "Stashr")
    }

    private fun <T> HttpURLConnection.use(read: (HttpURLConnection) -> T): T = try { read(this) } finally { disconnect() }

    /**
     * Replaces yt-dlp with the newest official release, after checking it against the published checksum.
     * Uses plain download links, because GitHub's API allows few requests from a shared mobile address.
     */
    private fun fetchNewest() {
        val tag = open("$RELEASES/latest", follow = false).use { it.getHeaderField("Location").orEmpty().substringAfter("/tag/", "") }
        if (!Regex("[0-9.]+").matches(tag)) throw EngineException(Kind.NETWORK, "Couldn’t reach the download engine’s website.")
        val target = File(ctx.noBackupFilesDir, "${YoutubeDL.baseName}/${YoutubeDL.ytdlpDirName}/${YoutubeDL.ytdlpBin}")
        if (tag == Store.settings.value.engineVersion && target.exists()) return
        val sums = open("$RELEASES/download/$tag/SHA2-256SUMS").use { it.inputStream.bufferedReader().readText() }
        val expected = Regex("^([0-9a-f]{64}) [ *]yt-dlp$", RegexOption.MULTILINE).find(sums)?.groupValues?.get(1)
            ?: throw EngineException(Kind.RETRY, "The new engine has no checksum, so it was not installed.")
        val fresh = File(target.path + ".new")
        val hash = MessageDigest.getInstance("SHA-256")
        open("$RELEASES/download/$tag/yt-dlp").use { c ->
            DigestInputStream(c.inputStream, hash).use { input -> fresh.outputStream().use { input.copyTo(it) } }
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != expected) {
            fresh.delete()
            throw EngineException(Kind.RETRY, "The new engine failed its integrity check, so it was not installed.")
        }
        if (!fresh.renameTo(target)) throw EngineException(Kind.SPACE, "The new engine couldn’t be saved.")
        Store.settings.update { it.copy(engineVersion = tag) }
    }

    /** Fetches the newest yt-dlp. Returns false when a download is using the current one. */
    suspend fun update(): Boolean {
        prepare()
        return gate.withLock {
            if (busy.get() > 0) return@withLock false
            withContext(Dispatchers.IO) { fetchNewest() }
            version.value = Store.settings.value.engineVersion
            Store.settings.update { it.copy(lastEngineCheck = System.currentTimeMillis()) }
            true
        }
    }

    /** Sites change often, so yt-dlp is refreshed once a day, before it is needed. */
    suspend fun refreshIfOld() {
        if (System.currentTimeMillis() - Store.settings.value.lastEngineCheck > DAY) runCatching { update() }
    }

    private suspend fun execute(request: YoutubeDLRequest, onLine: ((String) -> Unit)? = null): String {
        prepare()
        gate.withLock { busy.incrementAndGet() }
        val id = UUID.randomUUID().toString()
        try {
            return runInterruptible(Dispatchers.IO) {
                YoutubeDL.execute(request, id, false) { _, _, line -> onLine?.invoke(line) }.out
            }
        } catch (e: YoutubeDL.CanceledException) {
            throw CancellationException("stopped")
        } catch (e: YoutubeDLException) {
            val text = e.message.orEmpty()
            throw EngineException(Errors.classify(text), Errors.explain(text))
        } finally {
            YoutubeDL.destroyProcessById(id)
            busy.decrementAndGet()
        }
    }

    private fun base(urls: List<String>) = YoutubeDLRequest(urls).apply {
        addOption("--encoding", "utf-8")
        addOption("--no-colors")
        addOption("--no-playlist")
        addOption("--retries", 10)
        addOption("--extractor-retries", 3)
        addOption("--fragment-retries", 10)
        addOption("--file-access-retries", 10)
        addOption("--socket-timeout", 30)
    }

    private fun infoFile(url: String) = File(ctx.cacheDir, "info/${UUID.nameUUIDFromBytes(url.toByteArray())}.json")

    /** Another address for the same video that some sites still serve without an account. */
    private fun alternateUrl(url: String): String? =
        Regex("^https?://(?:www\\.)?vimeo\\.com/(?:channels/[^/]+/|groups/[^/]+/videos/)?(\\d+)(?:/([0-9a-f]+))?", RegexOption.IGNORE_CASE)
            .find(url)?.let { "https://player.vimeo.com/video/${it.groupValues[1]}" + if (it.groupValues[2].isEmpty()) "" else "?h=${it.groupValues[2]}" }

    suspend fun lookup(url: String): Lookup {
        val other = alternateUrl(url)
        val tries = buildList<suspend () -> Lookup> {
            add { lookupOnce(url, false) }
            add { runCatching { update() }; lookupOnce(url, true) }
            if (other != null) add { lookupOnce(other, false) }
        }
        var last: Exception? = null
        for (attempt in tries) {
            try {
                return attempt()
            } catch (e: EngineException) {
                last = e
                if (e.kind == Kind.NETWORK || e.kind == Kind.RATE_LIMIT || (e.kind == Kind.FATAL && other == null)) break
            }
        }
        throw last!!
    }

    /** Looks up several links, a few at a time. One that fails doesn't hold up the others. */
    suspend fun lookupAll(urls: List<String>, onProgress: (Int) -> Unit): Pair<List<Entry>, List<String>> = coroutineScope {
        val gate = Semaphore(3)
        val done = java.util.concurrent.atomic.AtomicInteger()
        val results = urls.map { url ->
            async {
                gate.withPermit {
                    try {
                        Result.success(lookup(url))
                    } catch (e: EngineException) {
                        Result.failure(e)
                    }
                }.also { onProgress(done.incrementAndGet()) }
            }
        }.awaitAll()
        val entries = results.mapNotNull { it.getOrNull() }.flatMap { f -> if (f.isList) f.entries else listOf(Entry(f.url, f.title, f.uploader, f.duration, f.thumb)) }
        entries.distinctBy { it.url } to results.mapNotNull { it.exceptionOrNull()?.message }
    }

    private suspend fun lookupOnce(url: String, alt: Boolean): Lookup {
        val request = base(listOf(url)).apply {
            addOption("-J")
            addOption("--flat-playlist")
            addOption("--playlist-end", 500)
            addOption("--no-warnings")
            if (alt) addOption("--extractor-args", ALT_CLIENTS)
        }
        val out = execute(request)
        val text = out.lineSequence().firstOrNull { it.startsWith("{") } ?: throw EngineException(Kind.RETRY, "Couldn’t read information for this link.")
        val found = withContext(Dispatchers.Default) { Formats.parse(text, url, Store.settings.value) }
        if (found.entries.size == 1 && found.entries[0].url != url) return lookupOnce(found.entries[0].url, alt)
        if (!found.isList && !found.isLive) withContext(Dispatchers.IO) {
            // Kept so the download can start from it instead of asking the site a second time.
            val dir = File(ctx.cacheDir, "info").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > INFO_TTL }?.forEach { it.delete() }
            infoFile(found.url).writeText(text)
        }
        return found
    }

    private class Attempt(val info: File? = null, val alt: Boolean = false, val simple: Boolean = false, val refresh: Boolean = false)

    /** Downloads into [dir], trying gentler methods if one fails. */
    suspend fun download(job: Job, dir: File, onProgress: (ProgressMeter) -> Unit): Formats.Result {
        val info = infoFile(job.url).takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < INFO_TTL }
        val attempts = listOfNotNull(info?.let { Attempt(it) }, Attempt(), Attempt(alt = true, refresh = true), Attempt(alt = true, simple = true))
        var last: Exception? = null
        for (a in attempts) {
            try {
                if (a.refresh) runCatching { update() }
                return downloadOnce(job, dir, a, onProgress)
            } catch (e: EngineException) {
                last = e
                if (a.info != null) {
                    a.info.delete()
                    if (e.kind != Kind.SPACE) continue // the saved lookup may just be out of date
                }
                if (e.kind == Kind.FATAL || e.kind == Kind.RATE_LIMIT || e.kind == Kind.NETWORK || e.kind == Kind.SPACE) break
                if (e.kind == Kind.BOT_CHECK && a.alt) break
            }
        }
        throw last!!
    }

    private suspend fun downloadOnce(job: Job, dir: File, a: Attempt, onProgress: (ProgressMeter) -> Unit): Formats.Result {
        val s = Store.settings.value
        val request = base(if (a.info != null) emptyList() else listOf(job.url)).apply {
            a.info?.let { addOption("--load-info-json", it.absolutePath) }
            addOption("--newline")
            addOption("--progress")
            addOption("--no-simulate")
            addOption("--no-mtime")
            addOption("--concurrent-fragments", 4)
            addOption("--http-chunk-size", "10M")
            addOption("--write-thumbnail")
            addOption("--embed-metadata")
            addOption("--progress-template", "download:$PROGRESS%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|%(progress.speed)s|%(progress.eta)s|%(info.format_id)s")
            addOption("--print", "before_dl:$PLAN%(requested_formats.0.format_id)s=%(requested_formats.0.filesize,requested_formats.0.filesize_approx)s|%(requested_formats.1.format_id)s=%(requested_formats.1.filesize,requested_formats.1.filesize_approx)s|%(format_id)s=%(filesize,filesize_approx)s")
            addOption("--print", "after_move:$META%(.{filepath,title,uploader,channel,duration,width,height,webpage_url,categories})j")
            addOption("-o", "${dir.absolutePath}/%(title).100B [%(id).40B].%(ext)s")
            if (a.alt) addOption("--extractor-args", ALT_CLIENTS)
            if (s.rateLimit.isNotBlank()) addOption("-r", s.rateLimit)
            if (job.type == AUDIO) {
                addOption("-f", if (a.simple) "ba/b/bv*+ba" else Formats.audioSpec(job.audioFormat))
                addOption("-x")
                addOption("--audio-format", job.audioFormat)
                addOption("--audio-quality", 0)
                if (s.audioCover && !a.simple && job.audioFormat in setOf("mp3", "m4a")) {
                    addOption("--embed-thumbnail")
                    addOption("--convert-thumbnails", "jpg")
                }
            } else {
                addOption("-f", if (a.simple) "bv*+ba/b/bv*/w" else Formats.videoSpec(job.quality))
                addOption("-S", if (a.simple) "res:${job.quality.toIntOrNull() ?: Formats.MAX_HEIGHT}" else Formats.videoSort(s.codec))
                addOption("--merge-output-format", "mp4")
                addOption("--no-embed-chapters")
                if (s.subtitles && !a.simple) {
                    addOption("--write-subs")
                    addOption("--embed-subs")
                    addOption("--sub-langs", s.subLang.ifBlank { "en" })
                }
            }
            if (s.sponsorblock && !a.simple) addOption("--sponsorblock-remove", "sponsor,selfpromo,interaction")
        }
        val meter = ProgressMeter()
        var result = Formats.Result()
        execute(request) { line ->
            when {
                line.startsWith(PROGRESS) -> { meter.update(line.removePrefix(PROGRESS)); onProgress(meter) }
                line.startsWith(PLAN) -> meter.plan(line.removePrefix(PLAN))
                line.startsWith(META) -> result = Formats.parseResult(line.removePrefix(META))
            }
        }
        return result
    }
}
