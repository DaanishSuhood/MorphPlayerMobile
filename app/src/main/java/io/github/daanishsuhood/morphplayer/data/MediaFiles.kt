package io.github.daanishsuhood.morphplayer.data

/** The file types MorphPlayer lists and plays: the same as desktop MorphPlayer's. */
object MediaFiles {
    val videoExtensions = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "webm", "flv", "m4v", "mpg", "mpeg", "ts", "m2ts", "mts",
        "3gp", "ogv", "vob", "divx", "rm", "rmvb", "asf",
    )
    val audioExtensions = setOf(
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma", "alac", "aiff", "ape", "mka",
    )
    /** Playlist files, read by [Playlists] so that their entries play one after another. */
    val playlistExtensions = setOf("m3u", "m3u8", "pls")

    fun extension(name: String): String = name.substringAfterLast('.', "").lowercase()

    fun isVideo(name: String) = extension(name) in videoExtensions
    fun isAudio(name: String) = extension(name) in audioExtensions
    fun isMedia(name: String) = isVideo(name) || isAudio(name)
    fun isPlaylist(name: String) = extension(name) in playlistExtensions

    /** Orders names as people expect: "Episode 2" before "Episode 10", ignoring case. */
    val naturalOrder: Comparator<String> = Comparator { a, b -> naturalCompare(a, b) }

    private fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isDigit() && b[j].isDigit()) {
                var endA = i
                while (endA < a.length && a[endA].isDigit()) endA++
                var endB = j
                while (endB < b.length && b[endB].isDigit()) endB++
                val numberA = a.substring(i, endA).trimStart('0')
                val numberB = b.substring(j, endB).trimStart('0')
                if (numberA.length != numberB.length) return numberA.length - numberB.length
                val byValue = numberA.compareTo(numberB)
                if (byValue != 0) return byValue
                i = endA
                j = endB
            } else {
                val byChar = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}

/** A time as "1:02:03", or "2:03" under an hour. */
fun formatTime(ms: Long): String {
    if (ms < 0) return "--:--"
    val total = ms / 1000
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}
