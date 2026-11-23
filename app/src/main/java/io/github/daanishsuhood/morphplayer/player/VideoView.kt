package io.github.daanishsuhood.morphplayer.player

import android.content.Context
import android.graphics.PixelFormat
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout

/**
 * The surfaces LibVLC draws into: the video, and the subtitles on a transparent surface above it.
 *
 * Both fill this view, and the player screen gives this view the video's shape. LibVLC's own VLCVideoLayout
 * sizes the surface itself, from the sizes the decoder reports, and on some hardware decoders (Amlogic TV boxes
 * among them, as MorphPlayerTV found) those are wrong for films with black bars: the picture came out zoomed,
 * with the bars gone. Placing it here also lets the player zoom and stretch it.
 */
class VideoView(context: Context) : FrameLayout(context) {
    val video = SurfaceView(context)
    val subtitles = SurfaceView(context).apply {
        setZOrderMediaOverlay(true)
        holder.setFormat(PixelFormat.TRANSLUCENT)
    }

    init {
        setBackgroundColor(0xFF000000.toInt())
        // Touches and keys belong to the Compose layers above, never to the video.
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        val fill = { LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT) }
        addView(video, fill())
        addView(subtitles, fill())
    }
}
