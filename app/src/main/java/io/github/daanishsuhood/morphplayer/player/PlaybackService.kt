package io.github.daanishsuhood.morphplayer.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import io.github.daanishsuhood.morphplayer.MainActivity
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Keeps playback going while the app is out of sight, and shows it in the media notification, on the lock screen
 * and in the quick settings media controls; headset and Bluetooth buttons reach the player through its session.
 *
 * It runs while there's something to play. It's a foreground service while playing, so Android doesn't stop it;
 * once paused, the notification stays but can be swiped away, which stops playback if the app isn't on screen.
 */
class PlaybackService : Service() {
    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 1
        private const val TAG = "MorphPlayer"

        @Volatile
        private var running = false

        fun start(context: Context) {
            if (running) return
            try {
                context.startForegroundService(Intent(context, PlaybackService::class.java))
            } catch (e: Exception) {
                // Only allowed while the app is on screen (or just after a notification button): playback goes on
                // anyway, without the notification.
                Log.w(TAG, "Couldn't start the playback service", e)
            }
        }
    }

    private lateinit var session: MediaSession
    private var watch: Job? = null
    private var foreground = false
    private var lastState: PlaybackKey? = null
    private var lastMeta: MetaKey? = null
    private var lastNotified: NotifyKey? = null

    private data class PlaybackKey(val playing: Boolean, val rate: Float, val buffering: Boolean, val hasItem: Boolean)
    private data class MetaKey(val title: String, val artist: String?, val album: String?, val length: Long, val cover: Any?)
    private data class NotifyKey(val title: String, val artist: String?, val playing: Boolean, val cover: Any?, val position: String?)

    private val player get() = MorphApp.instance.player

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW).apply {
                description = "What's playing, with play, pause and skip buttons"
                setShowBadge(false)
            },
        )
        session = MediaSession(this, "MorphPlayer").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.pause()
                override fun onSkipToNext() = player.next()
                override fun onSkipToPrevious() = player.previous()
                override fun onSeekTo(pos: Long) = player.seekTo(pos)
                override fun onFastForward() = player.seekBy(10_000)
                override fun onRewind() = player.seekBy(-10_000)
                override fun onStop() = player.stop()
            })
            setSessionActivity(openAppIntent())
            isActive = true
        }
        // Android requires the notification within seconds of startForegroundService.
        goForeground(buildNotification(player.ui.value))
        watch = MorphApp.instance.scope.launch {
            player.ui.collect { update(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    /** Swiped out of the recent apps: carry on if playing, as music apps do; otherwise there's no reason to stay. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.ui.value.playing) player.stop()
    }

    override fun onDestroy() {
        running = false
        watch?.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun update(ui: PlayerUi) {
        if (!ui.hasItem) {
            // Cleared now rather than in onDestroy, so a file played straight after this starts the service again.
            running = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
            stopSelf()
            return
        }
        updateSession(ui)
        val key = NotifyKey(ui.title, ui.artist, ui.playing, ui.cover, ui.position)
        if (key == lastNotified && foreground == ui.playing) return
        lastNotified = key
        val notification = buildNotification(ui)
        if (ui.playing) {
            goForeground(notification)
        } else {
            if (foreground) {
                stopForeground(STOP_FOREGROUND_DETACH)
                foreground = false
            }
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun goForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foreground = true
        } catch (e: Exception) {
            // Android 12 and later refuse it from the background, except after a tap on the notification or a
            // media button. Playback still goes on; the notification is just posted normally.
            Log.w(TAG, "Couldn't go foreground", e)
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun updateSession(ui: PlayerUi) {
        val meta = MetaKey(ui.title, ui.artist, ui.album, ui.lengthMs, ui.cover)
        if (meta != lastMeta) {
            lastMeta = meta
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, ui.title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, ui.artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, ui.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, if (ui.lengthMs > 0) ui.lengthMs else -1)
                    .apply { ui.cover?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                    .build(),
            )
        }
        // Android works the position out from the last update and the speed, so the session only needs telling
        // when that would go wrong: a pause, a speed change, or a seek.
        val key = PlaybackKey(ui.playing, ui.rate, ui.buffering, ui.hasItem)
        val drift = abs(ui.timeMs - expectedPosition())
        if (key == lastState && drift < 2000) return
        lastState = key
        lastPosition = ui.timeMs
        lastPositionAt = SystemClock.elapsedRealtime()
        lastRate = if (ui.playing) ui.rate else 0f
        val stateCode = when {
            ui.buffering && !ui.playing -> PlaybackState.STATE_BUFFERING
            ui.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (ui.seekable) actions = actions or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(stateCode, ui.timeMs, if (ui.playing) ui.rate else 0f, lastPositionAt)
                .build(),
        )
    }

    private var lastPosition = 0L
    private var lastPositionAt = 0L
    private var lastRate = 0f

    private fun expectedPosition(): Long =
        lastPosition + ((SystemClock.elapsedRealtime() - lastPositionAt) * lastRate).toLong()

    private fun buildNotification(ui: PlayerUi): Notification {
        val playPause = if (ui.playing) {
            action(R.drawable.ic_pause, "Pause", PlayerActionReceiver.PLAY_PAUSE)
        } else {
            action(R.drawable.ic_play, "Play", PlayerActionReceiver.PLAY_PAUSE)
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(ui.title.ifEmpty { "MorphPlayer" })
            .setContentText(listOfNotNull(ui.artist, ui.album).joinToString(" · ").ifEmpty { ui.position ?: "" })
            .setLargeIcon(ui.cover)
            .setContentIntent(openAppIntent())
            .setDeleteIntent(PlayerActionReceiver.pendingIntent(this, PlayerActionReceiver.DISMISSED))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(ui.playing)
            .addAction(action(R.drawable.ic_previous, "Previous", PlayerActionReceiver.PREVIOUS))
            .addAction(playPause)
            .addAction(action(R.drawable.ic_next, "Next", PlayerActionReceiver.NEXT))
            .addAction(action(R.drawable.ic_close, "Stop", PlayerActionReceiver.STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun action(icon: Int, title: String, what: String) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), title, PlayerActionReceiver.pendingIntent(this, what)).build()

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_PLAYER).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
