package io.github.chunkymusk.stashr

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class Prog(val done: Long = 0, val total: Long = 0, val speed: Double = 0.0, val eta: Long = -1, val processing: Boolean = false) {
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** The download queue. */
object Downloads {
    private lateinit var ctx: Context
    val progress = MutableStateFlow<Map<String, Prog>>(emptyMap())
    val waitingForWifi = MutableStateFlow(false)
    private val running = mutableMapOf<String, kotlinx.coroutines.Job>()
    private val junk = setOf("jpg", "jpeg", "png", "webp", "gif", "part", "ytdl", "vtt", "srt", "json", "temp", "tmp")

    fun attach(context: Context) {
        ctx = context.applicationContext
        // Downloads that were cut off by the app closing continue where they stopped.
        Store.jobs.update { list -> list.map { if (it.status == Status.RUNNING) it.copy(status = Status.QUEUED) else it } }
        val known = Store.jobs.value.map { it.id }.toSet()
        workRoot().listFiles()?.filter { it.name !in known }?.forEach { it.deleteRecursively() }
        runCatching {
            ctx.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = pump()
                override fun onCapabilitiesChanged(network: Network, caps: android.net.NetworkCapabilities) {
                    if (waitingForWifi.value) pump()
                }
            })
        }
    }

    private fun workRoot() = File(ctx.filesDir, "work").apply { mkdirs() }

    fun add(jobs: List<Job>) {
        Store.jobs.update { it + jobs }
        pump()
    }

    fun newJob(url: String, title: String, uploader: String, thumb: String, type: String, quality: String, audioFormat: String, playlistIds: List<String>) = Job(
        id = UUID.randomUUID().toString(), url = url, title = title, uploader = uploader, thumb = thumb, type = type,
        quality = quality, audioFormat = audioFormat, playlistIds = playlistIds, addedAt = System.currentTimeMillis(),
    )

    fun pause(id: String) {
        Store.editJob(id) { it.copy(status = Status.PAUSED) }
        stop(id)
        pump()
    }

    fun resume(id: String) {
        Store.editJob(id) { it.copy(status = Status.QUEUED, error = "") }
        pump()
    }

    fun remove(id: String) {
        Store.jobs.update { list -> list.filter { it.id != id } }
        if (!stop(id)) Store.scope.launch { File(workRoot(), id).deleteRecursively() }
        pump()
    }

    fun clearFinished() = Store.jobs.update { list -> list.filter { it.status != Status.DONE } }

    fun pauseAll() = Store.jobs.value.filter { it.status == Status.QUEUED || it.status == Status.RUNNING }.forEach { pause(it.id) }

    private fun stop(id: String): Boolean = synchronized(running) { running[id]?.cancel() != null }

    fun pump() {
        val s = Store.settings.value
        val queued = Store.jobs.value.filter { it.status == Status.QUEUED }
        val metered = s.wifiOnly && ctx.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        waitingForWifi.value = metered && queued.isNotEmpty()
        synchronized(running) {
            if (!metered) for (job in queued) {
                if (running.size >= s.parallel) break
                if (job.id in running) continue
                running[job.id] = Store.scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { work(job) }
                running[job.id]!!.start()
            }
            if (running.isNotEmpty()) DownloadService.start(ctx)
        }
    }

    private suspend fun work(job: Job) {
        val dir = File(workRoot(), job.id).apply { mkdirs() }
        try {
            Store.editJob(job.id) { if (it.status == Status.QUEUED) it.copy(status = Status.RUNNING) else it }
            var last = 0L
            val result = Engine.download(job, dir) { m ->
                val now = System.currentTimeMillis()
                if (now - last > 250 || m.finished) {
                    last = now
                    val p = Prog(m.done, m.total, m.speed, m.eta, m.finished)
                    progress.update { it + (job.id to p) }
                }
            }
            finish(job, dir, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val offline = e is EngineException && e.kind == Kind.NETWORK
            Store.editJob(job.id) { it.copy(status = Status.FAILED, error = (if (offline) "No internet connection. " else "") + (e.message ?: "Something went wrong.")) }
            Notices.failed(ctx, job)
        } finally {
            synchronized(running) { running.remove(job.id) }
            progress.update { it - job.id }
            if (Store.jobs.value.none { it.id == job.id && it.status != Status.DONE }) dir.deleteRecursively()
            pump()
        }
    }

    private fun finish(job: Job, dir: File, result: Formats.Result) {
        progress.update { it + (job.id to (it[job.id] ?: Prog()).copy(processing = true)) }
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        val file = File(result.file).takeIf { result.file.isNotEmpty() && it.isFile }
            ?: files.filter { it.extension.lowercase() !in junk }.maxByOrNull { it.length() }
            ?: error("The download finished but no file was found.")

        val picture = files.filter { it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }.maxByOrNull { it.length() }
        val thumb = File(Store.thumbs, "${job.id}.${picture?.extension ?: "jpg"}")
        val hasThumb = when {
            picture != null -> runCatching { picture.copyTo(thumb, overwrite = true) }.isSuccess
            job.type == VIDEO -> MediaFiles.frame(file, thumb)
            else -> false
        }
        val size = file.length()
        val duration = result.duration.takeIf { it > 0 } ?: MediaFiles.durationOf(file)
        val height = if (job.type == AUDIO) 0 else result.height.takeIf { it > 0 } ?: MediaFiles.heightOf(file)
        val label = if (job.type == AUDIO) file.extension.uppercase() else if (height > 0) "${height}p" else ""
        val uri = MediaFiles.publish(ctx, file, job.type, Store.settings.value.saveTo)
        if (Store.jobs.value.none { it.id == job.id }) return MediaFiles.delete(ctx, uri.toString()) // removed while saving

        val item = Item(
            id = job.id,
            title = result.title.ifEmpty { job.title },
            uploader = result.uploader.ifEmpty { job.uploader },
            pageUrl = result.pageUrl.ifEmpty { job.url },
            uri = uri.toString(), type = job.type, label = label, size = size, duration = duration,
            thumb = if (hasThumb) thumb.path else job.thumb, addedAt = System.currentTimeMillis(),
            music = Rules.isMusic(result.title.ifEmpty { job.title }, result.uploader.ifEmpty { job.uploader }, result.pageUrl.ifEmpty { job.url }, result.categories),
        )
        if (item.music && Store.settings.value.autoMusic) {
            val id = UUID.randomUUID().toString()
            Store.playlists.update { Rules.withMusic(it, Store.library.value, id, item.addedAt) }
        }
        Store.library.update { listOf(item) + it }
        Store.playlists.update { Rules.place(it, item, job.playlistIds) }
        Store.editJob(job.id) { it.copy(status = Status.DONE, title = item.title, thumb = item.thumb, uploader = item.uploader) }
        Notices.done(ctx, item)
    }
}
