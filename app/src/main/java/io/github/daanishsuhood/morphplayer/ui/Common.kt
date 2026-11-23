package io.github.daanishsuhood.morphplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.R
import io.github.daanishsuhood.morphplayer.player.PlayerUi

/** The bar at the top of a screen: Back (except at home), the title, and any buttons. */
@Composable
fun TopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(64.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), contentDescription = "Back", tint = Fg) }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = FgDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** A row in a list: an icon, a title and a line under it, tapped (and optionally held). */
@Composable
fun ListRow(
    title: String,
    icon: Int? = null,
    subtitle: String? = null,
    subtitleColor: androidx.compose.ui.graphics.Color? = null,
    iconTint: androidx.compose.ui.graphics.Color? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            leading != null -> leading()
            icon != null -> Icon(painterResource(icon), contentDescription = null, tint = iconTint ?: FgDim, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Fg, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, color = subtitleColor ?: FgDim, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

/** A message in the middle of an empty screen. */
@Composable
fun EmptyMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = FgDim, fontSize = 15.sp)
    }
}

/** What's playing, below the other screens while music plays on: tap it for the player. */
@Composable
fun MiniPlayer(ui: PlayerUi, onOpen: () -> Unit) {
    val player = MorphApp.instance.player
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().background(palette.panel).windowInsetsPadding(WindowInsets.navigationBars)) {
        ProgressLine(if (ui.lengthMs > 0) ui.timeMs.toFloat() / ui.lengthMs else 0f)
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val cover = ui.cover
            if (cover != null) {
                Image(
                    cover.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)),
                )
            } else {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(palette.raised), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (ui.isAudio) R.drawable.ic_music else R.drawable.ic_movie), null, tint = Accent)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(ui.title, color = Fg, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = ui.artist ?: ui.position
                if (line != null) Text(line, color = FgDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { player.togglePause() }) {
                Icon(painterResource(if (ui.playing) R.drawable.ic_pause else R.drawable.ic_play), if (ui.playing) "Pause" else "Play", tint = Fg)
            }
            if (ui.playlist.size > 1) {
                IconButton(onClick = { player.next() }) { Icon(painterResource(R.drawable.ic_next), "Next", tint = Fg) }
            }
            IconButton(onClick = { player.stop() }) { Icon(painterResource(R.drawable.ic_close), "Stop", tint = FgDim) }
        }
    }
}

/** Space at the end of a list, so its last row clears the navigation bar. */
@Composable
fun NavigationBarSpace() {
    Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars).height(8.dp))
}
