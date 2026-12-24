package io.github.chunkymusk.stashr

import android.app.Application
import kotlinx.coroutines.launch
import java.util.Locale

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.open(this)
        Notices.setup(this)
        Engine.attach(this)
        Downloads.attach(this)
        Store.scope.launch {
            runCatching {
                Engine.prepare()
                Engine.refreshIfOld()
            }
        }
        if (Store.settings.value.checkUpdates) Store.scope.launch { runCatching { Updater.check() } }
    }

    companion object {
        @Volatile var visible = false
    }
}

fun bytes(n: Long): String = when {
    n >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", n / 1073741824.0)
    n >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", n / 1048576.0)
    n >= 1L shl 10 -> "${n / 1024} KB"
    else -> "$n B"
}

fun clock(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
