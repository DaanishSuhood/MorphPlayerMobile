package io.github.daanishsuhood.morphplayer

import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.IntentCompat
import io.github.daanishsuhood.morphplayer.data.Storage
import io.github.daanishsuhood.morphplayer.net.Links
import io.github.daanishsuhood.morphplayer.net.Updates
import io.github.daanishsuhood.morphplayer.player.PlayerActionReceiver
import io.github.daanishsuhood.morphplayer.player.PlayerUi
import io.github.daanishsuhood.morphplayer.ui.BrowserScreen
import io.github.daanishsuhood.morphplayer.ui.HomeScreen
import io.github.daanishsuhood.morphplayer.ui.LicencesScreen
import io.github.daanishsuhood.morphplayer.ui.MiniPlayer
import io.github.daanishsuhood.morphplayer.ui.MorphTheme
import io.github.daanishsuhood.morphplayer.ui.PlayerScreen
import io.github.daanishsuhood.morphplayer.ui.SettingsScreen
import io.github.daanishsuhood.morphplayer.ui.StreamsScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class MainActivity : ComponentActivity() {
    companion object {
        /** From the media notification: show the player. */
        const val ACTION_SHOW_PLAYER = "io.github.daanishsuhood.morphplayer.SHOW_PLAYER"
    }

    /** A file or address another app asked us to open, or the notification asking for the player. */
    private val request = MutableStateFlow<Intent?>(null)

    private val _inPip = MutableStateFlow(false)

    /** Showing in the small picture-in-picture window. */
    val inPip: StateFlow<Boolean> = _inPip.asStateFlow()

    /** Set by the player screen: a video is playing, so leaving the app should shrink it into a window. */
    private var pipWanted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) request.value = intent.takeIf(::isRequest)
        val app = MorphApp.instance
        Updates.checkIfDue(app.scope, app.state)
        setContent {
            MorphTheme {
                AppRoot(request)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isRequest(intent)) request.value = intent
    }

    override fun onStart() {
        super.onStart()
        MorphApp.instance.appVisible = true
        MorphApp.instance.player.onUiShown()
    }

    override fun onStop() {
        MorphApp.instance.appVisible = false
        MorphApp.instance.player.onUiHidden()
        super.onStop()
    }

    private fun isRequest(intent: Intent?) = when (intent?.action) {
        Intent.ACTION_VIEW -> intent.data != null
        Intent.ACTION_SEND, ACTION_SHOW_PLAYER -> true
        else -> false
    }

    // ---------- Picture-in-picture ----------

    /**
     * Keeps Android's picture-in-picture settings in step with the player: the window gets the video's shape, and
     * from Android 12 Android itself shrinks the app into it when the person goes home.
     */
    fun updatePip(wanted: Boolean, ui: PlayerUi) {
        pipWanted = wanted
        if (!packageManager.hasSystemFeature("android.software.picture_in_picture")) return
        try {
            setPictureInPictureParams(pipParams(ui))
        } catch (_: IllegalStateException) {
            // Picture-in-picture turned off for this app in Android's settings.
        }
    }

    fun enterPip(ui: PlayerUi): Boolean {
        if (!packageManager.hasSystemFeature("android.software.picture_in_picture")) return false
        return try {
            enterPictureInPictureMode(pipParams(ui))
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun pipParams(ui: PlayerUi): PictureInPictureParams {
        // Android refuses shapes wider than 2.39:1 or taller than 1:2.39.
        val aspect = (ui.videoAspect ?: (16f / 9f)).coerceIn(1 / 2.39f, 2.39f)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((aspect * 10_000).toInt(), 10_000))
            .setActions(
                listOfNotNull(
                    if (ui.playlist.size > 1) remoteAction(R.drawable.ic_previous, "Previous", PlayerActionReceiver.PREVIOUS)
                    else remoteAction(R.drawable.ic_replay, "Back 10 seconds", PlayerActionReceiver.REWIND),
                    if (ui.playing) remoteAction(R.drawable.ic_pause, "Pause", PlayerActionReceiver.PLAY_PAUSE)
                    else remoteAction(R.drawable.ic_play, "Play", PlayerActionReceiver.PLAY_PAUSE),
                    if (ui.playlist.size > 1) remoteAction(R.drawable.ic_next, "Next", PlayerActionReceiver.NEXT)
                    else null,
                ),
            )
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setAutoEnterEnabled(pipWanted)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun remoteAction(icon: Int, title: String, what: String) =
        RemoteAction(Icon.createWithResource(this, icon), title, title, PlayerActionReceiver.pendingIntent(this, what))

    /** Before Android 12, going home is the moment to shrink the video ourselves. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && pipWanted) enterPip(MorphApp.instance.player.ui.value)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        _inPip.value = isInPictureInPictureMode
    }
}

sealed interface Screen {
    val key: String

    data object Home : Screen { override val key = "home" }
    data class Browser(val path: String, val title: String) : Screen { override val key = "browser:$path" }
    data object Streams : Screen { override val key = "streams" }
    data object Settings : Screen { override val key = "settings" }
    data object Licences : Screen { override val key = "licences" }
    data object Player : Screen { override val key = "player" }
}

/** A stack of screens: Back goes to the one below. */
class Navigator(private val saved: SaveableStateHolder) {
    val stack = mutableStateListOf<Screen>(Screen.Home)

    fun push(screen: Screen) {
        stack += screen
    }

    fun pop() {
        if (stack.size <= 1) return
        val gone = stack.removeAt(stack.lastIndex)
        // A screen still lower in the stack keeps its scroll position; one that's gone forgets it.
        if (stack.none { it.key == gone.key }) saved.removeState(gone.key)
    }

    /** Shows the player, once: a new file while it's open just plays there. */
    fun openPlayer() {
        if (stack.last() != Screen.Player) push(Screen.Player)
    }
}

@Composable
private fun AppRoot(request: MutableStateFlow<Intent?>) {
    val saved = rememberSaveableStateHolder()
    val nav = remember { Navigator(saved) }
    val app = MorphApp.instance
    val context = LocalContext.current
    val ui by app.player.ui.collectAsState()

    // "Open with", "Share", or the notification.
    val pending by request.collectAsState()
    LaunchedEffect(pending) {
        val intent = pending ?: return@LaunchedEffect
        request.value = null
        when (intent.action) {
            MainActivity.ACTION_SHOW_PLAYER -> if (app.player.ui.value.hasItem) nav.openPlayer()
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                open(uri)
                nav.openPlayer()
            }
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val link = intent.getStringExtra(Intent.EXTRA_TEXT)?.let(Links::findIn)
                when {
                    stream != null -> open(stream)
                    link != null -> app.player.playLocation(link, rememberStream = true)
                    else -> {
                        Toast.makeText(context, "There's no video, song or stream link in what was shared", Toast.LENGTH_LONG).show()
                        return@LaunchedEffect
                    }
                }
                nav.openPlayer()
            }
        }
    }

    // A video next in the playlist while the player isn't showing: show it, so it has a picture to play into.
    LaunchedEffect(ui.waitingForScreen) {
        if (ui.waitingForScreen) nav.openPlayer()
    }

    val onPlayer = nav.stack.last() == Screen.Player

    // Leaving the player: music stays (playing on, with the mini player below the other screens), a video stops.
    fun leavePlayer() {
        if (!app.player.ui.value.isMusicLike) app.player.stop()
        nav.pop()
    }

    // Stopped from the notification, or the playlist played out.
    LaunchedEffect(onPlayer, ui.hasItem, ui.finished) {
        if (!onPlayer) return@LaunchedEffect
        if (ui.finished) {
            app.player.stop()
            nav.pop()
        } else if (!ui.hasItem) {
            nav.pop()
        }
    }

    BackHandler(enabled = nav.stack.size > 1 && !onPlayer) { nav.pop() }

    val screen = nav.stack.last()
    val miniPlayer = !onPlayer && ui.hasItem
    Column(Modifier.fillMaxSize()) {
        // With the mini player below, it keeps clear of the navigation bar, so the screen above needn't.
        Box(Modifier.weight(1f).then(if (miniPlayer) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) {
            saved.SaveableStateProvider(screen.key) {
                when (screen) {
                    Screen.Home -> HomeScreen(nav)
                    is Screen.Browser -> BrowserScreen(File(screen.path), screen.title, nav)
                    Screen.Streams -> StreamsScreen(nav)
                    Screen.Settings -> SettingsScreen(onBack = { nav.pop() }, onOpenLicences = { nav.push(Screen.Licences) })
                    Screen.Licences -> LicencesScreen(onBack = { nav.pop() })
                    Screen.Player -> PlayerScreen(onExit = ::leavePlayer)
                }
            }
        }
        if (miniPlayer) MiniPlayer(ui, onOpen = { nav.openPlayer() })
    }
}

/** Opens a file another app handed over: as a real file where it can be read directly, so subtitles and resume work. */
private fun open(uri: Uri) {
    val app = MorphApp.instance
    when (uri.scheme) {
        "file", "content" -> {
            val file = Storage.fileFor(app, uri)
            if (file != null) app.player.playFiles(listOf(file), 0) else app.player.playContent(uri)
        }
        else -> app.player.playLocation(uri.toString(), rememberStream = true)
    }
}
