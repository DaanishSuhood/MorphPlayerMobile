package io.github.daanishsuhood.morphplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.Navigator
import io.github.daanishsuhood.morphplayer.R
import io.github.daanishsuhood.morphplayer.Screen
import io.github.daanishsuhood.morphplayer.data.MediaFiles
import io.github.daanishsuhood.morphplayer.data.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private enum class EntryKind { Folder, Video, Audio, Playlist }

private data class Entry(val file: File, val kind: EntryKind)

/** Folders first, then videos, music and playlists, in natural order. Hidden files and everything else are left out. */
private fun listEntries(folder: File): List<Entry>? {
    val files = folder.listFiles() ?: return null
    return files
        .filter { !it.isHidden }
        .mapNotNull { file ->
            when {
                file.isDirectory -> Entry(file, EntryKind.Folder)
                MediaFiles.isVideo(file.name) -> Entry(file, EntryKind.Video)
                MediaFiles.isAudio(file.name) -> Entry(file, EntryKind.Audio)
                MediaFiles.isPlaylist(file.name) -> Entry(file, EntryKind.Playlist)
                else -> null
            }
        }
        .sortedWith(compareBy<Entry> { it.kind != EntryKind.Folder }.thenBy(MediaFiles.naturalOrder) { it.file.name })
}

@Composable
fun BrowserScreen(folder: File, title: String, nav: Navigator) {
    val app = MorphApp.instance
    // null while reading; a failure when the folder can't be read.
    val entries by produceState<Result<List<Entry>>?>(null, folder) {
        value = withContext(Dispatchers.IO) {
            listEntries(folder)?.let { Result.success(it) } ?: Result.failure(Exception("unreadable"))
        }
    }
    val stateVersion by app.state.changes.collectAsState()

    Column(Modifier.fillMaxSize()) {
        TopBar(title = title, subtitle = folder.path, onBack = { nav.pop() })
        val result = entries
        when {
            result == null -> {}
            result.isFailure -> EmptyMessage("This folder can't be read. If it's on a memory card or USB drive, check that it's still in.")
            result.getOrThrow().isEmpty() -> EmptyMessage("No videos or music here.")
            else -> {
                val list = result.getOrThrow()
                LazyColumn(Modifier.fillMaxSize()) {
                    items(list, key = { it.file.path }) { entry ->
                        val resume = remember(stateVersion, entry) {
                            if (entry.kind == EntryKind.Video || entry.kind == EntryKind.Audio) app.state.resumePoint(entry.file.absolutePath) else null
                        }
                        ListRow(
                            title = entry.file.name,
                            subtitle = resume?.let { "Resumes at ${formatTime(it.timeMs)} of ${formatTime(it.lengthMs)}" },
                            subtitleColor = Accent,
                            icon = when (entry.kind) {
                                EntryKind.Folder -> R.drawable.ic_folder
                                EntryKind.Video -> R.drawable.ic_movie
                                EntryKind.Audio -> R.drawable.ic_music
                                EntryKind.Playlist -> R.drawable.ic_playlist
                            },
                            iconTint = if (entry.kind == EntryKind.Folder) Accent else FgDim,
                            onClick = {
                                when (entry.kind) {
                                    EntryKind.Folder -> nav.push(Screen.Browser(entry.file.path, entry.file.name))
                                    EntryKind.Playlist -> {
                                        app.player.playLocation(entry.file.absolutePath, rememberStream = false)
                                        nav.openPlayer()
                                    }
                                    else -> {
                                        // The folder's media is the playlist, starting here.
                                        val media = list.filter { it.kind == EntryKind.Video || it.kind == EntryKind.Audio }
                                        app.player.playFiles(media.map { it.file }, media.indexOf(entry))
                                        nav.openPlayer()
                                    }
                                }
                            },
                        )
                    }
                    item { NavigationBarSpace() }
                }
            }
        }
    }
}
