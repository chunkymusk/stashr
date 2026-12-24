package io.github.chunkymusk.stashr

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class NewVersion(val version: String, val url: String, val sha256: String, val size: Long)

/** Finds new versions on GitHub, checks the download, and hands it to Android's own installer. */
object Updater {
    const val REPO = "https://github.com/chunkymusk/stashr"
    private const val API = "https://api.github.com/repos/chunkymusk/stashr/releases/latest"
    val available = MutableStateFlow<NewVersion?>(null)

    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    fun parse(text: String, current: String): NewVersion? {
        val release = Json.parseToJsonElement(text).jsonObject
        val version = release["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v") ?: return null
        if (!isNewer(version, current)) return null
        val asset = release["assets"]?.jsonArray?.map { it.jsonObject }
            ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull?.endsWith("-android.apk") == true } ?: return null
        val digest = asset["digest"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return null
        if (!digest.startsWith("sha256:") || !url.startsWith("$REPO/releases/download/")) return null
        return NewVersion(version, url, digest.removePrefix("sha256:").lowercase(), asset["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0)
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("User-Agent", "Stashr")
    }

    suspend fun check(): NewVersion? = withContext(Dispatchers.IO) {
        val c = open(API)
        try {
            if (c.responseCode == 404) return@withContext null
            check(c.responseCode == 200) { "GitHub answered ${c.responseCode}. Try again later." }
            parse(c.inputStream.bufferedReader().readText(), BuildConfig.VERSION_NAME).also { available.value = it }
        } finally {
            c.disconnect()
        }
    }

    suspend fun install(ctx: Context, v: NewVersion, onProgress: (Float) -> Unit) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
            val target = File(dir, "Stashr-${v.version.filter { it.isLetterOrDigit() || it == '.' }}.apk")
            val hash = MessageDigest.getInstance("SHA-256")
            val c = open(v.url)
            try {
                check(c.responseCode == 200) { "The update couldn’t be downloaded (${c.responseCode})." }
                var got = 0L
                c.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buffer = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            hash.update(buffer, 0, n)
                            got += n
                            if (v.size > 0) onProgress(got.toFloat() / v.size)
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
            if (hash.digest().joinToString("") { "%02x".format(it) } != v.sha256) {
                target.delete()
                error("The update failed its integrity check, so it was not installed.")
            }
            target
        }
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
