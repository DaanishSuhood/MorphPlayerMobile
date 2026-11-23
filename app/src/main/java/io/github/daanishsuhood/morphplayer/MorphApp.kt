package io.github.daanishsuhood.morphplayer

import android.app.Application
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
