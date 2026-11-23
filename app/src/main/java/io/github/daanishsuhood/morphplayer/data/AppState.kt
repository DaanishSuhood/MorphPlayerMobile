package io.github.daanishsuhood.morphplayer.data

import android.content.Context
import io.github.daanishsuhood.morphplayer.ui.Themes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Where a file was left: its position, its length then, and when that was saved. */
data class ResumePoint(val timeMs: Long, val lengthMs: Long, val savedMs: Long)

/** A network stream opened before, for the Streams list. */
data class SavedStream(val url: String, val title: String, val usedMs: Long)

/**
 * What MorphPlayer remembers between runs, kept in the app's files folder as state.json: resume positions,
 * recent streams, audio choices, the theme and accent colour, and when it last looked for updates.
 *
 * [changes] ticks on every change, so screens showing any of this can redraw.
 */
class AppState private constructor(private val file: File) {
    private val resume = HashMap<String, ResumePoint>()
    private val streams = mutableListOf<SavedStream>()

    /** LibVLC's stereo mode (0 = the channels as recorded). See PlayerController.StereoModes. */
    var stereoMode = 0
        set(value) { field = value; changed() }

    /** Sends Dolby and DTS sound undecoded over HDMI, for a soundbar or AV receiver to decode. */
    var passthrough = false
        set(value) { field = value; changed() }

    /** Decodes video on the phone's video chip. Off only for files the chip shows wrongly. */
    var hardwareDecoding = true
        set(value) { field = value; changed() }

    /** A theme's id from Themes.All, or Themes.MATCH_PHONE. */
    var theme = Themes.DEFAULT_THEME
        set(value) { field = value; changed() }

    /** The accent colour as "#RRGGBB", or Themes.PHONE_ACCENT. */
    var accent = Themes.DEFAULT_ACCENT
        set(value) { field = value; changed() }

    /** Keeps a video's sound playing when the app is left (music always keeps playing). */
    var backgroundVideo = false
        set(value) { field = value; changed() }

    /** Shrinks a playing video into a picture-in-picture window when the app is left. */
    var autoPip = true
        set(value) { field = value; changed() }

    /** How the player turns: true follows the video's shape (films in landscape), false turns with the phone. */
    var rotateToVideo = true
        set(value) { field = value; changed() }

    /** Whether to ask GitHub for a newer release once a day. */
    var checkForUpdates = true
        set(value) { field = value; changed() }

    var updateCheckedMs = 0L
    var latestVersion: String? = null

    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private fun changed() {
        _changes.value += 1
    }

    @Synchronized
    fun resumePoint(key: String): ResumePoint? = resume[key]

    @Synchronized
    fun setResume(key: String, point: ResumePoint) {
        resume[key] = point
        changed()
    }

    @Synchronized
    fun forgetResume(key: String): Boolean = (resume.remove(key) != null).also { if (it) changed() }

    /** Every saved position, most recent first. */
    @Synchronized
    fun resumeEntries(): List<Pair<String, ResumePoint>> =
        resume.entries.sortedByDescending { it.value.savedMs }.map { it.key to it.value }

    /** Recent streams, most recent first. */
    @Synchronized
    fun streams(): List<SavedStream> = streams.toList()

    @Synchronized
    fun addStream(url: String, title: String) {
        streams.removeAll { it.url == url }
        streams.add(0, SavedStream(url, title, System.currentTimeMillis()))
        while (streams.size > MAX_STREAMS) streams.removeAt(streams.lastIndex)
        changed()
    }

    @Synchronized
    fun removeStream(url: String) {
        if (streams.removeAll { it.url == url }) changed()
    }

    /** Writes the state on a background thread. Safe to call often. */
    fun save() {
        val json = synchronized(this) { toJson() }
        writer.execute {
            try {
                file.parentFile?.mkdirs()
                // Write then rename, so a power cut mid-write can't leave a half-written file behind.
                val temp = File(file.path + ".tmp")
                temp.writeText(json)
                if (!temp.renameTo(file)) {
                    file.delete()
                    temp.renameTo(file)
                }
            } catch (_: IOException) {
                // Not being able to save is no reason to interrupt playback.
            }
        }
    }

    private fun toJson(): String {
        // Keep the newest positions; very old ones are for files long since deleted.
        val kept = resume.entries.sortedByDescending { it.value.savedMs }.take(MAX_RESUME_POINTS)
        val resumeJson = JSONObject()
        for ((key, point) in kept) {
            resumeJson.put(key, JSONObject().put("time", point.timeMs).put("length", point.lengthMs).put("saved", point.savedMs))
        }
        val streamsJson = JSONArray()
        for (stream in streams) {
            streamsJson.put(JSONObject().put("url", stream.url).put("title", stream.title).put("used", stream.usedMs))
        }
        return JSONObject()
            .put("resume", resumeJson)
            .put("streams", streamsJson)
            .put("stereoMode", stereoMode)
            .put("passthrough", passthrough)
            .put("hardwareDecoding", hardwareDecoding)
            .put("theme", theme)
            .put("accent", accent)
            .put("backgroundVideo", backgroundVideo)
            .put("autoPip", autoPip)
            .put("rotateToVideo", rotateToVideo)
            .put("checkForUpdates", checkForUpdates)
            .put("updateChecked", updateCheckedMs)
            .put("latestVersion", latestVersion ?: JSONObject.NULL)
            .toString(2)
    }

    companion object {
        private const val MAX_RESUME_POINTS = 300
        private const val MAX_STREAMS = 50
        private val writer = Executors.newSingleThreadExecutor()

        fun load(context: Context): AppState {
            val state = AppState(File(context.filesDir, "state.json"))
            try {
                if (state.file.exists()) state.read(JSONObject(state.file.readText()))
            } catch (_: IOException) {
                // A missing or damaged file just means starting fresh.
            } catch (_: JSONException) {
            }
            return state
        }
    }

    private fun read(json: JSONObject) {
        json.optJSONObject("resume")?.let { saved ->
            for (key in saved.keys()) {
                val point = saved.optJSONObject(key) ?: continue
                resume[key] = ResumePoint(point.optLong("time"), point.optLong("length"), point.optLong("saved"))
            }
        }
        json.optJSONArray("streams")?.let { saved ->
            for (i in 0 until saved.length()) {
                val stream = saved.optJSONObject(i) ?: continue
                val url = stream.optString("url")
                if (url.isNotEmpty()) streams += SavedStream(url, stream.optString("title", url), stream.optLong("used"))
            }
        }
        stereoMode = json.optInt("stereoMode", 0)
        passthrough = json.optBoolean("passthrough", false)
        hardwareDecoding = json.optBoolean("hardwareDecoding", true)
        theme = Themes.normalizeTheme(json.optString("theme"))
        accent = Themes.normalizeAccent(json.optString("accent"))
        backgroundVideo = json.optBoolean("backgroundVideo", false)
        autoPip = json.optBoolean("autoPip", true)
        rotateToVideo = json.optBoolean("rotateToVideo", true)
        checkForUpdates = json.optBoolean("checkForUpdates", true)
        updateCheckedMs = json.optLong("updateChecked", 0)
        latestVersion = if (json.isNull("latestVersion")) null else json.optString("latestVersion").ifEmpty { null }
    }
}
