package io.github.daanishsuhood.morphplayer.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import android.view.View
import androidx.core.content.ContextCompat
import io.github.daanishsuhood.morphplayer.data.AppState
import io.github.daanishsuhood.morphplayer.data.CoverArt
import io.github.daanishsuhood.morphplayer.data.MediaFiles
import io.github.daanishsuhood.morphplayer.data.Playlists
import io.github.daanishsuhood.morphplayer.data.ResumePoint
import io.github.daanishsuhood.morphplayer.data.SubtitleFinder
import io.github.daanishsuhood.morphplayer.data.SubtitleMatch
import io.github.daanishsuhood.morphplayer.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import java.io.File
import java.io.IOException
import java.util.Locale

/** One entry in the playlist. Compared by identity: a playlist can hold the same address twice. */
class PlayItem(val location: String, val title: String, val kind: Kind) {
    enum class Kind { File, Url, Content }

    /** Music, by its file name. A video file with no picture is found out once it plays (see PlayerUi.soundOnly). */
    val isAudio get() = kind != Kind.Url && MediaFiles.isAudio(if (kind == Kind.Content) title + "." + contentExtension else location)

    /** Set for "Open with" files, whose address doesn't show the file type. */
    var contentExtension: String = ""

    /** Local files only: a network stream has no position worth coming back to. */
    val canResume get() = kind == Kind.File

    companion object {
        fun file(file: File) = PlayItem(file.absolutePath, file.nameWithoutExtension, Kind.File)
        fun url(url: String, title: String? = null) = PlayItem(url, title ?: titleForUrl(url), Kind.Url)

        fun titleForUrl(url: String): String {
            val uri = Uri.parse(url)
            val last = uri.lastPathSegment?.takeIf { it.isNotBlank() }
            return when {
                last != null && uri.host != null -> "$last · ${uri.host}"
                uri.host != null -> uri.host!!
                else -> url
            }
        }
    }
}

enum class Repeat { Off, All, One }

data class TrackOption(val id: Int, val name: String)

data class StereoMode(val value: Int, val name: String, val description: String?)

/** Everything the player screen, the mini player and the notification show. */
data class PlayerUi(
    val hasItem: Boolean = false,
    val title: String = "",
    val isAudio: Boolean = false,
    /** "3 / 14" when the playlist has more than one entry. */
    val position: String? = null,
    val loading: Boolean = false,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val timeMs: Long = 0,
    val lengthMs: Long = 0,
    val seekable: Boolean = false,
    val rate: Float = 1f,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    val audioTracks: List<TrackOption> = emptyList(),
    val audioTrack: Int = -1,
    val subtitleTracks: List<TrackOption> = emptyList(),
    val subtitleTrack: Int = -1,
    /** The picture's shape (width / height, as shown), once known: the screen sizes the video to it. */
    val videoAspect: Float? = null,
    /** The file is playing and has no picture: music, or a video file holding only sound. */
    val soundOnly: Boolean = false,
    /** A song's tags and cover art, when it has them. */
    val artist: String? = null,
    val album: String? = null,
    val cover: Bitmap? = null,
    /** Set when the file started where it was left, for the "Start over" button. */
    val resumedAtMs: Long? = null,
    val error: String? = null,
    /** The playlist played to its end. */
    val finished: Boolean = false,
    /** A video is ready to start and waits for the player screen's picture surface. */
    val waitingForScreen: Boolean = false,
    val playlist: List<PlayItem> = emptyList(),
    val playlistIndex: Int = -1,
) {
    /** Keeps playing with the screen off or another app open: music always, a video's sound when asked. */
    val isMusicLike get() = isAudio || soundOnly
}

/**
 * Plays the playlist with a single LibVLC MediaPlayer, as desktop MorphPlayer and MorphPlayerTV do, with the same
 * rules for shuffle, repeat, "previous", resume positions and subtitle files.
 *
 * On a phone it also plays on in the background (see [onUiHidden]), takes and gives up the audio focus as other
 * apps play sound, and pauses when headphones are unplugged.
 *
 * Everything here runs on the main thread: LibVLC posts its events there, and the screens call in from there.
 */
class PlayerController(
    private val context: Context,
    private val state: AppState,
    private val scope: CoroutineScope,
) {
    companion object {
        val Speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f)

        // LibVLC's --stereo-mode values. Headphones only adds its binaural mix when a file has more than two channels.
        val StereoModes = listOf(
            StereoMode(0, "Original", "The channels as recorded"),
            StereoMode(1, "Stereo", "Two channels; surround sound is mixed down"),
            StereoMode(7, "Mono", "Every channel mixed into one, heard on both sides"),
            StereoMode(3, "Left channel only", null),
            StereoMode(4, "Right channel only", null),
            StereoMode(2, "Reverse stereo", "Swaps left and right"),
            StereoMode(6, "Headphones", "For 5.1 and 7.1 sound: a binaural mix, so surround channels still sound placed around you"),
        )

        // Resume rules, as in VLC: short files (most songs) always start from the top, and a position near either
        // end isn't worth keeping.
        private const val RESUME_MIN_LENGTH_MS = 3 * 60_000L
        private const val RESUME_MARGIN_MS = 30_000L
        private const val SAVE_EVERY_MS = 15_000L
        private const val DUCKED_VOLUME = 30
        private const val TAG = "MorphPlayer"
    }

    private lateinit var libVlc: LibVLC
    private lateinit var player: MediaPlayer

    private var videoView: VideoView? = null
    /** The shape the video output reports, used when the file's own video track doesn't give one. */
    private var voutAspect: Float? = null
    private val windowSizeListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sendWindowSize() }
    private var pendingStart: (() -> Unit)? = null

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()

    private var playlist: List<PlayItem> = emptyList()
    private var current: PlayItem? = null
    private val history = mutableListOf<PlayItem>()      // play order, for "previous" in shuffle mode
    private val shuffleRound = HashSet<PlayItem>()       // items already played in the current shuffle pass
    private var rate = 1f
    private var shuffle = false
    private var repeat = Repeat.Off
    private var started = false                          // the current item has reached Playing
    private var subtitlesPendingFor: PlayItem? = null
    private val subtitleLabels = HashMap<Int, String>()
    private var openFile: ParcelFileDescriptor? = null
    private var lastSaveMs = 0L
    private var openJob: Job? = null
    private var errorJob: Job? = null
    private var songJob: Job? = null

    /** The app is on screen (or in its picture-in-picture window). */
    private var uiVisible = false

    /** One audio session for the app's life, as VLC for Android has, so equalisers and effects can attach to it. */
    private val audioSessionId by lazy { context.getSystemService(AudioManager::class.java).generateAudioSessionId() }

    init {
        createEngine()
    }

    private fun createEngine() {
        val options = arrayListOf(
            "--no-video-title-show",
            // Subtitle files are found by SubtitleFinder, which matches far more names than LibVLC 3 does.
            "--no-sub-autodetect-file",
            "--audio-time-stretch", // speed changes keep the pitch
            // The audio options VLC for Android starts LibVLC with (its VLCOptions.kt), so sound comes out as it
            // does in VLC. Voices in videos sounded thin and crackly, like a phone call, where VLC was clean.
            "--audio-resampler=soxr",
            "--audiotrack-session-id=$audioSessionId",
            // Warnings and errors from LibVLC in logcat, for working out problems like that one.
            "-v",
        )
        // Only when a mode is chosen: "Original" leaves LibVLC to decide, as VLC does.
        if (state.stereoMode != 0) options += "--stereo-mode=${state.stereoMode}"
        libVlc = LibVLC(context, options)
        player = MediaPlayer(libVlc)
        player.setEventListener(MediaPlayer.EventListener { onEvent(it) })
        player.setAudioDigitalOutputEnabled(state.passthrough)
        attachViewsIfReady()
    }

    // ---------- Video surface ----------

    fun attach(view: VideoView) {
        if (videoView !== view) {
            detachViews()
            videoView = view
        }
        attachViewsIfReady()
        pendingStart?.let {
            pendingStart = null
            it()
        }
    }

    fun detach(view: VideoView) {
        if (videoView !== view) return
        detachViews()
        videoView = null
    }

    /**
     * Hands LibVLC the surfaces. Passing a layout listener tells LibVLC that this app places the video (as Kodi
     * does) instead of LibVLC's VideoHelper: see [VideoView] for why.
     */
    private fun attachViewsIfReady() {
        val view = videoView ?: return
        if (!uiVisible) return
        val vout = player.vlcVout
        if (vout.areViewsAttached()) return
        vout.setVideoView(view.video)
        vout.setSubtitlesView(view.subtitles)
        vout.attachViews { _, width, height, visibleWidth, visibleHeight, sarNum, sarDen ->
            onVideoLayout(width, height, visibleWidth, visibleHeight, sarNum, sarDen)
        }
        view.addOnLayoutChangeListener(windowSizeListener)
        sendWindowSize()
        player.setVideoTrackEnabled(true)
    }

    private fun detachViews() {
        videoView?.removeOnLayoutChangeListener(windowSizeListener)
        val vout = player.vlcVout
        if (vout.areViewsAttached()) {
            player.setVideoTrackEnabled(false)
            vout.detachViews()
        }
    }

    /** LibVLC needs the surface's size to fit the picture and the subtitles into it. */
    private fun sendWindowSize() {
        val view = videoView ?: return
        if (view.width > 0 && view.height > 0 && player.vlcVout.areViewsAttached()) {
            player.vlcVout.setWindowSize(view.width, view.height)
        }
    }

    private fun onVideoLayout(width: Int, height: Int, visibleWidth: Int, visibleHeight: Int, sarNum: Int, sarDen: Int) {
        Log.i(TAG, "Video output: ${width}x$height, visible ${visibleWidth}x$visibleHeight, pixel shape $sarNum:$sarDen")
        voutAspect = aspectOf(visibleWidth, visibleHeight, sarNum, sarDen)
        refreshVideoAspect()
    }

    /**
     * The picture's shape. The file's video track (what the container says) comes first: some devices' hardware
     * decoders report a padded or wrong size to the video output, which loses a film's black bars.
     */
    private fun refreshVideoAspect() {
        val track = player.currentVideoTrack
        val trackAspect = track?.let {
            val turned = it.orientation == IMedia.VideoTrack.Orientation.LeftBottom ||
                it.orientation == IMedia.VideoTrack.Orientation.RightTop ||
                it.orientation == IMedia.VideoTrack.Orientation.LeftTop ||
                it.orientation == IMedia.VideoTrack.Orientation.RightBottom
            val aspect = aspectOf(it.width, it.height, it.sarNum, it.sarDen)
            if (turned && aspect != null) 1f / aspect else aspect
        }
        val aspect = trackAspect ?: voutAspect
        if (aspect != _ui.value.videoAspect) {
            if (track != null) Log.i(TAG, "Video track: ${track.width}x${track.height}, pixel shape ${track.sarNum}:${track.sarDen}, orientation ${track.orientation}")
            Log.i(TAG, "Video shape: $aspect (track $trackAspect, output $voutAspect)")
            _ui.update { it.copy(videoAspect = aspect) }
        }
    }

    private fun aspectOf(width: Int, height: Int, sarNum: Int, sarDen: Int): Float? {
        if (width <= 0 || height <= 0) return null
        val pixel = if (sarNum > 0 && sarDen > 0) sarNum.toFloat() / sarDen else 1f
        return width * pixel / height
    }

    /**
     * The app left the screen (home, another app, or the picture-in-picture window closed). Music plays on; so
     * does a video's sound when Settings asks for it. Otherwise a video pauses. Either way LibVLC lets go of the
     * surface Android is about to destroy.
     */
    fun onUiHidden() {
        uiVisible = false
        rememberPosition()
        state.save()
        if (player.isPlaying && !_ui.value.isMusicLike && !state.backgroundVideo) player.pause()
        detachViews()
    }

    fun onUiShown() {
        uiVisible = true
        attachViewsIfReady()
    }

    // ---------- Opening ----------

    /** Plays [files] (a folder's media, in order) starting at [start]. */
    fun playFiles(files: List<File>, start: Int) {
        openJob?.cancel()
        setPlaylist(files.map(PlayItem::file), start)
    }

    /**
     * Plays a stream address or a playlist file: a playlist is opened as its entries, so next and previous work.
     * With [rememberStream], a web address goes on the recent streams list.
     */
    fun playLocation(location: String, rememberStream: Boolean) {
        openJob?.cancel()
        stopCurrent()
        val isUrl = location.contains("://")
        _ui.value = PlayerUi(hasItem = true, title = if (isUrl) PlayItem.titleForUrl(location) else File(location).nameWithoutExtension, loading = true)
        openJob = scope.launch {
            val items = withContext(Dispatchers.IO) { expand(location) }
            if (rememberStream && isUrl) state.addStream(location, items.singleOrNull()?.title ?: PlayItem.titleForUrl(location)).also { state.save() }
            if (items.isEmpty()) {
                _ui.value = PlayerUi(hasItem = true, title = PlayItem.titleForUrl(location), error = "The playlist is empty")
                return@launch
            }
            setPlaylist(items, 0)
        }
    }

    /** Plays a file another app handed over by content:// address ("Open with", "Share"). */
    fun playContent(uri: Uri) {
        openJob?.cancel()
        val name = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        } ?: uri.lastPathSegment ?: "Video"
        val item = PlayItem(uri.toString(), name.substringBeforeLast('.'), PlayItem.Kind.Content)
        item.contentExtension = MediaFiles.extension(name).ifEmpty {
            if (context.contentResolver.getType(uri)?.startsWith("audio/") == true) "mp3" else ""
        }
        setPlaylist(listOf(item), 0)
    }

    private fun expand(location: String): List<PlayItem> {
        val isUrl = location.contains("://")
        val extension = MediaFiles.extension(if (isUrl) Uri.parse(location).path.orEmpty() else location)
        if (extension !in MediaFiles.playlistExtensions) {
            return listOf(if (isUrl) PlayItem.url(location) else PlayItem.file(File(location)))
        }
        val text = try {
            if (isUrl) Http.getText(location) else File(location).readText()
        } catch (_: IOException) {
            null
        }
        // An HLS stream, or a playlist that couldn't be read: LibVLC opens it itself.
        if (text == null || Playlists.isHls(text)) {
            return listOf(if (isUrl) PlayItem.url(location) else PlayItem(location, File(location).nameWithoutExtension, PlayItem.Kind.File))
        }
        return Playlists.parse(text, extension, location).map { entry ->
            if (entry.location.contains("://")) PlayItem.url(entry.location, entry.title)
            else PlayItem(File(entry.location).absolutePath, entry.title ?: File(entry.location).nameWithoutExtension, PlayItem.Kind.File)
        }
    }

    private fun setPlaylist(items: List<PlayItem>, start: Int) {
        stopCurrent()
        playlist = items
        history.clear()
        shuffleRound.clear()
        current = null
        _ui.update { it.copy(playlist = items) }
        items.getOrNull(start)?.let { startItem(it) }
    }

    // ---------- Playing ----------

    private fun startItem(item: PlayItem, recordHistory: Boolean = true, startAtMs: Long? = null) {
        // A video needs the player screen's surface while the app is on screen: wait for it to be handed over.
        // Music, and anything started with the app in the background, plays without one.
        if (videoView == null && uiVisible && !item.isAudio) {
            pendingStart = { startItem(item, recordHistory, startAtMs) }
            _ui.update { it.copy(hasItem = true, title = item.title, loading = true, waitingForScreen = true) }
            return
        }
        pendingStart = null
        errorJob?.cancel()
        songJob?.cancel()
        if (current != null && current !== item) rememberPosition()
        current = item
        started = false
        voutAspect = null
        if (recordHistory) {
            history += item
            if (history.size > 1000) history.removeAt(0)
        }
        if (shuffle) shuffleRound += item

        // Where to start: where asked (a restart after a settings change), else wherever it was left.
        var startMs = startAtMs ?: 0L
        var resumedAt: Long? = null
        if (startAtMs == null && item.canResume) {
            state.resumePoint(item.location)?.let {
                startMs = it.timeMs
                resumedAt = it.timeMs
            }
        }

        val media = try {
            createMedia(item)
        } catch (e: Exception) {
            showError(item, "Can't open ${item.title}")
            return
        }
        media.setHWDecoderEnabled(state.hardwareDecoding, false)
        // Starting there directly, rather than seeking once playing, avoids a flash of the opening frames.
        if (startMs > 0) media.addOption(String.format(Locale.US, ":start-time=%.3f", startMs / 1000.0))
        if (item.kind == PlayItem.Kind.Url) media.addOption(":network-caching=1500")
        player.media = media
        media.release()
        playWithFocus()

        subtitleLabels.clear()
        subtitlesPendingFor = if (item.kind == PlayItem.Kind.File) item else null
        val index = playlist.indexOf(item)
        _ui.update {
            it.copy(
                hasItem = true,
                title = item.title,
                isAudio = item.isAudio,
                position = if (playlist.size > 1 && index >= 0) "${index + 1} / ${playlist.size}" else null,
                loading = false,
                playing = false,
                buffering = true,
                timeMs = startMs,
                lengthMs = 0,
                seekable = false,
                rate = rate,
                shuffle = shuffle,
                repeat = repeat,
                videoAspect = null,
                soundOnly = false,
                artist = null,
                album = null,
                cover = null,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                resumedAtMs = resumedAt,
                error = null,
                finished = false,
                waitingForScreen = false,
                playlistIndex = index,
            )
        }
        if (item.kind == PlayItem.Kind.File && item.isAudio) loadSongInfo(item)
    }

    /** A song's tags and cover, read off the main thread. */
    private fun loadSongInfo(item: PlayItem) {
        songJob = scope.launch {
            val info = withContext(Dispatchers.IO) { CoverArt.read(File(item.location)) }
            if (item !== current) return@launch
            _ui.update { it.copy(title = info.title ?: item.title, artist = info.artist, album = info.album, cover = info.cover) }
        }
    }

    private fun createMedia(item: PlayItem): Media {
        closeOpenFile()
        return when (item.kind) {
            PlayItem.Kind.File -> Media(libVlc, item.location)
            PlayItem.Kind.Url -> Media(libVlc, Uri.parse(item.location))
            PlayItem.Kind.Content -> {
                val file = context.contentResolver.openFileDescriptor(Uri.parse(item.location), "r")
                    ?: throw IOException("Can't open ${item.location}")
                openFile = file
                Media(libVlc, file.fileDescriptor)
            }
        }
    }

    private fun closeOpenFile() {
        try { openFile?.close() } catch (_: IOException) {}
        openFile = null
    }

    private fun onEvent(event: MediaPlayer.Event) {
        when (event.type) {
            MediaPlayer.Event.Opening -> _ui.update { it.copy(buffering = true) }
            MediaPlayer.Event.Buffering -> _ui.update { it.copy(buffering = event.buffering < 100f && !started) }
            MediaPlayer.Event.Playing -> {
                started = true
                if (player.rate != rate) player.rate = rate
                _ui.update { it.copy(playing = true, buffering = false, seekable = player.isSeekable) }
                listenForNoisy(true)
                refreshTracks()
                refreshVideoAspect()
                subtitlesPendingFor?.let { item ->
                    subtitlesPendingFor = null
                    attachMatchingSubtitles(item)
                }
            }
            MediaPlayer.Event.Paused -> {
                _ui.update { it.copy(playing = false) }
                listenForNoisy(false)
                rememberPosition()
                state.save()
            }
            MediaPlayer.Event.Stopped -> {
                _ui.update { it.copy(playing = false) }
                listenForNoisy(false)
            }
            MediaPlayer.Event.EndReached -> onEnded()
            MediaPlayer.Event.EncounteredError -> current?.let { showError(it, "Can't play ${it.title}") }
            MediaPlayer.Event.TimeChanged -> {
                _ui.update { it.copy(timeMs = event.timeChanged) }
                val now = System.currentTimeMillis()
                // The app can be killed in the background at any time: keep the position fresh.
                if (now - lastSaveMs > SAVE_EVERY_MS) {
                    lastSaveMs = now
                    rememberPosition()
                    state.save()
                }
            }
            MediaPlayer.Event.LengthChanged -> _ui.update { it.copy(lengthMs = event.lengthChanged) }
            MediaPlayer.Event.SeekableChanged -> _ui.update { it.copy(seekable = player.isSeekable) }
            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESSelected -> {
                refreshTracks()
                refreshVideoAspect()
            }
            MediaPlayer.Event.Vout -> refreshVideoAspect()
        }
    }

    private fun onEnded() {
        val item = current ?: return
        Log.i(TAG, "Ended: ${item.title}")
        started = false
        if (item.canResume) state.forgetResume(item.location).also { state.save() }
        _ui.update { it.copy(playing = false) }
        // A new file can't start from inside LibVLC's own end-of-file event: post it.
        scope.launch(Dispatchers.Main) {
            when {
                repeat == Repeat.One -> startItem(item, recordHistory = false, startAtMs = 0)
                else -> nextItem(wrap = repeat == Repeat.All)?.let { startItem(it) }
                    ?: _ui.update { it.copy(finished = true) }
            }
        }
    }

    private fun showError(item: PlayItem, message: String) {
        started = false
        _ui.update { it.copy(error = message, buffering = false, playing = false) }
        // As VLC does, move on to the next entry, but never round again: a folder of broken files mustn't loop.
        val next = if (repeat == Repeat.One) null else nextItem(wrap = false)
        if (next != null) {
            errorJob?.cancel()
            errorJob = scope.launch {
                delay(2500)
                if (current === item) startItem(next)
            }
        }
    }

    // ---------- Transport ----------

    fun togglePause() {
        if (player.isPlaying) pause() else play()
    }

    fun play() {
        val item = current ?: return
        when {
            player.isPlaying -> {}
            started -> playWithFocus()
            // Ended, stopped or failed: play it again.
            else -> startItem(item, recordHistory = false)
        }
    }

    fun pause() {
        if (player.isPlaying) player.pause()
    }

    fun seekTo(ms: Long) {
        if (!player.isSeekable) return
        val length = player.length
        val target = if (length > 0) ms.coerceIn(0, length - 500) else ms.coerceAtLeast(0)
        player.setTime(target)
        _ui.update { it.copy(timeMs = target) }
    }

    fun seekBy(ms: Long) = seekTo(player.time + ms)

    fun startOver() {
        val item = current ?: return
        if (item.canResume) state.forgetResume(item.location).also { state.save() }
        seekTo(0)
        _ui.update { it.copy(resumedAtMs = null) }
    }

    fun dismissResume() = _ui.update { it.copy(resumedAtMs = null) }

    fun next() {
        nextItem(wrap = repeat == Repeat.All)?.let { startItem(it) }
    }

    fun previous() {
        val item = current ?: return
        // Like VLC: a few seconds into a track, "previous" restarts it.
        if (player.time > 3000 && player.isSeekable) {
            seekTo(0)
            return
        }
        if (shuffle) {
            if (history.size < 2) return
            history.removeAt(history.lastIndex)
            startItem(history.last(), recordHistory = false)
            return
        }
        val index = playlist.indexOf(item)
        when {
            index > 0 -> startItem(playlist[index - 1])
            repeat == Repeat.All && playlist.isNotEmpty() -> startItem(playlist.last())
        }
    }

    /** Jumps to an entry picked from the playlist. */
    fun playAt(index: Int) {
        playlist.getOrNull(index)?.let { startItem(it) }
    }

    private fun nextItem(wrap: Boolean): PlayItem? {
        if (playlist.isEmpty()) return null
        if (shuffle) {
            var candidates = playlist.filter { it !in shuffleRound }
            if (candidates.isEmpty()) {
                if (!wrap) return null
                shuffleRound.clear()
                candidates = playlist.filter { it !== current }.ifEmpty { listOf(playlist[0]) }
            }
            return candidates.random()
        }
        val index = current?.let { playlist.indexOf(it) } ?: -1
        return when {
            index + 1 < playlist.size -> playlist[index + 1]
            wrap -> playlist[0]
            else -> null
        }
    }

    /** Done with playing: keep the position, let go of the file and the audio focus. */
    fun stop() {
        openJob?.cancel()
        errorJob?.cancel()
        songJob?.cancel()
        pendingStart = null
        stopCurrent()
        current = null
        playlist = emptyList()
        abandonFocus()
        _ui.value = PlayerUi()
    }

    private fun stopCurrent() {
        rememberPosition()
        state.save()
        started = false
        if (player.hasMedia()) player.stop()
        closeOpenFile()
    }

    fun setRate(value: Float) {
        rate = value
        player.rate = value
        _ui.update { it.copy(rate = value) }
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        shuffleRound.clear()
        current?.let { shuffleRound += it }
        _ui.update { it.copy(shuffle = shuffle) }
    }

    fun cycleRepeat() {
        repeat = Repeat.entries[(repeat.ordinal + 1) % Repeat.entries.size]
        _ui.update { it.copy(repeat = repeat) }
    }

    // ---------- Audio focus and headphones ----------

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false
    private var resumeOnFocusGain = false
    private var noisyRegistered = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        scope.launch(Dispatchers.Main) { onFocusChange(change) }
    }

    /** Headphones unplugged or a Bluetooth headset gone: pause, rather than play on out of the speaker. */
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    /** Plays once Android gives the sound to this app: another app's music then pauses, and a call pauses this. */
    private fun playWithFocus() {
        if (!requestFocus()) {
            Log.i(TAG, "Audio focus refused (a call?): not playing")
            _ui.update { it.copy(buffering = false) }
            return
        }
        resumeOnFocusGain = false
        player.play()
    }

    private fun requestFocus(): Boolean {
        if (hasFocus) return true
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            // Android lowers the volume itself under spoken directions and notification sounds.
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
            .also { focusRequest = it }
        hasFocus = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        hasFocus = false
        resumeOnFocusGain = false
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                player.volume = 100
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    player.play()
                }
            }
            // Another app plays for good: stop, and don't come back by surprise.
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocusGain = false
                pause()
            }
            // A call or a voice note: pause, and carry on afterwards if this was playing.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = player.isPlaying
                pause()
            }
            // Android normally lowers the volume itself; this is for the devices that leave it to the app.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> player.volume = DUCKED_VOLUME
        }
    }

    private fun listenForNoisy(listen: Boolean) {
        if (listen == noisyRegistered) return
        noisyRegistered = listen
        if (listen) {
            ContextCompat.registerReceiver(
                context, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        } else {
            context.unregisterReceiver(noisyReceiver)
        }
    }

    // ---------- Tracks and subtitles ----------

    fun selectAudioTrack(id: Int) {
        player.setAudioTrack(id)
        refreshTracks()
    }

    fun selectSubtitleTrack(id: Int) {
        player.setSpuTrack(id)
        refreshTracks()
    }

    private fun refreshTracks() {
        val audio = player.audioTracks.orEmpty().map { TrackOption(it.id, if (it.id == -1) "Off" else it.name) }
        val subtitles = player.spuTracks.orEmpty().map {
            TrackOption(it.id, if (it.id == -1) "Off" else subtitleLabels[it.id] ?: it.name)
        }
        // Playing, with no picture to show: music, or a video file holding only sound.
        val soundOnly = started && player.videoTracksCount == 0
        _ui.update {
            it.copy(
                audioTracks = audio,
                audioTrack = player.audioTrack,
                subtitleTracks = subtitles,
                subtitleTrack = player.spuTrack,
                soundOnly = soundOnly,
            )
        }
    }

    /** Adds the subtitle files that belong to the file that just started, and turns on the best one. */
    private fun attachMatchingSubtitles(item: PlayItem) {
        scope.launch {
            val matches = withContext(Dispatchers.IO) {
                try { SubtitleFinder.find(File(item.location)) } catch (_: Exception) { emptyList() }
            }
            val best = SubtitleFinder.best(matches)
            for (match in matches) {
                if (item !== current) return@launch
                val id = attachSubtitle(item, match.path, match.label)
                if (id != null && match === best) player.setSpuTrack(id)
                refreshTracks()
            }
        }
    }

    /**
     * Adds a subtitle file picked with Android's file picker, as desktop's "Add Subtitle File…" does. It's copied
     * into the app's cache first: LibVLC reads files by path, and a picked file has only a content:// address.
     */
    fun addSubtitleFile(uri: Uri, onResult: (String) -> Unit) {
        val item = current ?: return
        scope.launch {
            val copy = withContext(Dispatchers.IO) {
                try {
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                        ?.replace('/', '_')
                        ?: "subtitles.srt"
                    val folder = File(context.cacheDir, "subtitles").apply { mkdirs() }
                    val file = File(folder, name)
                    context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                        ?: return@withContext null
                    file
                } catch (_: Exception) {
                    null
                }
            }
            if (copy == null || item !== current) {
                if (copy == null) onResult("Couldn't read that file")
                return@launch
            }
            if (MediaFiles.extension(copy.name) !in SubtitleFinder.extensions) {
                onResult("${copy.name} isn't a subtitle file")
                return@launch
            }
            val label = SubtitleFinder.label(copy)
            val id = attachSubtitle(item, copy.path, label)
            if (id != null) {
                player.setSpuTrack(id)
                refreshTracks()
                onResult("Subtitles: $label")
            } else {
                onResult("Couldn't load ${copy.name}")
            }
        }
    }

    /** Adds a subtitle file to what's playing and returns LibVLC's id for its track. */
    private suspend fun attachSubtitle(item: PlayItem, path: String, label: String): Int? {
        val before = player.spuTracks.orEmpty().map { it.id }.toSet()
        if (!player.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(File(path)), false)) return null
        // LibVLC adds the track a moment later and names it only "Track n"; spotting its id is how our name gets on it.
        repeat(30) {
            delay(50)
            if (item !== current) return null
            player.spuTracks.orEmpty().firstOrNull { it.id != -1 && it.id !in before }?.let {
                subtitleLabels[it.id] = label
                return it.id
            }
        }
        return null
    }

    // ---------- Audio settings ----------

    /** LibVLC reads the stereo mode once, at start-up: switching restarts the engine, where playback was. */
    fun setStereoMode(mode: Int) {
        if (state.stereoMode == mode) return
        state.stereoMode = mode
        state.save()
        val item = current
        val time = if (started) player.time else null
        rememberPosition()
        player.setEventListener(null)
        detachViews()
        player.release()
        libVlc.release()
        createEngine()
        if (item != null) startItem(item, recordHistory = false, startAtMs = time)
    }

    fun setPassthrough(enabled: Boolean) {
        state.passthrough = enabled
        state.save()
        player.setAudioDigitalOutputEnabled(enabled)
        restartCurrent()
    }

    fun setHardwareDecoding(enabled: Boolean) {
        state.hardwareDecoding = enabled
        state.save()
        restartCurrent()
    }

    /** Reopens the current file where it was, so a changed setting takes effect. */
    private fun restartCurrent() {
        val item = current ?: return
        val time = if (started) player.time else 0L
        startItem(item, recordHistory = false, startAtMs = time)
    }

    // ---------- Resume ----------

    /** Saves (in memory) where the current file is, or forgets it if that's too close to either end. */
    private fun rememberPosition() {
        val item = current ?: return
        if (!item.canResume || !started) return
        val time = player.time
        val length = player.length
        if (length >= RESUME_MIN_LENGTH_MS && time >= RESUME_MARGIN_MS && time <= length - RESUME_MARGIN_MS) {
            state.setResume(item.location, ResumePoint(time, length, System.currentTimeMillis()))
        } else if (state.forgetResume(item.location)) {
            Log.i(TAG, "Resume position forgotten: at $time of $length")
        }
    }
}
