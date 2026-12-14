package io.github.daanishsuhood.morphplayer

import io.github.daanishsuhood.morphplayer.data.MediaFiles
import io.github.daanishsuhood.morphplayer.data.Notices
import io.github.daanishsuhood.morphplayer.data.Playlists
import io.github.daanishsuhood.morphplayer.data.SubtitleFinder
import io.github.daanishsuhood.morphplayer.data.formatTime
import io.github.daanishsuhood.morphplayer.net.Links
import io.github.daanishsuhood.morphplayer.net.Updates
import io.github.daanishsuhood.morphplayer.ui.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubtitleFinderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun touch(vararg names: String) = names.forEach { name ->
        File(folder.root, name).apply { parentFile?.mkdirs() }.writeText("x")
    }

    private fun find(video: String) =
        SubtitleFinder.find(File(folder.root, video)).associate { File(it.path).name to it.label }

    @Test
    fun sameNameAndLanguageSuffixes() {
        touch("Movie.mkv", "Movie.srt", "Movie.en.srt", "Movie.eng.forced.srt", "Other.srt")
        val found = find("Movie.mkv")
        assertEquals(setOf("Movie.srt", "Movie.en.srt", "Movie.eng.forced.srt"), found.keys)
        assertEquals("English", found["Movie.en.srt"])
        assertEquals("English (Forced)", found["Movie.eng.forced.srt"])
    }

    @Test
    fun otherReleaseOfTheSameFilm() {
        touch(
            "The.Movie.2020.1080p.BluRay.x264-GRP.mkv",
            "The Movie (2020) - German SDH.srt",
            "The.Movie.2020.WEB-DL.en.srt",
            "The.Movie.1985.en.srt", // the original, not the remake
        )
        val found = find("The.Movie.2020.1080p.BluRay.x264-GRP.mkv")
        assertEquals("German (SDH)", found["The Movie (2020) - German SDH.srt"])
        assertEquals("English", found["The.Movie.2020.WEB-DL.en.srt"])
        assertFalse(found.containsKey("The.Movie.1985.en.srt"))
    }

    @Test
    fun episodesMatchOnlyTheirOwnEpisode() {
        touch("Show.Name.S01E02.720p.mkv", "Show.Name.S01E10.720p.mkv", "Show Name - 1x02.srt", "Show.Name.S01E10.HDTV.srt")
        assertEquals(setOf("Show Name - 1x02.srt"), find("Show.Name.S01E02.720p.mkv").keys)
        assertEquals(setOf("Show.Name.S01E10.HDTV.srt"), find("Show.Name.S01E10.720p.mkv").keys)
    }

    @Test
    fun subsFolders() {
        touch("Movie.mkv", "Subs/Movie/2_English.srt", "Subs/3_Spanish.srt")
        val found = find("Movie.mkv")
        assertEquals("English", found["2_English.srt"])
        assertEquals("Spanish", found["3_Spanish.srt"]) // the only video beside Subs
    }

    @Test
    fun bestPrefersFullSubtitlesOverForced() {
        touch("Movie.mkv", "Movie.eng.forced.srt", "Movie.fre.srt")
        val best = SubtitleFinder.best(SubtitleFinder.find(File(folder.root, "Movie.mkv")))
        assertEquals("Movie.fre.srt", File(best!!.path).name)
    }

    @Test
    fun vobSubIsOpenedThroughItsIdx() {
        touch("Movie.mkv", "Movie.idx", "Movie.sub")
        assertEquals(setOf("Movie.idx"), find("Movie.mkv").keys)
    }
}

class PlaylistsTest {
    @Test
    fun m3uWithTitlesAndRelativeEntries() {
        val text = "﻿#EXTM3U\n#EXTINF:-1 tvg-logo=\"x.png\" group-title=\"News\",Channel One\nhttp://example.com/one.m3u8\n\nmusic/song.mp3\n"
        val entries = Playlists.parse(text, "m3u", "/storage/USB/list.m3u")
        assertEquals(2, entries.size)
        assertEquals(Playlists.Entry("http://example.com/one.m3u8", "Channel One"), entries[0])
        assertEquals(File("/storage/USB/music/song.mp3").path, entries[1].location)
        assertEquals(null, entries[1].title)
    }

    @Test
    fun relativeEntriesOnAWebServer() {
        val entries = Playlists.parse("a.mp3\n/b.mp3\n", "m3u", "http://host/dir/list.m3u")
        assertEquals(listOf("http://host/dir/a.mp3", "http://host/b.mp3"), entries.map { it.location })
    }

    @Test
    fun pls() {
        val text = "[playlist]\nFile2=http://b\nFile1=http://a\nTitle1=First\nNumberOfEntries=2\n"
        assertEquals(listOf(Playlists.Entry("http://a", "First"), Playlists.Entry("http://b", null)), Playlists.parse(text, "pls", "http://x/y.pls"))
    }

    @Test
    fun hlsIsLeftToLibVlc() {
        assertTrue(Playlists.isHls("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8\n"))
        assertFalse(Playlists.isHls("#EXTM3U\n#EXTINF:-1,One\nhttp://a\n"))
    }
}

class SmallThingsTest {
    @Test
    fun naturalOrder() {
        val names = listOf("Episode 10.mkv", "episode 2.mkv", "Episode 1.mkv", "Extra.mkv")
        assertEquals(listOf("Episode 1.mkv", "episode 2.mkv", "Episode 10.mkv", "Extra.mkv"), names.sortedWith(MediaFiles.naturalOrder))
    }

    @Test
    fun times() {
        assertEquals("0:05", formatTime(5_000))
        assertEquals("12:34", formatTime(754_000))
        assertEquals("1:02:03", formatTime(3_723_000))
    }

    @Test
    fun versions() {
        assertTrue(Updates.isNewer("0.2.0", "0.1.0"))
        assertTrue(Updates.isNewer("1.10", "1.9.5"))
        assertFalse(Updates.isNewer("0.1.0", "0.1"))
        assertFalse(Updates.isNewer("0.1.0", "0.2.0"))
    }

    @Test
    fun onlyStreamAddressesAreAccepted() {
        assertTrue(Links.isStreamAddress("https://example.com/live.m3u8"))
        assertTrue(Links.isStreamAddress("rtsp://192.168.1.5:554/stream"))
        assertFalse(Links.isStreamAddress("file:///storage/emulated/0/secret.txt"))
        assertFalse(Links.isStreamAddress("javascript:alert(1)"))
        assertFalse(Links.isStreamAddress("https://"))
        assertFalse(Links.isStreamAddress("http://a b"))
    }

    @Test
    fun sharedTextGivesUpItsLink() {
        assertEquals("https://example.com/live.m3u8", Links.findIn("Watch this: https://example.com/live.m3u8."))
        assertEquals("rtsp://10.0.0.2/cam", Links.findIn("(rtsp://10.0.0.2/cam)"))
        assertEquals(null, Links.findIn("No link here, just file:///sdcard/a.mp4"))
    }
}

class ThemesTest {
    @Test
    fun matchPhoneFollowsDarkMode() {
        assertEquals("dark", Themes.resolve(Themes.MATCH_PHONE, phoneIsDark = true).id)
        assertEquals("light", Themes.resolve(Themes.MATCH_PHONE, phoneIsDark = false).id)
        assertEquals("forest", Themes.resolve("forest", phoneIsDark = false).id)
        assertEquals(Themes.MATCH_PHONE, Themes.normalizeTheme("system"))
        assertEquals("dark", Themes.normalizeTheme("no-such-theme"))
        assertEquals(Themes.PHONE_ACCENT, Themes.normalizeAccent("system"))
        assertEquals("#3B9DFF", Themes.normalizeAccent("#3b9dff"))
    }

    @Test
    fun accentsThatStandOutAreLeftAlone() {
        val orange = Themes.parse("#FF8800")!!
        assertEquals(orange, Themes.readable(orange, 0x101010, 0x262626))
    }

    @Test
    fun accentsThatDontAreMovedJustEnough() {
        // Navy on the dark theme is lightened, gold on the light theme darkened, until each reaches 3:1.
        val navy = Themes.readable(0x000080, 0x101010, 0x262626)
        assertTrue(Themes.contrast(navy, 0x262626) >= 3.0)
        assertTrue(Themes.luminance(navy) > Themes.luminance(0x000080))
        val gold = Themes.readable(Themes.parse("#E6B422")!!, 0xF3F3F3, 0xFFFFFF)
        assertTrue(Themes.contrast(gold, 0xFFFFFF) >= 3.0)
        assertTrue(Themes.luminance(gold) < Themes.luminance(0xE6B422))
    }

    @Test
    fun savedChoicesAreCheckedOnLoad() {
        assertEquals("dark", Themes.theme("a theme from a newer version").id)
        assertEquals("plum", Themes.theme("plum").id)
        assertEquals("#1DB8A6", Themes.normalizeAccent("#1db8a6"))
        assertEquals(Themes.DEFAULT_ACCENT, Themes.normalizeAccent("orange"))
        assertEquals(Themes.DEFAULT_ACCENT, Themes.normalizeAccent(null))
        assertEquals("Teal", Themes.accentName("#1db8a6"))
        assertEquals(null, Themes.accentName("#123456"))
    }

    @Test
    fun textOnTheAccentIsWhicheverReadsBetter() {
        assertEquals(0x000000, Themes.inkOn(0xFF8800))
        assertEquals(0xFFFFFF, Themes.inkOn(0x3B2A80))
    }
}

class NoticesTest {
    @Test
    fun markdownBecomesPlainBlocks() {
        val blocks = Notices.parse(
            """
            # Third-party notices

            Source code is under the MIT License (see [LICENSE](LICENSE)). It is **not**
            covered by `other` terms.

            | Component | Source |
            | --- | --- |
            | LibVLC | [code.videolan.org/videolan/vlc](https://code.videolan.org/videolan/vlc) |
            | Kotlin | [Kotlin](https://kotlinlang.org) |

            ```text
               Line one
               line two

               Next part
            ```
            """.trimIndent()
        )
        assertEquals(
            listOf(
                Notices.Block.Heading("Third-party notices"),
                Notices.Block.Paragraph("Source code is under the MIT License (see LICENSE). It is not covered by other terms."),
                Notices.Block.Paragraph("Component · Source"),
                Notices.Block.Paragraph("LibVLC · code.videolan.org/videolan/vlc"),
                Notices.Block.Paragraph("Kotlin · Kotlin (https://kotlinlang.org)"),
                Notices.Block.Preformatted("   Line one\n   line two"),
                Notices.Block.Preformatted("   Next part"),
            ),
            blocks,
        )
    }

    /** The real files the build bundles: the LGPL and Apache texts must come through as licence text. */
    @Test
    fun bundledNoticesParse() {
        val blocks = Notices.parse(File("../THIRD-PARTY-NOTICES.md").readText())
        assertEquals(Notices.Block.Heading("Third-party notices"), blocks.first())
        val text = blocks.filterIsInstance<Notices.Block.Preformatted>().joinToString("\n") { it.text }
        assertTrue(text.contains("GNU LESSER GENERAL PUBLIC LICENSE"))
        assertTrue(text.contains("Apache License"))
        assertTrue(Notices.plain(File("../LICENSE").readText()).isNotEmpty())
    }
}
