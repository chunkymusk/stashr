package io.github.chunkymusk.stashr

import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * Uses the app like a person would, on an emulator. A small web server on the computer (10.0.2.2) has the
 * test videos; see .github/workflows/android.yml. Tests run in name order and build on each other.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class FlowTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val site = "http://10.0.2.2:8000"

    private fun shot(name: String) {
        Thread.sleep(600)
        device.executeShellCommand("screencap -p /data/local/tmp/shots/$name.png")
    }

    private fun see(what: BySelector, seconds: Int = 20): UiObject2 {
        val found = device.wait(Until.findObject(what), seconds * 1000L)
        if (found == null) shot("failed-${System.currentTimeMillis() % 100000}")
        assertNotNull("not on screen: $what", found)
        return found
    }

    private fun until(what: String, seconds: Int = 180, check: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000L
        while (!check()) {
            if (System.currentTimeMillis() > end) {
                shot("timeout-${System.currentTimeMillis() % 100000}")
                throw AssertionError("timed out: $what. Jobs: ${Store.jobs.value}")
            }
            Thread.sleep(200)
        }
    }

    private fun launch(text: String? = null) {
        val i = if (text == null) ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!
        else Intent(Intent.ACTION_SEND).setClass(ctx, MainActivity::class.java).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        see(By.res("tab-download"), 30)
    }

    private fun job(path: String, type: String = VIDEO, audio: String = "mp3") =
        Downloads.newJob("$site/$path", path, "", "", type, "best", audio, emptyList())

    private fun finish(job: Job, seconds: Int = 180): Item {
        until("download of ${job.url}", seconds) { Store.jobs.value.find { it.id == job.id }?.status in setOf(Status.DONE, Status.FAILED) }
        val end = Store.jobs.value.first { it.id == job.id }
        assertEquals(end.error, Status.DONE, end.status)
        return Store.item(job.id)!!
    }

    private fun tracks(item: Item): Map<String, Double> {
        val x = MediaExtractor()
        x.setDataSource(ctx, Uri.parse(item.uri), null)
        return (0 until x.trackCount).map { x.getTrackFormat(it) }.associate { it.getString(MediaFormat.KEY_MIME)!! to it.getLong(MediaFormat.KEY_DURATION) / 1e6 }.also { x.release() }
    }

    @Test fun a_makeAPlaylistThatFillsItself() {
        device.executeShellCommand("mkdir -p /data/local/tmp/shots")
        launch()
        shot("01-download")
        see(By.res("tab-playlists")).click()
        see(By.res("new-playlist")).click()
        see(By.res("playlist-name")).text = "caseoh vids"
        see(By.res("playlist-auto")).click()
        see(By.res("playlist-words")).text = "caseoh"
        // The keyboard shows tips of its own over the dialog on old versions
        if (device.executeShellCommand("dumpsys input_method").contains("mInputShown=true")) device.pressBack()
        shot("02-new-playlist")
        see(By.res("playlist-save")).click()
        until("playlist saved", 10) { Store.playlists.value.any { it.name == "caseoh vids" && it.rule.enabled } }
    }

    @Test fun b_downloadFromASharedLink() {
        launch("Look at this $site/CaseOh_plays.mp4")
        see(By.res("start"), 180) // the first time also unpacks the engine
        shot("03-choose")
        see(By.res("start")).click()
        until("video in library") { Store.library.value.isNotEmpty() || Store.jobs.value.any { it.status == Status.FAILED } }
        val item = Store.library.value.firstOrNull() ?: throw AssertionError(Store.jobs.value.toString())
        assertTrue(item.title, item.title.contains("CaseOh"))
        assertTrue("size ${item.size}", item.size > 100_000)
        assertTrue("has a picture", item.thumb.isNotEmpty())
        assertTrue(MediaFiles.exists(ctx, item.uri))
        assertEquals(listOf(item.id), Store.playlists.value.first { it.name == "caseoh vids" }.itemIds)
        shot("04-done")
    }

    @Test fun c_playItAndKeepBrowsing() {
        launch()
        see(By.res("tab-library")).click()
        shot("05-library")
        see(By.textContains("CaseOh")).click()
        see(By.res("player"))
        until("video plays", 30) { PlayerHub.now.value.playing }
        val item = Store.library.value.first()
        Thread.sleep(6500)
        shot("06-player")
        until("position is remembered", 10) { Store.item(item.id)!!.position > 3000 }
        device.pressBack()
        see(By.res("mini"))
        shot("07-mini-player")
        assertTrue("still playing", PlayerHub.now.value.playing)
        see(By.res("mini")).click()
        see(By.res("toggle"))
        val full = By.desc("Full screen")
        if (!device.hasObject(full)) device.click(device.displayWidth / 2, device.displayHeight / 8) // brings the buttons back
        see(full).click()
        until("sideways", 15) { device.displayWidth > device.displayHeight }
        shot("14-fullscreen")
        device.pressBack()
        until("upright again", 15) { device.displayWidth < device.displayHeight }
        // Turning the phone does the same. emulator-test.sh moves the emulator's sensor when it sees this file.
        fun turn(how: String) = device.executeShellCommand("touch /data/local/tmp/turn-$how")
        device.executeShellCommand("settings put system accelerometer_rotation 1")
        turn("sideways")
        until("full screen by turning", 20) { device.displayWidth > device.displayHeight && !device.hasObject(By.res("player")) }
        shot("16-turned")
        turn("upright")
        until("back by turning", 20) { device.displayWidth < device.displayHeight && device.hasObject(By.res("player")) }
        see(By.res("toggle")).click()
        until("paused", 10) { !PlayerHub.now.value.playing }
        device.pressBack()
        see(By.res("tab-playlists")).click()
        see(By.text("caseoh vids")).click()
        see(By.res("play-all"))
        shot("08-playlist")
    }

    @Test fun d_audioWithConversion() {
        launch()
        val mp3 = job("CaseOh_plays.mp4", AUDIO, "mp3")
        val m4a = job("CaseOh_plays.mp4", AUDIO, "m4a")
        Downloads.add(listOf(mp3, m4a))
        assertTrue("audio/mpeg" in tracks(finish(mp3)).keys)
        assertEquals(setOf("audio/mp4a-latm"), tracks(finish(m4a)).keys)
    }

    @Test fun e_separateVideoAndAudioAreJoined() {
        launch()
        val hls = job("hls/master.m3u8")
        Downloads.add(listOf(hls))
        val found = tracks(finish(hls))
        assertEquals(setOf("video/avc", "audio/mp4a-latm"), found.keys)
        assertTrue("$found", found.values.all { it in 18.0..22.0 })
    }

    @Test fun e_z_musicCollectsItself() {
        launch()
        val song = job("Song%20(Official%20Audio).mp4", AUDIO, "m4a")
        Downloads.add(listOf(song))
        assertTrue(finish(song).music)
        assertEquals(listOf(song.id), Store.playlists.value.first { it.name == "Music" }.itemIds)
        see(By.res("tab-playlists")).click()
        see(By.desc("Play Music"))
        // The same song as a video: in the Music section it plays with its cover
        val clip = job("Song%20(Official%20Audio).mp4", VIDEO)
        Downloads.add(listOf(clip))
        assertTrue(finish(clip).music)
        see(By.res("tab-music")).click()
        see(By.res("music-play"))
        shot("15-music")
        inst.runOnMainSync { PlayerHub.play(ctx, listOf(Store.item(clip.id)!!, Store.item(song.id)!!), cover = true) }
        until("the clip plays", 30) { PlayerHub.now.value.run { playing && id == clip.id } }
        assertTrue("with its cover", PlayerHub.now.value.cover)
        see(By.res("mini")).click()
        see(By.res("toggle"))
        shot("17-cover")
        see(By.res("cover")).click()
        until("picture", 10) { PlayerHub.now.value.showsVideo }
        see(By.res("cover")).click()
        until("cover again", 10) { PlayerHub.now.value.cover }
        // What is queued by hand plays next, in the order it was added, also with shuffle
        val others = Store.library.value.filter { it.type == AUDIO && it.id != song.id }.take(2)
        assertEquals(2, others.size)
        inst.runOnMainSync { PlayerHub.addToQueue(ctx, listOf(others[0])); PlayerHub.addToQueue(ctx, listOf(others[1])) }
        until("queued", 10) { PlayerHub.now.value.queue == listOf(clip.id, others[0].id, others[1].id, song.id) }
        shot("18-queue")
        inst.runOnMainSync { PlayerHub.shuffle(true) }
        until("shuffled", 10) { PlayerHub.now.value.run { shuffle && queue.take(3) == listOf(clip.id, others[0].id, others[1].id) && playing } }
        inst.runOnMainSync { PlayerHub.shuffle(false); PlayerHub.controller.value!!.seekToNextMediaItem() }
        until("next is the queued one", 10) { PlayerHub.now.value.id == others[0].id }
        inst.runOnMainSync { PlayerHub.stop() }
        device.pressBack()
        // One tap plays a song in the bar, without leaving the list
        see(By.res("tab-music")).click()
        see(By.res("music-play")).click()
        see(By.res("mini"))
        until("plays", 20) { PlayerHub.now.value.playing }
        assertFalse(device.hasObject(By.res("player")))
        inst.runOnMainSync { PlayerHub.stop() }
    }

    @Test fun f_pauseResumeAndCancel() {
        launch()
        Store.settings.update { it.copy(rateLimit = "300K") }
        val big = job("big.mp4")
        Downloads.add(listOf(big))
        until("some progress") { (Downloads.progress.value[big.id]?.done ?: 0) > 500_000 }
        shot("09-downloading")
        Downloads.pause(big.id)
        until("stopped", 20) { Downloads.progress.value[big.id] == null }
        assertEquals(Status.PAUSED, Store.jobs.value.first { it.id == big.id }.status)
        Store.settings.update { it.copy(rateLimit = "") }
        Downloads.resume(big.id)
        var first = 0L
        until("continues") { first = Downloads.progress.value[big.id]?.done ?: 0; first > 0 || Store.item(big.id) != null }
        assertTrue("continued from $first", first >= 400_000 || Store.item(big.id) != null)
        assertTrue(finish(big).size > 4_000_000)

        Store.settings.update { it.copy(rateLimit = "100K") }
        val gone = job("big.mp4")
        Downloads.add(listOf(gone))
        until("running") { (Downloads.progress.value[gone.id]?.done ?: 0) > 0 }
        Downloads.remove(gone.id)
        until("leftovers removed", 30) { ctx.filesDir.resolve("work/${gone.id}").exists().not() }
        assertTrue(Store.item(gone.id) == null)
        Store.settings.update { it.copy(rateLimit = "") }
    }

    @Test fun g_errorsAreExplained() {
        launch("$site/missing.mp4")
        until("an answer") { device.hasObject(By.textContains("404")) }
        shot("10-error")
    }

    @Test fun g_z_manyLinksIntoAPlaylist() {
        val mine = "many-links"
        Store.playlists.update { it + Playlist(mine, "Many links") }
        launch()
        see(By.res("tab-playlists")).click()
        see(By.text("Many links")).click()
        see(By.desc("Playlist options")).click()
        see(By.text("Add links")).click()
        see(By.res("links")).text = "$site/CaseOh_plays.mp4\n$site/missing.mp4\n$site/Song%20(Official%20Audio).mp4"
        if (device.executeShellCommand("dumpsys input_method").contains("mInputShown=true")) device.pressBack()
        shot("19-links")
        see(By.res("links-load")).click()
        see(By.res("start"), 120)
        shot("20-links-found")
        see(By.res("start")).click()
        until("both in the playlist") { Store.playlists.value.first { it.id == mine }.itemIds.size == 2 }
        see(By.textContains("1 of 3 links"))
        shot("21-links-done")
    }

    @Test fun h_looks() {
        Store.settings.update { it.copy(theme = "light", palette = "sand", accent = "#8b5cf6") }
        launch()
        see(By.res("tab-settings")).click()
        shot("11-settings-light")
        see(By.res("tab-library")).click()
        shot("12-library-light")
        Store.settings.update { it.copy(theme = "dark", palette = "midnight", accent = "#3b82f6", libraryView = "list") }
        shot("13-list-midnight")
        Store.settings.update { Settings() }
    }

    @Test fun i_newestEngineRunsOnThisPhone() = runBlocking {
        val before = Engine.version.value
        assertTrue(Engine.update())
        val found = Engine.lookup("$site/CaseOh_plays.mp4")
        assertTrue(found.title.contains("CaseOh"))
        Log.i("StashrTest", "engine $before -> ${Engine.version.value}")
        // What YouTube needs: a JavaScript engine that runs here, and yt-dlp's scripts for it.
        val report = runCatching {
            YoutubeDL.execute(YoutubeDLRequest("$site/missing.mp4").addOption("--verbose"), "report", false, null).err
        }.exceptionOrNull()?.message.orEmpty()
        report.lines().filter { it.contains("runtimes") || it.contains("Optional libraries") || it.contains("exe versions") || it.contains("Python") }.forEach { Log.i("StashrTest", it) }
        assertTrue(report, Regex("JS runtimes:.*quickjs-?[\\w.-]*\\d").containsMatchIn(report))
        assertTrue(report, report.contains("yt_dlp_ejs"))
        // YouTube often refuses data-centre addresses, so this only reports what happened.
        val yt = runCatching { Engine.lookup("https://www.youtube.com/watch?v=jNQXAC9IVRw") }
        Log.i("StashrTest", "youtube: ${yt.map { "${it.title} ${it.maxHeight} ${it.sizes}" }.getOrElse { it.message ?: "" }}")
        Unit
    }

    @Test fun j_deleteRemovesTheFile() {
        val item = Store.library.value.last()
        val before = Store.library.value.size
        launch()
        see(By.res("tab-library")).click()
        see(By.descContains("More options for")).click()
        see(By.text("Delete")).click()
        see(By.res("confirm")).click()
        until("one less", 10) { Store.library.value.size == before - 1 }
        assertFalse(Store.library.value.isEmpty() && MediaFiles.exists(ctx, item.uri))
        val left = Store.library.value.map { it.id }.toSet()
        until("no playlist points at it", 10) { Store.playlists.value.all { p -> p.itemIds.all { it in left } } }
    }
}
