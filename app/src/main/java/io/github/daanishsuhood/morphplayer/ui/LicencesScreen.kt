package io.github.daanishsuhood.morphplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.daanishsuhood.morphplayer.data.Notices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val spaces = Regex("""\s+""")

/** MorphPlayer's MIT licence and the third-party notices (LibVLC's LGPL among them), from the copies bundled in the APK. */
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val blocks by produceState(emptyList<Notices.Block>()) {
        value = withContext(Dispatchers.IO) { Notices.load(context) }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Open-source licences", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(blocks) { block ->
                when (block) {
                    is Notices.Block.Heading ->
                        Text(block.text, color = Fg, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                    is Notices.Block.Paragraph ->
                        Text(block.text, color = Fg, fontSize = 14.sp, lineHeight = 20.sp)
                    // The licences are laid out for 72-column screens, which would wrap badly on a phone: reflow them.
                    is Notices.Block.Preformatted ->
                        Text(block.text.trim().replace(spaces, " "), color = Fg, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
            item { NavigationBarSpace() }
        }
    }
}
