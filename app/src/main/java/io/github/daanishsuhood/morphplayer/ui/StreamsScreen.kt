package io.github.daanishsuhood.morphplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.Navigator
import io.github.daanishsuhood.morphplayer.R
import io.github.daanishsuhood.morphplayer.net.Links

@Composable
fun StreamsScreen(nav: Navigator) {
    val app = MorphApp.instance
    var address by rememberSaveable { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val stateVersion by app.state.changes.collectAsState()
    val streams = remember(stateVersion) { app.state.streams() }
    val field = remember { FocusRequester() }
    @Suppress("DEPRECATION") // The new clipboard API is suspend-only; this one reads plain text simply.
    val clipboard = LocalClipboardManager.current
    val palette = LocalPalette.current

    fun play(url: String) {
        val trimmed = url.trim()
        val link = if (Links.isStreamAddress(trimmed)) trimmed else Links.findIn(trimmed)
        if (link == null) {
            problem = "That doesn't look like a stream address. It should start with http://, https://, rtsp:// or similar."
            return
        }
        problem = null
        app.player.playLocation(link, rememberStream = true)
        nav.openPlayer()
    }

    // The clipboard is read only when Paste is tapped: reading it unasked shows Android's "pasted" warning.
    LaunchedEffect(Unit) {
        try { field.requestFocus() } catch (_: IllegalStateException) {}
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(title = "Open a stream", onBack = { nav.pop() })
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text("HLS (.m3u8), M3U or PLS playlists, video and audio files on the web, rtsp:// cameras.", color = FgDim, fontSize = 13.sp)
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        singleLine = true,
                        placeholder = { Text("https://…") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = { play(address) }),
                        trailingIcon = if (address.isNotEmpty()) {
                            { IconButton(onClick = { address = "" }) { Icon(painterResource(R.drawable.ic_close), "Clear", tint = FgDim) } }
                        } else null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.fgDim,
                            cursorColor = palette.accent,
                            focusedTextColor = palette.fg,
                            unfocusedTextColor = palette.fg,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(field),
                    )
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { play(address) }) { Text("Play") }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { clipboard.getText()?.text?.let { address = it.trim() } }) { Text("Paste", color = Accent) }
                    }
                    problem?.let { Text(it, color = Accent, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
                }
            }
            if (streams.isNotEmpty()) {
                item { SectionTitle("Recent  ·  hold one to remove it") }
                items(streams, key = { it.url }) { stream ->
                    ListRow(
                        title = stream.title,
                        subtitle = stream.url,
                        icon = R.drawable.ic_link,
                        onLongClick = {
                            app.state.removeStream(stream.url)
                            app.state.save()
                        },
                        onClick = { play(stream.url) },
                    )
                }
            }
            item { NavigationBarSpace() }
        }
    }
}
