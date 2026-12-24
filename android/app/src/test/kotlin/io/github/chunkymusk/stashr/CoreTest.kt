package io.github.chunkymusk.stashr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private fun item(id: String, title: String = "", uploader: String = "", type: String = VIDEO) = Item(id = id, title = title, uploader = uploader, uri = "x", type = type)
    private fun rule(vararg words: String, where: String = "any", type: String = "any") = Rule(true, false, words.toList(), where, type)

    @Test fun `a word matches however the channel spells it`() {
        for (name in listOf("CaseOh", "caseoh_", "Case Oh", "CASEOH Games")) assertTrue(name, Rules.matches(rule("caseoh"), item("a", uploader = name)))
        assertFalse(Rules.matches(rule("caseoh"), item("a", "Cooking", "Someone")))
    }

    @Test fun `queued songs play right after the current one`() {
        assertEquals(listOf("a", "b", "x", "c"), Order.start(listOf("a", "b", "c", "x"), "b", listOf("x"), false))
        assertEquals(listOf("new", "x", "a"), Order.start(listOf("a"), "new", listOf("x"), false).let { listOf("new", "x", "a").takeIf { w -> it.toSet() == w.toSet() } })
        val shuffled = Order.start(listOf("a", "b", "c", "d"), "c", listOf("x", "y"), true)
        assertEquals(listOf("c", "x", "y"), shuffled.take(3))
        assertEquals(setOf("a", "b", "d"), shuffled.drop(3).toSet())
    }

    @Test fun `sites get their names`() {
        assertEquals("YouTube", Sites.of("https://m.youtube.com/watch?v=1"))
        assertEquals("YouTube", Sites.of("https://youtu.be/1"))
        assertEquals("X", Sites.of("https://x.com/a/status/1"))
        assertEquals("Bandcamp", Sites.of("https://some-band.bandcamp.com/track/1"))
        assertEquals("example.org", Sites.of("https://www.example.org/v.mp4"))
        assertEquals("", Sites.of(""))
    }

    @Test fun `sign-in pages are explained`() {
        assertTrue(Errors.explain("ERROR: [Reddit] 6rrwyj: Account authentication is required. Use --cookies-from-browser").contains("signed-in"))
    }

    @Test fun `rules respect where and type`() {
        val byTitle = item("a", "CaseOh plays", "Clips")
        assertTrue(Rules.matches(rule("caseoh", where = "title"), byTitle))
        assertFalse(Rules.matches(rule("caseoh", where = "channel"), byTitle))
        assertFalse(Rules.matches(rule("caseoh", type = AUDIO), byTitle))
        assertFalse(Rules.matches(rule("caseoh").copy(enabled = false), byTitle))
        assertFalse(Rules.matches(rule("!!"), byTitle))
    }

    @Test fun `a download goes into chosen and matching playlists once`() {
        val lists = listOf(Playlist("p1", "caseoh vids", rule = rule("caseoh")), Playlist("p2", "Other"), Playlist("p3", "Third"))
        val once = Rules.place(lists, item("v", uploader = "CaseOh"), listOf("p2"))
        assertEquals(listOf(listOf("v"), listOf("v"), emptyList()), once.map { it.itemIds })
        assertEquals(once, Rules.place(once, item("v", uploader = "CaseOh"), listOf("p2")))
    }

    @Test fun `names stay unique and words are cleaned`() {
        assertEquals("Mix 2", Rules.uniqueName("mix ".trim().replaceFirstChar { it.uppercase() }, listOf(Playlist("a", "MIX"))))
        assertEquals(listOf("CaseOh", "two words"), Rules.parseWords(" CaseOh, caseoh , , two words,!!"))
    }

    @Test fun `music is recognised`() {
        assertTrue(Rules.isMusic("Artist - Song (Official Music Video)"))
        assertTrue(Rules.isMusic("Artist - Song [Official Video]"))
        assertTrue(Rules.isMusic("Song (Lyrics)"))
        assertTrue(Rules.isMusic("Anything", "Artist - Topic"))
        assertTrue(Rules.isMusic("Song", "ArtistVEVO"))
        assertTrue(Rules.isMusic("Song", url = "https://music.youtube.com/watch?v=1"))
        assertTrue(Rules.isMusic("Plain name", categories = listOf("Music")))
        assertFalse(Rules.isMusic("CaseOh plays a horror game", "CaseOh", categories = listOf("Gaming")))
        assertFalse(Rules.isMusic("I made a music video in 24 hours", categories = listOf("Entertainment")))
        assertFalse(Rules.isMusic("Game trailer (Official Video)", categories = listOf("Gaming")))
        assertFalse(Rules.isMusic("Cooking with music on"))
    }

    @Test fun `the music playlist is made once and fills itself`() {
        val song = item("s", "Song").copy(music = true)
        val made = Rules.withMusic(emptyList(), listOf(song, item("v")), "m", 1)
        assertEquals(listOf("s"), made.single().itemIds)
        assertEquals(made, Rules.withMusic(made, listOf(song), "m2", 2))
        assertEquals(listOf("s", "t"), Rules.place(made, item("t").copy(music = true), emptyList()).single().itemIds)
    }

    @Test fun `only really turning the phone counts`() {
        val seen = mutableListOf<Boolean>()
        val t = Turning { seen += it }
        listOf(0, 10, 40, -1, 355).forEach(t::angle)
        assertEquals("held upright", emptyList<Boolean>(), seen)
        listOf(45, 88, 95, 130, 45, 270).forEach(t::angle)
        assertEquals("turned once", listOf(true), seen)
        listOf(320, 350, 5).forEach(t::angle)
        assertEquals(listOf(true, false), seen)
    }

    @Test fun `tall videos count by their short side`() {
        val short = Formats.parse("""{"title":"S","duration":10,"formats":[
            {"width":608,"height":1080,"vcodec":"avc1","acodec":"none","filesize":100},
            {"width":1080,"height":1920,"vcodec":"avc1","acodec":"none","filesize":300}]}""", "u", Settings())
        assertEquals(1080, short.maxHeight)
        assertEquals(300L, short.sizes["1080"])
        assertEquals(100L, short.sizes["720"])
    }

    @Test fun `quality labels`() {
        assertEquals("Max graphics · 4K", Formats.qualityLabel("best", 4320))
        assertEquals("Max graphics · 4K", Formats.qualityLabel("best", 2160))
        assertEquals("Max graphics", Formats.qualityLabel("best"))
        assertEquals("Default · 1080p", Formats.qualityLabel("1080", 2160))
        assertEquals("Fast · 480p", Formats.qualityLabel("720", 480))
    }

    private val video = """{"_type":"video","id":"x","title":"T","uploader":"U","duration":100,"webpage_url":"https://e.com/x","formats":[
        {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a","filesize":1000},
        {"format_id":"251","ext":"webm","vcodec":"none","acodec":"opus","filesize":2000},
        {"format_id":"136","height":720,"vcodec":"avc1.4d","acodec":"none","filesize":50000},
        {"format_id":"137","height":1080,"vcodec":"avc1.64","acodec":"none","filesize":90000},
        {"format_id":"399","height":1080,"vcodec":"av01","acodec":"none","filesize":60000}]}"""

    @Test fun `sizes follow the chosen codec`() {
        val compatible = Formats.parse(video, "u", Settings())
        assertEquals(1080, compatible.maxHeight)
        assertEquals(91000L, compatible.sizes["1080"])
        assertEquals(51000L, compatible.sizes["720"])
        assertEquals(2000L, compatible.sizes["opus"])
        assertEquals(61000L, Formats.parse(video, "u", Settings(codec = "efficient")).sizes["best"])
    }

    @Test fun `a plain file link and a list are understood`() {
        val file = Formats.parse("""{"id":"clip","title":"clip","formats":[{"format_id":"mp4","url":"http://a/clip.mp4"}]}""", "http://a/clip.mp4", Settings())
        assertTrue(file.hasVideo)
        assertEquals(0, file.maxHeight)
        val list = Formats.parse("""{"_type":"playlist","title":"L","channel":"C","entries":[{"url":"https://e.com/1","title":"One"},{"url":"nope","title":"Bad"}]}""", "u", Settings())
        assertEquals(1, list.entries.size)
        assertEquals("C", list.entries[0].uploader)
    }

    @Test fun `progress covers video and audio as one`() {
        val m = ProgressMeter()
        m.plan("137=1000|140=200|137+140=1200")
        assertEquals(1200L, m.total)
        m.update("500|1000|NA|100|5|137")
        assertEquals(500L to 1200L, m.done to m.total)
        assertEquals(7L, m.eta)
        m.update("1000|1000|NA|100|0|137")
        assertFalse(m.finished)
        m.update("100|200|NA|100|1|140")
        assertEquals(1100L to 1200L, m.done to m.total)
        m.update("200|200|NA|100|0|140")
        assertTrue(m.finished)
    }

    @Test fun `progress works without sizes`() {
        val m = ProgressMeter()
        m.plan("NA=NA|NA=NA|0=NA")
        m.update("10|NA|100.5|NA|NA|0")
        assertEquals(10L to 100L, m.done to m.total)
    }

    @Test fun `links are found in shared text`() {
        assertEquals("https://youtu.be/abc?si=1", Formats.firstUrl("Watch this! https://youtu.be/abc?si=1."))
        assertNull(Formats.firstUrl("no link here"))
        assertEquals(listOf("https://a.b/1", "http://c.d/2"), Formats.allUrls("one https://a.b/1, two\nhttp://c.d/2\n\nhttps://a.b/1."))
        assertTrue(Formats.allUrls("nothing").isEmpty())
    }

    @Test fun `errors are sorted and explained`() {
        assertEquals(Kind.RATE_LIMIT, Errors.classify("ERROR: HTTP Error 429: Too Many Requests"))
        assertEquals(Kind.BOT_CHECK, Errors.classify("ERROR: [youtube] a: Sign in to confirm you’re not a bot."))
        assertEquals(Kind.FATAL, Errors.classify("ERROR: Unsupported URL: x"))
        assertTrue(Errors.explain("ERROR: [generic] Unable to download webpage: HTTP Error 404: Not Found").contains("404"))
        assertTrue(Errors.explain("WARNING: x\nERROR: [youtube] abc: Private video").contains("private"))
    }

    @Test fun `only newer, verified releases are offered`() {
        fun release(tag: String, digest: String) = """{"tag_name":"$tag","assets":[{"name":"Stashr-x-android.apk","size":5,"digest":$digest,"browser_download_url":"https://github.com/chunkymusk/stashr/releases/download/$tag/Stashr-x-android.apk"}]}"""
        assertNotNull(Updater.parse(release("v2.1.0", "\"sha256:AB\""), "2.0.0"))
        assertNull(Updater.parse(release("v2.0.0", "\"sha256:AB\""), "2.0.0"))
        assertNull(Updater.parse(release("v2.1.0", "null"), "2.0.0"))
        assertTrue(Updater.isNewer("2.0.10", "2.0.9"))
    }
}
