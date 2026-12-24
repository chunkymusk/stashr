package io.github.chunkymusk.stashr

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings as PhoneSettings
import android.util.Rational
import android.view.OrientationEventListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import io.github.chunkymusk.stashr.ui.*

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState
    private var answer: ((Boolean) -> Unit)? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        answer?.invoke(ok)
        answer = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app = AppState(lifecycleScope)
        app.ask = { name, done -> answer = done; permission.launch(name) }
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings by Store.settings.flow.collectAsState()
            StashrTheme(settings) { Root(app) }
        }
        PlayerHub.with(this) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> app.shared(intent.getStringExtra(Intent.EXTRA_TEXT))
            OPEN_PLAYER -> app.playerOpen = true
        }
    }

    override fun onStart() {
        super.onStart()
        App.visible = true
        if (app.playerOpen) watchTurning(true)
        Downloads.pump()
    }

    override fun onStop() {
        App.visible = false
        turnSensor.disable()
        // A video nobody can see stops, unless the user asked for background sound.
        if (!Store.settings.value.backgroundVideo && PlayerHub.now.value.showsVideo && !isChangingConfigurations) PlayerHub.controller.value?.pause()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val now = PlayerHub.now.value
        if (Store.settings.value.pip && now.playing && app.playerOpen && now.showsVideo) enterPip()
    }

    fun enterPip() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val shape = PlayerHub.now.value.aspect.coerceIn(0.42f, 2.38f)
        runCatching { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational((shape * 1000).toInt(), 1000)).build()) }
    }

    override fun onPictureInPictureModeChanged(inPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inPip, newConfig)
        app.inPip = inPip
    }

    private val turning = Turning { sideways ->
        val now = PlayerHub.now.value
        val wideVideo = now.showsVideo && now.aspect >= 1
        val phone = resources.configuration.smallestScreenWidthDp < 600
        val allowed = PhoneSettings.System.getInt(contentResolver, PhoneSettings.System.ACCELEROMETER_ROTATION, 0) == 1 // the phone's own Auto rotate switch
        if (app.playerOpen && wideVideo && phone && allowed && !app.inPip) app.fullscreen = sideways
    }
    private val turnSensor by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) = turning.angle(degrees)
        }
    }

    /** Listens to the sensor only while the player is open. */
    fun watchTurning(on: Boolean) {
        turning.reset()
        if (on && turnSensor.canDetectOrientation()) turnSensor.enable() else turnSensor.disable()
    }

    /** Full screen turns wide videos sideways and hides the bars. */
    fun applyFullscreen(on: Boolean) {
        val wide = PlayerHub.now.value.aspect >= 1
        requestedOrientation = if (on && wide) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (on) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        const val OPEN_PLAYER = "io.github.chunkymusk.stashr.PLAYER"
    }
}

private class Tab(val key: String, val label: String, val icon: ImageVector)

@Composable
private fun MainActivity.Root(app: AppState) {
    val now by PlayerHub.now.collectAsState()
    val error by PlayerHub.error.collectAsState()
    val jobs by Store.jobs.flow.collectAsState()
    val full = app.playerOpen && app.fullscreen && now.showsVideo
    LaunchedEffect(full) { applyFullscreen(full) }
    LaunchedEffect(app.playerOpen) { watchTurning(app.playerOpen) }
    LaunchedEffect(error) { error?.let { PlayerHub.error.value = null; app.say(it) } }
    LaunchedEffect(now.queue.isEmpty()) { if (now.queue.isEmpty() && now.id == null && app.playerOpen) { kotlinx.coroutines.delay(4000); app.playerOpen = false; app.fullscreen = false } }

    if (app.inPip) return Box(Modifier.fillMaxSize().background(Color.Black)) { VideoSurface(Modifier.fillMaxSize()) }

    BackHandler(app.canGoBack) { app.back() }
    val tabs = listOf(Tab("download", "Download", Ico.Download), Tab("library", "Library", Ico.Library), Tab("music", "Music", Ico.Music), Tab("playlists", "Playlists", Ico.Playlists), Tab("settings", "Settings", Icons.Filled.Settings))
    val active = jobs.count { it.status == Status.RUNNING || it.status == Status.QUEUED }
    val go = { t: Tab -> if (app.tab == t.key) app.openPlaylist = null; app.selection = emptySet(); app.tab = t.key }
    val icon: @Composable (Tab) -> Unit = { t ->
        if (t.key == "download" && active > 0) BadgedBox({ androidx.compose.material3.Badge { Text("$active") } }) { Icon(t.icon, null) } else Icon(t.icon, null)
    }
    val config = LocalConfiguration.current
    val rail = config.screenWidthDp >= 600

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).testable()) {
        // Android 8 always gives focus to the first thing that takes it. This keeps that from being a text field, which would open the keyboard.
        if (Build.VERSION.SDK_INT < 28) Spacer(Modifier.size(1.dp).focusable())
        Row {
            if (rail && !app.playerOpen) NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                tabs.forEach { t -> NavigationRailItem(app.tab == t.key, { go(t) }, { icon(t) }, Modifier.testTag("tab-${t.key}"), label = { Text(t.label) }) }
            }
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing.only(if (rail) WindowInsetsSides.Top + WindowInsetsSides.End else WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                bottomBar = {
                    Column {
                        if (now.id != null) MiniPlayer(app, now)
                        if (!rail) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                            tabs.forEach { t -> NavigationBarItem(app.tab == t.key, { go(t) }, { icon(t) }, Modifier.testTag("tab-${t.key}"), label = { Text(t.label, maxLines = 1) }) }
                        } else Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                },
                modifier = Modifier.weight(1f),
            ) { pad ->
                Box(Modifier.padding(pad).consumeWindowInsets(pad).imePadding()) {
                    when (app.tab) {
                        "library" -> LibraryScreen(app)
                        "music" -> MusicScreen(app)
                        "playlists" -> PlaylistsScreen(app)
                        "settings" -> SettingsScreen(app)
                        else -> DownloadScreen(app)
                    }
                }
            }
        }
        if (app.playerOpen) Surface(Modifier.fillMaxSize()) { PlayerScreen(app, now) }
        SnackbarHost(app.snackbar, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (app.playerOpen) 16.dp else 88.dp))
    }

    app.found?.let { DownloadSheet(it, app) }
    app.pickPlaylistFor?.let { AddToPlaylistDialog(it, app) }
    app.editPlaylist?.let { PlaylistDialog(it) { app.editPlaylist = null; app.selection = emptySet() } }
    Store.playlists.flow.collectAsState().value.find { it.id == app.addingTo }?.let { AddItemsDialog(it, app) }
    Store.playlists.flow.collectAsState().value.find { it.id == app.linksFor }?.let { LinksDialog(it, app) }
    app.renaming?.let { RenameDialog(it) { app.renaming = null } }
    app.deleting?.let { ids ->
        Confirm(if (ids.size == 1) "Delete this file?" else "Delete ${ids.size} files?", "This also removes ${if (ids.size == 1) "it" else "them"} from your phone.", { app.deleting = null }) { app.delete(this, ids) }
    }
    app.deletePlaylist?.let { p ->
        Confirm("Delete “${p.name}”?", "Only the playlist goes. Its videos stay in your library.", { app.deletePlaylist = null }) { app.openPlaylist = null; Store.deletePlaylist(p.id) }
    }
}

@Composable
private fun Confirm(title: String, text: String, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    modifier = Modifier.testable(), onDismissRequest = onClose, title = { Text(title) }, text = { Text(text) },
    confirmButton = { TextButton({ onClose(); onYes() }, Modifier.testTag("confirm")) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClose) { Text("Cancel") } },
)
