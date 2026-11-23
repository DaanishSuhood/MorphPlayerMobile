package io.github.daanishsuhood.morphplayer.player

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.daanishsuhood.morphplayer.MorphApp

/** The buttons on the media notification and in the picture-in-picture window. */
class PlayerActionReceiver : BroadcastReceiver() {
    companion object {
        const val PLAY_PAUSE = "play_pause"
        const val PREVIOUS = "previous"
        const val NEXT = "next"
        const val STOP = "stop"
        const val REWIND = "rewind"
        const val FORWARD = "forward"
        /** The paused notification was swiped away. */
        const val DISMISSED = "dismissed"

        fun pendingIntent(context: Context, what: String): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                what.hashCode(),
                Intent(context, PlayerActionReceiver::class.java).setAction(what),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = MorphApp.instance
        val player = app.player
        when (intent.action) {
            PLAY_PAUSE -> player.togglePause()
            PREVIOUS -> player.previous()
            NEXT -> player.next()
            REWIND -> player.seekBy(-10_000)
            FORWARD -> player.seekBy(10_000)
            STOP -> player.stop()
            // Gone from sight and from the notification shade: nothing left to come back to it by.
            DISMISSED -> if (!app.appVisible && !player.ui.value.playing) player.stop()
        }
    }
}
