package io.github.daanishsuhood.morphplayer.ui

import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.daanishsuhood.morphplayer.MainActivity
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.R
import io.github.daanishsuhood.morphplayer.data.formatTime
import io.github.daanishsuhood.morphplayer.player.PlayerController
import io.github.daanishsuhood.morphplayer.player.PlayerUi
import io.github.daanishsuhood.morphplayer.player.Repeat
import io.github.daanishsuhood.morphplayer.player.VideoView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Sheet(val title: String) {
    Main("Options"),
    Audio("Audio track"),
    Subtitles("Subtitles"),
    Speed("Playback speed"),
    Stereo("Stereo mode"),
    Playlist("Playlist"),
}

/** How the picture fills the screen. */
private enum class Zoom(val label: String) {
    Fit("Fit: the whole picture"),
    Fill("Fill: cropped to the screen"),
    Stretch("Stretch: the screen's shape"),
}

/** A short message over the video; [level] adds a bar, for volume and brightness. */
private data class Osd(val text: String, val icon: Int? = null, val level: Float? = null)

private enum class Drag { Seek, Brightness, Volume, Pinch }

/** Swiping across the whole width seeks this far. */
private const val SEEK_SWIPE_MS = 120_000L
private const val DOUBLE_TAP_SEEK_MS = 10_000L

/**
 * The player. Tap shows and hides the controls; double-tap the left or right of the picture to skip back or
 * ahead 10 seconds; swipe up and down on the left for brightness and on the right for volume, across to seek;
 * pinch to fill the screen. The lock button ignores touches until unlocked.
 */
@Composable
fun PlayerScreen(onExit: () -> Unit) {
    // Light on dark over the video, whatever the theme.
    OverVideoTheme { PlayerContent(onExit) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerContent(onExit: () -> Unit) {
    val app = MorphApp.instance
    val controller = app.player
    val activity = LocalActivity.current as MainActivity
    val view = LocalView.current
    val context = LocalContext.current
    val ui by controller.ui.collectAsState()
    val inPip by activity.inPip.collectAsState()
    val stateVersion by app.state.changes.collectAsState()
    val autoPip = stateVersion.let { app.state.autoPip }
    val rotateToVideo = stateVersion.let { app.state.rotateToVideo }
    val music = ui.isMusicLike

    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    var locked by rememberSaveable { mutableStateOf(false) }
    var lockHint by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var zoom by rememberSaveable { mutableStateOf(Zoom.Fit) }
    var osd by remember { mutableStateOf<Osd?>(null) }
    var osdSerial by remember { mutableIntStateOf(0) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    val scope = rememberCoroutineScope()
    val audio = remember { context.getSystemService(AudioManager::class.java) }

    fun showOsd(value: Osd) {
        osd = value
        osdSerial++
    }

    fun touched() {
        lastTouch = SystemClock.uptimeMillis()
    }

    val pickSubtitles = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.addSubtitleFile(uri) { showOsd(Osd(it, R.drawable.ic_subtitles)) }
    }

    // ---------- The window: full screen for video, turned to the video's shape, picture-in-picture ----------

    DisposableEffect(music) {
        val window = activity.window
        val bars = WindowCompat.getInsetsController(window, view)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (music) bars.show(WindowInsetsCompat.Type.systemBars()) else bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // The brightness set by swiping is for the player only.
            activity.window.attributes = activity.window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            activity.updatePip(false, controller.ui.value)
        }
    }

    LaunchedEffect(rotateToVideo, ui.videoAspect, music) {
        val aspect = ui.videoAspect
        activity.requestedOrientation = when {
            !rotateToVideo || music || aspect == null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            aspect >= 1f -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        }
    }

    LaunchedEffect(ui.playing, ui.videoAspect, ui.playlist.size, autoPip, music) {
        activity.updatePip(autoPip && ui.playing && !music && ui.videoAspect != null, ui)
    }

    LaunchedEffect(inPip) {
        if (inPip) {
            sheet = null
            controlsVisible = false
        }
    }

    // ---------- Timers ----------

    LaunchedEffect(osdSerial) {
        if (osd == null) return@LaunchedEffect
        delay(1500)
        osd = null
    }

    // The controls hide 4 seconds after the last touch while a video plays. Music keeps them.
    LaunchedEffect(controlsVisible, lastTouch, ui.playing, sheet, music) {
        if (controlsVisible && ui.playing && sheet == null && !music) {
            delay(4000)
            controlsVisible = false
            controller.dismissResume()
        }
    }
    LaunchedEffect(music) {
        if (music) controlsVisible = true
    }

    LaunchedEffect(ui.resumedAtMs) {
        if (ui.resumedAtMs != null) {
            controlsVisible = true
            touched()
        }
    }

    LaunchedEffect(lockHint) {
        if (lockHint == 0) return@LaunchedEffect
        delay(2500)
        lockHint = 0
    }

    // The options sheet is a window of its own: it closes as Back goes down, and the same press, coming up,
    // would then reach this screen and leave the player. A Back just after the sheet closed is that press.
    var sheetClosedAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sheet) {
        if (sheet == null) sheetClosedAt = SystemClock.uptimeMillis()
    }
    BackHandler {
        when {
            sheet != null -> sheet = null
            SystemClock.uptimeMillis() - sheetClosedAt < 600 -> {}
            locked -> lockHint++
            else -> onExit()
        }
    }

    // ---------- Gestures ----------

    fun seekBy(step: Long) {
        val now = controller.ui.value
        if (!now.seekable) {
            showOsd(Osd(if (now.lengthMs <= 0) "Live: can't seek" else "Can't seek here"))
            return
        }
        controller.seekBy(step)
        showOsd(Osd(if (step > 0) "+${step / 1000} s" else "−${-step / 1000} s"))
    }

    val currentUi by rememberUpdatedState(ui)
    val gestureLayer = Modifier
        .pointerInput(locked) {
            detectTapGestures(
                onTap = {
                    if (locked) {
                        lockHint++
                    } else {
                        controlsVisible = !controlsVisible
                        touched()
                    }
                },
                onDoubleTap = { at ->
                    if (locked) return@detectTapGestures
                    val third = size.width / 3f
                    when {
                        at.x < third -> seekBy(-DOUBLE_TAP_SEEK_MS)
                        at.x > 2 * third -> seekBy(DOUBLE_TAP_SEEK_MS)
                        else -> controller.togglePause()
                    }
                },
            )
        }
        .pointerInput(locked) {
            if (locked) return@pointerInput
            val window = activity.window
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // Swipes from the top and bottom edges belong to Android: they bring back its bars.
                val edge = 40.dp.toPx()
                if (down.position.y < edge || down.position.y > size.height - edge) return@awaitEachGesture
                var mode: Drag? = null
                var total = Offset.Zero
                var startValue = 0f
                var seekTarget = 0L
                var pinch = 1f
                val slop = viewConfiguration.touchSlop
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2 && (mode == null || mode == Drag.Pinch)) {
                        mode = Drag.Pinch
                        pinch *= event.calculateZoom()
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    if (mode == Drag.Pinch) continue
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    total += change.positionChange()
                    if (mode == null) {
                        if (total.getDistance() < slop) continue
                        val now = currentUi
                        mode = when {
                            abs(total.x) > abs(total.y) -> if (now.seekable && now.lengthMs > 0) Drag.Seek else null
                            down.position.x < size.width / 2 -> Drag.Brightness
                            else -> Drag.Volume
                        }
                        if (mode == null) {
                            showOsd(Osd(if (now.lengthMs <= 0) "Live: can't seek" else "Can't seek here"))
                            break
                        }
                        startValue = when (mode) {
                            Drag.Brightness -> window.attributes.screenBrightness.takeIf { it >= 0f }
                                // Most phones count 0 to 255; some count higher, so the start is capped at full.
                                ?: (Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f).coerceIn(0.01f, 1f)
                            Drag.Volume -> audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            else -> 0f
                        }
                    }
                    change.consume()
                    val now = currentUi
                    when (mode) {
                        Drag.Seek -> {
                            val delta = (total.x / size.width * SEEK_SWIPE_MS).toLong()
                            seekTarget = (now.timeMs + delta).coerceIn(0, (now.lengthMs - 1000).coerceAtLeast(0))
                            seekPreview = seekTarget
                            showOsd(Osd("${if (delta >= 0) "+" else "−"}${formatTime(abs(delta))}    ${formatTime(seekTarget)} / ${formatTime(now.lengthMs)}"))
                        }
                        Drag.Brightness -> {
                            // Up is brighter; a swipe over most of the screen's height covers the whole range.
                            val value = (startValue - total.y / (size.height * 0.8f)).coerceIn(0.01f, 1f)
                            window.attributes = window.attributes.apply { screenBrightness = value }
                            showOsd(Osd("Brightness ${(value * 100).roundToInt()}%", R.drawable.ic_brightness, value))
                        }
                        Drag.Volume -> {
                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val value = (startValue - total.y / (size.height * 0.8f)).coerceIn(0f, 1f)
                            val steps = (value * max).roundToInt()
                            if (steps != audio.getStreamVolume(AudioManager.STREAM_MUSIC)) audio.setStreamVolume(AudioManager.STREAM_MUSIC, steps, 0)
                            showOsd(Osd("Volume ${steps * 100 / max}%", R.drawable.ic_volume, steps.toFloat() / max))
                        }
                        else -> {}
                    }
                }
                when (mode) {
                    Drag.Seek -> {
                        controller.seekTo(seekTarget)
                        scope.launch {
                            delay(600)
                            seekPreview = null
                        }
                    }
                    Drag.Pinch -> {
                        val next = when {
                            pinch > 1.1f -> Zoom.Fill
                            pinch < 0.9f -> Zoom.Fit
                            else -> null
                        }
                        if (next != null && next != zoom) {
                            zoom = next
                            showOsd(Osd(next.label, R.drawable.ic_aspect))
                        }
                    }
                    else -> {}
                }
            }
        }

    // ---------- Layout ----------

    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds()) {
        var videoView by remember { mutableStateOf<VideoView?>(null) }
        VideoArea(ui.videoAspect, if (inPip) Zoom.Fit else zoom, inPip) { shape ->
            AndroidView(
                factory = { context -> VideoView(context).also { created -> videoView = created } },
                // Music can let the screen go off; a video keeps it on while it plays.
                update = { view -> view.keepScreenOn = ui.playing && !music },
                modifier = shape,
            )
        }
        DisposableEffect(videoView) {
            val current = videoView
            current?.let(controller::attach)
            onDispose { current?.let(controller::detach) }
        }

        if (music) MusicInfo(ui, Modifier.align(Alignment.Center).windowInsetsPadding(WindowInsets.safeDrawing))

        if (inPip) return@Box

        Box(Modifier.fillMaxSize().then(gestureLayer))

        CenterInfo(ui, Modifier.align(Alignment.Center))

        osd?.let { OsdPill(it, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 72.dp)) }

        if (locked) {
            if (lockHint > 0) {
                IconButton(
                    onClick = {
                        locked = false
                        lockHint = 0
                        controlsVisible = true
                        touched()
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(start = 24.dp)
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color(0xCC000000)),
                ) {
                    Icon(painterResource(R.drawable.ic_lock_open), "Unlock", tint = Color.White)
                }
            }
            return@Box
        }

        if (controlsVisible) {
            Controls(
                ui = ui,
                music = music,
                zoom = zoom,
                seekPreview = seekPreview,
                onSeekPreview = { seekPreview = it; touched() },
                onSeekDone = {
                    seekPreview?.let(controller::seekTo)
                    scope.launch {
                        delay(600)
                        seekPreview = null
                    }
                },
                onBack = onExit,
                onSheet = { sheet = it },
                onLock = {
                    locked = true
                    controlsVisible = false
                    lockHint++
                },
                onZoom = {
                    zoom = Zoom.entries[(zoom.ordinal + 1) % Zoom.entries.size]
                    showOsd(Osd(zoom.label, R.drawable.ic_aspect))
                    touched()
                },
                onPip = { activity.enterPip(ui) },
                onStartOver = {
                    controller.startOver()
                    showOsd(Osd("Playing from the start", R.drawable.ic_replay))
                },
                onTouch = ::touched,
            )
        }
    }

    sheet?.let { page ->
        ModalBottomSheet(
            onDismissRequest = { sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = LocalPalette.current.panel,
            contentColor = Fg,
        ) {
            OptionsSheet(
                page = page,
                ui = ui,
                zoom = zoom,
                onPage = { sheet = it },
                onZoom = { zoom = it },
                onAddSubtitles = { pickSubtitles.launch(arrayOf("*/*")) },
            )
        }
    }
}

/** The video, shaped to the picture: whole and centred (Fit), cropped to fill the screen, or stretched. */
@Composable
private fun VideoArea(aspect: Float?, zoom: Zoom, inPip: Boolean, content: @Composable (Modifier) -> Unit) {
    // In Fit, the picture keeps clear of a camera notch; when filling the screen it goes under it.
    val area = if (zoom == Zoom.Fit && !inPip) Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout) else Modifier.fillMaxSize()
    Box(area, contentAlignment = Alignment.Center) {
        val shape = when {
            aspect == null || zoom == Zoom.Stretch -> Modifier.fillMaxSize()
            zoom == Zoom.Fit -> Modifier.aspectRatio(aspect)
            else -> Modifier.layout { measurable, constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val (w, h) = if (width.toFloat() / height > aspect) width to (width / aspect).roundToInt()
                else (height * aspect).roundToInt() to height
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(width, height) { placeable.place((width - w) / 2, (height - h) / 2) }
            }
        }
        content(shape)
    }
}

@Composable
private fun Controls(
    ui: PlayerUi,
    music: Boolean,
    zoom: Zoom,
    seekPreview: Long?,
    onSeekPreview: (Long) -> Unit,
    onSeekDone: () -> Unit,
    onBack: () -> Unit,
    onSheet: (Sheet) -> Unit,
    onLock: () -> Unit,
    onZoom: () -> Unit,
    onPip: () -> Unit,
    onStartOver: () -> Unit,
    onTouch: () -> Unit,
) {
    val controller = MorphApp.instance.player
    val context = LocalContext.current
    val canPip = remember { context.packageManager.hasSystemFeature("android.software.picture_in_picture") }
    val shade = Color(0xB3000000)
    Box(Modifier.fillMaxSize()) {
        // Top: Back, the title, and the track and options buttons.
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(shade, Color.Transparent)))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerButton(R.drawable.ic_back, "Back", onClick = onBack)
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(ui.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(ui.position, ui.artist).joinToString("  ·  ")
                if (line.isNotEmpty()) Text(line, color = FgDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!music && canPip) PlayerButton(R.drawable.ic_pip, "Picture-in-picture", onClick = onPip)
            if (ui.audioTracks.size > 2) PlayerButton(R.drawable.ic_music, "Audio track") { onSheet(Sheet.Audio) }
            if (!music) PlayerButton(R.drawable.ic_subtitles, "Subtitles") { onSheet(Sheet.Subtitles) }
            PlayerButton(R.drawable.ic_tune, "Options") { onSheet(Sheet.Main) }
        }

        // Middle: previous, play/pause, next.
        if (!ui.loading && ui.error == null) {
            Row(
                Modifier.align(if (music) Alignment.BottomCenter else Alignment.Center).padding(bottom = if (music) 150.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                RoundButton(R.drawable.ic_previous, "Previous", 52) { controller.previous(); onTouch() }
                Box(contentAlignment = Alignment.Center) {
                    RoundButton(if (ui.playing) R.drawable.ic_pause else R.drawable.ic_play, if (ui.playing) "Pause" else "Play", 72) {
                        controller.togglePause()
                        onTouch()
                    }
                    if (ui.buffering && !ui.playing) CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(72.dp))
                }
                RoundButton(R.drawable.ic_next, "Next", 52) { controller.next(); onTouch() }
            }
        }

        // Bottom: the seek bar and the less used buttons.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, shade)))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 4.dp),
        ) {
            ui.resumedAtMs?.let { at ->
                Button(onClick = onStartOver, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) {
                    Icon(painterResource(R.drawable.ic_replay), null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start over  ·  resumed at ${formatTime(at)}")
                }
            }
            val time = seekPreview ?: ui.timeMs
            val live = ui.lengthMs <= 0
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatTime(time), color = Fg, fontSize = 13.sp, modifier = Modifier.width(64.dp), textAlign = TextAlign.Center)
                Slider(
                    value = if (live) 0f else time.coerceIn(0, ui.lengthMs).toFloat(),
                    onValueChange = { onSeekPreview(it.toLong()) },
                    onValueChangeFinished = onSeekDone,
                    valueRange = 0f..(if (live) 1f else ui.lengthMs.toFloat()),
                    enabled = ui.seekable && !live,
                    colors = morphSliderColors(),
                    modifier = Modifier.weight(1f),
                )
                Text(if (live) "LIVE" else formatTime(ui.lengthMs), color = if (live) Accent else Fg, fontSize = 13.sp, modifier = Modifier.width(64.dp), textAlign = TextAlign.Center)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayerButton(R.drawable.ic_lock, "Lock the screen", onClick = onLock)
                if (!music) PlayerButton(R.drawable.ic_aspect, zoom.label, onClick = onZoom)
                if (ui.playlist.size > 1) PlayerButton(R.drawable.ic_playlist, "Playlist") { onSheet(Sheet.Playlist) }
                Spacer(Modifier.weight(1f))
                if (ui.shuffle) Text("Shuffle", color = Accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
                if (ui.repeat != Repeat.Off) Text(if (ui.repeat == Repeat.One) "Repeat one" else "Repeat", color = Accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
                if (ui.rate != 1f) Text(speedLabel(ui.rate), color = Accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
    }
}

@Composable
private fun PlayerButton(icon: Int, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(icon), contentDescription = description, tint = Color.White)
    }
}

@Composable
private fun RoundButton(icon: Int, description: String, size: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(size.dp).clip(CircleShape).background(Color(0x66000000))) {
        Icon(painterResource(icon), contentDescription = description, tint = Color.White, modifier = Modifier.size((size / 2).dp))
    }
}

@Composable
private fun OsdPill(osd: Osd, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        osd.icon?.let { Icon(painterResource(it), null, tint = Color.White, modifier = Modifier.size(20.dp)) }
        Column {
            Text(osd.text, color = Color.White, fontSize = 16.sp)
            osd.level?.let { ProgressLine(it, Modifier.width(140.dp).padding(top = 6.dp)) }
        }
    }
}

/** For music: the cover (or a note), the title, the artist and album, above the controls. */
@Composable
private fun MusicInfo(ui: PlayerUi, modifier: Modifier) {
    Column(modifier.padding(horizontal = 32.dp).padding(bottom = 140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val cover = ui.cover
        if (cover != null) {
            Image(
                cover.asImageBitmap(),
                contentDescription = "Cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier.sizeIn(maxWidth = 280.dp, maxHeight = 280.dp).aspectRatio(1f).clip(RoundedCornerShape(12.dp)),
            )
        } else {
            Box(Modifier.size(180.dp).clip(RoundedCornerShape(12.dp)).background(Raised), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_music), null, tint = Accent, modifier = Modifier.size(96.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(ui.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        val line = listOfNotNull(ui.artist, ui.album).joinToString("  ·  ")
        if (line.isNotEmpty()) Text(line, color = FgDim, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CenterInfo(ui: PlayerUi, modifier: Modifier) {
    when {
        ui.error != null -> Text(
            ui.error,
            color = Color.White,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
            modifier = modifier.padding(32.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(20.dp),
        )
        ui.loading -> Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Accent)
            Spacer(Modifier.height(12.dp))
            if (ui.title.isNotEmpty()) Text(ui.title, color = FgDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OptionsSheet(
    page: Sheet,
    ui: PlayerUi,
    zoom: Zoom,
    onPage: (Sheet) -> Unit,
    onZoom: (Zoom) -> Unit,
    onAddSubtitles: () -> Unit,
) {
    val app = MorphApp.instance
    val controller = app.player
    val stateVersion by app.state.changes.collectAsState()
    val stereoMode = stateVersion.let { app.state.stereoMode }
    val passthrough = stateVersion.let { app.state.passthrough }
    val rotateToVideo = stateVersion.let { app.state.rotateToVideo }
    val music = ui.isMusicLike

    data class Option(val title: String, val detail: String? = null, val selected: Boolean? = null, val toggle: Boolean? = null, val action: () -> Unit)

    val rows: List<Option> = when (page) {
        Sheet.Main -> listOfNotNull(
            Option("Audio track", ui.audioTracks.firstOrNull { it.id == ui.audioTrack }?.name ?: "None") { onPage(Sheet.Audio) },
            Option("Subtitles", ui.subtitleTracks.firstOrNull { it.id == ui.subtitleTrack }?.name ?: "Off") { onPage(Sheet.Subtitles) }.takeIf { !music },
            Option("Playback speed", speedLabel(ui.rate)) { onPage(Sheet.Speed) },
            Option("Playlist", ui.position) { onPage(Sheet.Playlist) }.takeIf { ui.playlist.size > 1 },
            Option("Shuffle", null, toggle = ui.shuffle) { controller.toggleShuffle() },
            Option(
                "Repeat",
                when (ui.repeat) {
                    Repeat.Off -> "Off"
                    Repeat.All -> "All: the playlist starts again at the end"
                    Repeat.One -> "One: this file plays again"
                },
            ) { controller.cycleRepeat() },
            Option("Zoom", zoom.label) { onZoom(Zoom.entries[(zoom.ordinal + 1) % Zoom.entries.size]) }.takeIf { !music },
            Option("Match the video's shape", "Films play sideways, upright videos upright", toggle = rotateToVideo) {
                app.state.rotateToVideo = !rotateToVideo
                app.state.save()
            }.takeIf { !music },
            Option("Stereo mode", PlayerController.StereoModes.firstOrNull { it.value == stereoMode }?.name) { onPage(Sheet.Stereo) },
            Option("Audio passthrough", "For a soundbar or AV receiver over HDMI", toggle = passthrough) { controller.setPassthrough(!passthrough) },
        )
        Sheet.Audio -> ui.audioTracks.ifEmpty { null }?.map { track ->
            Option(track.name, selected = track.id == ui.audioTrack) { controller.selectAudioTrack(track.id) }
        } ?: listOf(Option("No audio tracks") {})
        Sheet.Subtitles -> ui.subtitleTracks.map { track ->
            Option(track.name, selected = track.id == ui.subtitleTrack) { controller.selectSubtitleTrack(track.id) }
        } + Option("Add a subtitle file…", "Pick an .srt, .ass, .vtt or other subtitle file", action = onAddSubtitles)
        Sheet.Speed -> PlayerController.Speeds.map { speed ->
            Option(speedLabel(speed), if (speed == 1f) "Normal" else null, selected = speed == ui.rate) { controller.setRate(speed) }
        }
        Sheet.Stereo -> PlayerController.StereoModes.map { mode ->
            Option(mode.name, mode.description, selected = mode.value == stereoMode) { controller.setStereoMode(mode.value) }
        }
        Sheet.Playlist -> ui.playlist.mapIndexed { index, item ->
            Option(item.title, selected = index == ui.playlistIndex) { controller.playAt(index) }
        }
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = rows.indexOfFirst { it.selected == true }.coerceAtLeast(0))
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page != Sheet.Main) {
                IconButton(onClick = { onPage(Sheet.Main) }) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Fg) }
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Text(page.title, color = Fg, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(state = listState) {
            itemsIndexed(rows) { _, row ->
                ListRow(
                    title = row.title,
                    subtitle = row.detail,
                    leading = row.selected?.let { { MorphRadio(it, row.action) } },
                    trailing = row.toggle?.let { { MorphSwitch(it) { row.action() } } },
                    onClick = row.action,
                )
            }
            item { NavigationBarSpace() }
        }
    }
}

private fun speedLabel(rate: Float): String =
    (if (rate == rate.toInt().toFloat()) rate.toInt().toString() else rate.toString()) + "×"
