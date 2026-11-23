package io.github.daanishsuhood.morphplayer

import android.app.Application
import android.media.MediaCodecList
import io.github.daanishsuhood.morphplayer.data.SubtitleFinder
import io.github.daanishsuhood.morphplayer.data.AppState
import io.github.daanishsuhood.morphplayer.player.PlaybackService
import io.github.daanishsuhood.morphplayer.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds what lives as long as the app: the saved state and the player, which outlive the screen. */
class MorphApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var state: AppState
        private set
    val player: PlayerController by lazy { PlayerController(this, state, scope) }

    /** The app's window is on screen, full size or picture-in-picture. */
    var appVisible = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        state = AppState.load(this)
        // The first video after installing waited seconds for these, with the player looking stuck: Android lists
        // the phone's video decoders the first time an app asks (LibVLC asks as a video starts), and subtitle
        // matching builds its table of language names. Doing both now, in the background, takes that wait away.
        Thread({
            try {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                SubtitleFinder.prepare()
            } catch (_: Exception) {
                // Only a head start: playback does the same work itself if this fails.
            }
        }, "warm-up").apply { priority = Thread.MIN_PRIORITY }.start()
        // Once something plays, the service keeps it playing in the background and shows the notification.
        scope.launch {
            player.ui.collect { ui -> if (ui.hasItem && ui.playing) PlaybackService.start(this@MorphApp) }
        }
    }

    companion object {
        lateinit var instance: MorphApp
            private set
    }
}
