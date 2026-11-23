package io.github.daanishsuhood.morphplayer.data

import android.net.Uri
import java.io.File
import java.net.URL

/**
 * Reads M3U and PLS playlists into their entries, so they play one after another with next and previous.
 * LibVLC would open such a file itself, but then stops after the first entry.
 *
 * HLS streams also end in .m3u8, but describe one stream in pieces; [isHls] tells them apart, and those are left
 * to LibVLC.
 */
object Playlists {
    data class Entry(val location: String, val title: String?)

    fun isHls(text: String) = text.contains("#EXT-X-")

    /** The entries of a playlist read from [base]: a file path or a web address, for resolving relative entries. */
    fun parse(text: String, extension: String, base: String): List<Entry> {
        val clean = text.removePrefix("﻿")
        return if (extension == "pls") parsePls(clean, base) else parseM3u(clean, base)
    }

    private fun parseM3u(text: String, base: String): List<Entry> {
        val entries = mutableListOf<Entry>()
        var title: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> {}
                // #EXTINF:-1 tvg-logo="…" group-title="…",Channel name
                line.startsWith("#EXTINF", ignoreCase = true) -> title = line.substringAfter(',', "").trim().ifEmpty { null }
                line.startsWith("#") -> {}
                else -> {
                    entries += Entry(resolve(line, base), title)
                    title = null
                }
            }
        }
        return entries
    }

    private fun parsePls(text: String, base: String): List<Entry> {
        val files = sortedMapOf<Int, String>()
        val titles = HashMap<Int, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            val key = line.substringBefore('=', "").lowercase()
            val value = line.substringAfter('=', "").trim()
            when {
                key.startsWith("file") -> key.removePrefix("file").toIntOrNull()?.let { files[it] = value }
                key.startsWith("title") -> key.removePrefix("title").toIntOrNull()?.let { titles[it] = value }
            }
        }
        return files.map { (n, location) -> Entry(resolve(location, base), titles[n]?.ifEmpty { null }) }
    }

    private fun resolve(entry: String, base: String): String {
        if (entry.startsWith("file://", ignoreCase = true)) return Uri.parse(entry).path ?: entry
        if (entry.contains("://")) return entry
        return if (base.contains("://")) {
            try { URL(URL(base), entry).toString() } catch (_: Exception) { entry }
        } else {
            val path = entry.replace('\\', '/')
            if (path.startsWith("/")) path else File(File(base).parentFile, path).path
        }
    }

}
