package io.github.chunkymusk.stashr

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File

/** Puts finished files where other apps can find them, and gets rid of them again. */
object MediaFiles {
    private const val FOLDER = "Stashr"

    fun mimeOf(name: String, type: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: if (type == AUDIO) "audio/ogg" else "video/x-matroska"
        }
    }

    fun publish(ctx: Context, file: File, type: String, saveTo: String): Uri {
        val mime = mimeOf(file.name, type)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return publishOld(ctx, file, type, saveTo)
        val media = saveTo == "media" && mime.substringBefore('/') == type
        val (collection, root) = when {
            !media -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
            type == AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$root/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = ctx.contentResolver
        val uri = resolver.insert(collection, values) ?: error("Android didn’t allow saving the file.")
        try {
            resolver.openOutputStream(uri, "w")!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 18) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        file.delete()
        return uri
    }

    @Suppress("DEPRECATION")
    private fun publishOld(ctx: Context, file: File, type: String, saveTo: String): Uri {
        val root = when {
            saveTo != "media" -> Environment.DIRECTORY_DOWNLOADS
            type == AUDIO -> Environment.DIRECTORY_MUSIC
            else -> Environment.DIRECTORY_MOVIES
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(root), FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) error("Stashr needs the storage permission to save files. Allow it in Android’s app settings.")
        var target = File(dir, file.name)
        var n = 1
        while (target.exists()) target = File(dir, "${file.nameWithoutExtension} (${n++}).${file.extension}")
        try {
            file.copyTo(target)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        file.delete()
        MediaScannerConnection.scanFile(ctx, arrayOf(target.path), null, null)
        return Uri.fromFile(target)
    }

    fun exists(ctx: Context, uri: String): Boolean = runCatching {
        val u = Uri.parse(uri)
        if (u.scheme == "file") File(u.path!!).exists()
        else ctx.contentResolver.openFileDescriptor(u, "r")!!.use { true }
    }.getOrDefault(false)

    fun delete(ctx: Context, uri: String) {
        runCatching {
            val u = Uri.parse(uri)
            if (u.scheme == "file") {
                File(u.path!!).delete()
                MediaScannerConnection.scanFile(ctx, arrayOf(u.path), null, null)
            } else ctx.contentResolver.delete(u, null, null)
        }
    }

    private fun shareable(ctx: Context, uri: String): Uri {
        val u = Uri.parse(uri)
        return if (u.scheme == "file") FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", File(u.path!!)) else u
    }

    fun share(ctx: Context, items: List<Item>) {
        val uris = ArrayList(items.map { shareable(ctx, it.uri) })
        val type = items.map { it.type }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri("", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } }
        ctx.startActivity(Intent.createChooser(send, null))
    }

    /** A still from the video, for links that come without a picture. */
    fun frame(file: File, target: File): Boolean = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            val bmp = r.getFrameAtTime(1_000_000) ?: return false
            val w = minOf(640, bmp.width)
            val small = Bitmap.createScaledBitmap(bmp, w, bmp.height * w / bmp.width, true)
            target.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        } finally {
            r.release()
        }
        true
    }.getOrDefault(false)

    fun heightOf(file: File): Int = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            minOf(h, r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: h)
        } finally {
            r.release()
        }
    }.getOrDefault(0)

    fun durationOf(file: File): Double = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDouble() ?: 0.0) / 1000
        } finally {
            r.release()
        }
    }.getOrDefault(0.0)
}
