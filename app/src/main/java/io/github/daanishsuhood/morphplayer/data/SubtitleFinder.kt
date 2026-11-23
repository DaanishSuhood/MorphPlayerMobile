package io.github.daanishsuhood.morphplayer.data

import java.io.File
import java.util.Locale

/** A subtitle file found for a video, with a readable name for the menu. */
data class SubtitleMatch(val path: String, val label: String, val score: Int, val forced: Boolean, val language: String?)

/**
 * Finds the subtitle files that belong to a video. A port of desktop MorphPlayer's SubtitleFinder, with the same
 * rules: the same name, or the same name with more after it; another release of the same film; the same title,
 * season and episode ("1x02" or "S01E02"); and Subs folders. Each match is named by the language and flags at the
 * end of its file name.
 */
object SubtitleFinder {
    val extensions = setOf("srt", "ass", "ssa", "sub", "vtt", "idx", "smi")

    private val subsFolderNames = setOf("subs", "sub", "subtitles", "subtitle")

    // Words that end a title in a release name: quality, source, codec and edition tags.
    private val releaseWords = setOf(
        "480p", "576p", "720p", "1080p", "1080i", "2160p", "4k", "uhd", "bluray", "blu", "bdrip", "brrip", "bdremux",
        "remux", "web", "webrip", "webdl", "dl", "hdtv", "hdrip", "dvdrip", "dvd", "dvdscr", "ts", "cam", "x264",
        "x265", "h264", "h265", "hevc", "avc", "xvid", "divx", "10bit", "hdr", "hdr10", "atmos", "aac", "ac3", "dts",
        "ddp5", "proper", "repack", "extended", "unrated", "remastered", "internal", "limited", "amzn", "nf", "dsnp",
    )

    private val episodeCode = Regex("""^(?:s(\d{1,2})e(\d{1,3})|(\d{1,2})x(\d{2,3}))$""", RegexOption.IGNORE_CASE)
    private val separators = Regex("""[\s._\-\[\](){}+,]+""")

    private val languages: Map<String, String> by lazy { buildLanguageTable() }

    /** Builds the language table ahead of time (it names every language Java knows), off the main thread. */
    fun prepare() {
        languages
    }

    fun find(video: File): List<SubtitleMatch> {
        val folder = video.parentFile ?: return emptyList()
        val files = folder.listFiles() ?: return emptyList()
        val videoName = video.nameWithoutExtension
        val info = NameInfo.parse(videoName)
        val onlyVideo = files.count { it.isFile && MediaFiles.isVideo(it.name) } == 1

        val matches = mutableListOf<SubtitleMatch>()
        for (file in subtitleFiles(files)) {
            score(file.nameWithoutExtension, videoName, info)?.let { (score, words) -> matches += describe(file, score, words) }
        }
        for (subs in files.filter { it.isDirectory && it.name.lowercase() in subsFolderNames }) {
            // Subs/<video name>/2_English.srt: for this video only, whatever else is in the folder.
            File(subs, videoName).listFiles()?.let { own ->
                for (file in subtitleFiles(own)) matches += describe(file, 80, tokens(file.nameWithoutExtension))
            }
            // Subs/2_English.srt: named for no video in particular, so only when this is the folder's only video.
            val inSubs = subs.listFiles() ?: continue
            for (file in subtitleFiles(inSubs)) {
                val name = file.nameWithoutExtension
                val match = score(name, videoName, info)
                if (match != null) matches += describe(file, match.first, match.second)
                else if (onlyVideo && NameInfo.parse(name).episode == null) matches += describe(file, 50, tokens(name))
            }
        }

        // Two files can describe the same language ("Movie.en.srt", "Subs/2_English.srt"): tell them apart by name.
        return matches
            .groupBy { it.label.lowercase() }
            .values
            .flatMap { group -> if (group.size == 1) group else group.map { it.copy(label = "${it.label} · ${File(it.path).name}") } }
            .sortedWith(compareByDescending<SubtitleMatch> { it.score }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    /** The match to show straight away: full subtitles before forced-only ones, then the phone's language, then the closest name. */
    fun best(matches: List<SubtitleMatch>): SubtitleMatch? {
        val language = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH)
        return matches.sortedWith(
            compareBy<SubtitleMatch> { it.forced }
                .thenByDescending { it.language?.startsWith(language, ignoreCase = true) == true }
                .thenByDescending { it.score },
        ).firstOrNull()
    }

    /** A subtitle file picked by hand, named by the language and flags at the end of its name, as found ones are. */
    fun label(file: File): String = describe(file, 0, tokens(file.nameWithoutExtension)).label

    private fun subtitleFiles(files: Array<File>): List<File> {
        val names = files.map { it.name.lowercase() }.toSet()
        return files.filter { file ->
            val extension = MediaFiles.extension(file.name)
            file.isFile && extension in extensions &&
                // A VobSub pair is opened through its .idx; the .sub beside it holds the pictures.
                !(extension == "sub" && "${file.nameWithoutExtension.lowercase()}.idx" in names)
        }
    }

    /** How surely a subtitle file name belongs to the video, and the words after the shared part. */
    private fun score(subtitleName: String, videoName: String, video: NameInfo): Pair<Int, List<String>>? {
        if (subtitleName.equals(videoName, ignoreCase = true)) return 100 to emptyList()
        if (subtitleName.length > videoName.length && subtitleName.startsWith(videoName, ignoreCase = true) &&
            separators.matches(subtitleName[videoName.length].toString())
        ) {
            return 90 to tokens(subtitleName.substring(videoName.length))
        }

        val subtitle = NameInfo.parse(subtitleName)
        if (video.title.isEmpty() || !sameWords(subtitle.title, video.title)) return null
        if (video.episode != null || subtitle.episode != null) {
            return if (video.episode == subtitle.episode) 70 to subtitle.rest else null
        }
        if (video.year != null && subtitle.year != null && video.year != subtitle.year) return null // a remake
        return 60 to subtitle.rest
    }

    private fun sameWords(a: List<String>, b: List<String>) =
        a.size == b.size && a.indices.all { a[it].equals(b[it], ignoreCase = true) }

    private fun describe(file: File, score: Int, rest: List<String>): SubtitleMatch {
        // The language and flags sit at the end of a subtitle name: "…eng.forced", "… - German SDH", "2_English".
        // Reading back from the end, and stopping at the first other word, keeps episode titles ("It Begins") and
        // release groups from being mistaken for languages.
        var language: String? = null
        var sdh = false
        var forced = false
        var maybeHindi = false
        var i = rest.size - 1
        while (i >= 0) {
            val word = rest[i].lowercase()
            when {
                word == "sdh" || word == "cc" -> sdh = true
                word == "forced" || word == "foreign" -> forced = true
                word == "hi" -> maybeHindi = true // "hearing impaired" beside a language, Hindi on its own
                word == "br" && i > 0 && rest[i - 1].equals("pt", ignoreCase = true) -> {
                    if (language == null) language = "Portuguese (Brazil)"
                    i--
                }
                languages.containsKey(word) -> if (language == null) language = languages[word]
                else -> break
            }
            i--
        }
        if (maybeHindi) {
            if (language != null) sdh = true else language = "Hindi"
        }

        val flags = listOfNotNull(if (sdh) "SDH" else null, if (forced) "Forced" else null)
        var label = language ?: file.name
        if (flags.isNotEmpty()) label += " (${flags.joinToString(", ")})"
        return SubtitleMatch(file.path, label, score, forced, language)
    }

    private fun tokens(name: String): List<String> = separators.split(name).filter { it.isNotEmpty() }

    /** A release-style name split into its title, year, episode and the words after them. */
    private data class NameInfo(val title: List<String>, val year: String?, val episode: Pair<Int, Int>?, val rest: List<String>) {
        companion object {
            fun parse(name: String): NameInfo {
                val tokens = tokens(name)
                var year: String? = null
                var episode: Pair<Int, Int>? = null
                var titleEnd = tokens.size
                for ((i, token) in tokens.withIndex()) {
                    val code = episodeCode.matchEntire(token)
                    if (code != null) {
                        val g = code.groupValues
                        if (episode == null) {
                            episode = if (g[1].isNotEmpty()) g[1].toInt() to g[2].toInt() else g[3].toInt() to g[4].toInt()
                        }
                        titleEnd = minOf(titleEnd, i)
                    } else if (i > 0 && token.length == 4 && token.toIntOrNull()?.let { it in 1900..2099 } == true) {
                        // A year that isn't the first word ("2012" can be a title) marks the end of the title.
                        if (year == null) year = token
                        titleEnd = minOf(titleEnd, i)
                    } else if (token.lowercase() in releaseWords) {
                        titleEnd = minOf(titleEnd, i)
                    }
                }
                return NameInfo(tokens.subList(0, titleEnd), year, episode, tokens.subList(titleEnd, tokens.size))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildLanguageTable(): Map<String, String> {
        val table = HashMap<String, String>()
        for (code in Locale.getISOLanguages()) {
            val locale = Locale(code)
            val name = locale.getDisplayLanguage(Locale.ENGLISH).substringBefore(" (")
            if (name.isEmpty() || name.equals(code, ignoreCase = true)) continue
            table.putIfAbsent(code.lowercase(), name)
            val three = try { locale.isO3Language } catch (_: Exception) { "" }
            if (three.length == 3) table.putIfAbsent(three.lowercase(), name)
            if (' ' !in name) table.putIfAbsent(name.lowercase(), name)
        }
        // The older "bibliographic" codes, still common in subtitle names, and a few usual spellings.
        val extra = listOf(
            "fre" to "French", "ger" to "German", "dut" to "Dutch", "chi" to "Chinese", "cze" to "Czech", "gre" to "Greek",
            "rum" to "Romanian", "per" to "Persian", "may" to "Malay", "alb" to "Albanian", "arm" to "Armenian",
            "baq" to "Basque", "bur" to "Burmese", "geo" to "Georgian", "ice" to "Icelandic", "mac" to "Macedonian",
            "slo" to "Slovak", "wel" to "Welsh", "sinhalese" to "Sinhala", "farsi" to "Persian", "brazilian" to "Portuguese (Brazil)",
            "ptbr" to "Portuguese (Brazil)", "pob" to "Portuguese (Brazil)", "chs" to "Chinese (Simplified)",
            "cht" to "Chinese (Traditional)", "latino" to "Spanish (Latin America)",
        )
        for ((code, name) in extra) table[code] = name
        return table
    }
}
