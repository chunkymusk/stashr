package io.github.chunkymusk.stashr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps downloads going while Stashr is in the background, with a progress notification. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "stashr:download").apply {
            setReferenceCounted(false)
            acquire(6 * 60 * 60 * 1000L)
        }
        scope.launch {
            var idle = 0
            while (idle < 3) { // a moment of grace, so the next download in the queue doesn't restart the service
                val active = Store.jobs.value.count { it.status == Status.RUNNING }
                val queued = Store.jobs.value.count { it.status == Status.QUEUED }
                val blocked = Downloads.waitingForWifi.value
                idle = if (active > 0 || (queued > 0 && !blocked)) 0 else idle + 1
                if (idle == 0) getSystemService(NotificationManager::class.java).notify(Notices.PROGRESS_ID, build())
                delay(1000)
            }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) Downloads.pauseAll()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, Notices.PROGRESS_ID, build(), type) }
        return START_NOT_STICKY
    }

    private fun build(): Notification {
        val active = Store.jobs.value.filter { it.status == Status.RUNNING }
        val queued = Store.jobs.value.count { it.status == Status.QUEUED }
        val p = Downloads.progress.value.filterKeys { k -> active.any { it.id == k } }.values
        val total = p.sumOf { it.total }
        val pause = PendingIntent.getService(this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Notices.PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (active.size == 1) active[0].title else "Downloading ${active.size} files")
            .setContentText(
                listOfNotNull(
                    p.sumOf { it.speed }.takeIf { it > 0 }?.let { "${bytes(it.toLong())}/s" },
                    queued.takeIf { it > 0 }?.let { "$it waiting" },
                ).joinToString(" · ")
            )
            .setProgress(100, if (total > 0) (p.sumOf { it.done } * 100 / total).toInt() else 0, total <= 0)
            .setContentIntent(Notices.open(this))
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .addAction(0, "Pause", pause)
            .build()
    }

    /** Android 15 allows six hours a day of this kind of work. The queue continues when Stashr is opened again. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        wake?.runCatching { release() }
        super.onDestroy()
    }

    companion object {
        private const val ACTION_PAUSE = "pause"

        fun start(ctx: Context) {
            // Android refuses this when Stashr is in the background; the download still runs while the app is alive.
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java)) }
        }
    }
}

object Notices {
    const val PROGRESS = "progress"
    const val PROGRESS_ID = 1
    private const val DONE = "done"

    fun setup(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(PROGRESS, "Download progress", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
    }

    fun open(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
    )

    private fun post(ctx: Context, id: String, title: String, text: String) {
        if (!Store.settings.value.notifyDone || App.visible) return
        val n = NotificationCompat.Builder(ctx, DONE).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text).setContentIntent(open(ctx)).setAutoCancel(true).build()
        ctx.getSystemService(NotificationManager::class.java).notify(id, 2, n)
    }

    fun done(ctx: Context, item: Item) = post(ctx, item.id, "Downloaded", item.title)
    fun failed(ctx: Context, job: Job) = post(ctx, job.id, "Download failed", job.title)
}
