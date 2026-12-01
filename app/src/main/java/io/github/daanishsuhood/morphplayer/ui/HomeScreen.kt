package io.github.daanishsuhood.morphplayer.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.daanishsuhood.morphplayer.MorphApp
import io.github.daanishsuhood.morphplayer.Navigator
import io.github.daanishsuhood.morphplayer.R
import io.github.daanishsuhood.morphplayer.Screen
import io.github.daanishsuhood.morphplayer.data.Drive
import io.github.daanishsuhood.morphplayer.data.MediaFiles
import io.github.daanishsuhood.morphplayer.data.Storage
import io.github.daanishsuhood.morphplayer.data.StorageAccess
import io.github.daanishsuhood.morphplayer.data.formatTime
import io.github.daanishsuhood.morphplayer.net.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val FOLDERS_SHOWN = 8

@Composable
fun HomeScreen(nav: Navigator) {
    val context = LocalContext.current
    val app = MorphApp.instance
    var drives by remember { mutableStateOf(emptyList<Drive>()) }
    var access by remember { mutableStateOf(Storage.access(context)) }
    // Bumped to look again: back from another app, or a drive plugged in.
    var looks by remember { mutableIntStateOf(0) }
    var allFolders by rememberSaveable { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun refresh() {
        drives = Storage.drives(context)
        access = Storage.access(context)
        looks++
    }

    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }

    // A memory card or USB drive put in or taken out while the home screen is showing.
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    val askForMedia = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    val folders by produceState(emptyList<io.github.daanishsuhood.morphplayer.data.MediaFolder>(), access, looks) {
        val found = if (access == StorageAccess.None) emptyList() else withContext(Dispatchers.IO) { Storage.mediaFolders(context) }
        value = found
        refreshing = false
    }

    // Pulled down: Android's media index can be minutes (or a restart) behind files copied onto the phone, so
    // look through the storage for files it's missing, wait for it to take them in, then list the folders again.
    fun pullToRefresh() {
        if (access == StorageAccess.None) return
        refreshing = true
        scope.launch {
            val roots = withContext(Dispatchers.IO) { Storage.drives(context).map { it.root } }
            withContext(Dispatchers.IO) { Storage.updateMediaIndex(context, roots, maxDepth = 8) }
            refresh() // the folder list clears `refreshing` once it has been read again
        }
    }
    val stateVersion by app.state.changes.collectAsState()
    val continueWatching = remember(stateVersion, access, looks) {
        if (access == StorageAccess.None) emptyList()
        else app.state.resumeEntries().filter { File(it.first).exists() }.take(15)
    }
    val streams = remember(stateVersion) { app.state.streams().take(5) }
    val update by Updates.available.collectAsState()

    Column(Modifier.fillMaxSize()) {
        TopBar(
            title = "MorphPlayer",
            actions = {
                IconButton(onClick = { nav.push(Screen.Settings) }) {
                    Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings", tint = Fg)
                }
            },
        )
        PullToRefresh(refreshing = refreshing, onRefresh = ::pullToRefresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                update?.let { release ->
                    item {
                        Notice(
                            text = "MorphPlayer ${release.version} is out. You have ${Updates.currentVersion}.",
                            button = "Update",
                            onClick = { nav.push(Screen.Settings) },
                        )
                    }
                }

                when (access) {
                    StorageAccess.None -> item {
                        Notice(
                            text = "MorphPlayer needs permission to show the videos and music on your phone.",
                            button = "Allow access",
                            onClick = { askForMedia.launch(Storage.mediaPermissions) },
                        )
                    }
                    StorageAccess.MediaOnly -> item {
                        Notice(
                            text = "Subtitle files beside your videos are hidden until MorphPlayer has All files access.",
                            button = "Allow",
                            onClick = { Storage.allFilesAccessIntent(context)?.let(context::startActivity) },
                        )
                    }
                    StorageAccess.Full -> {}
                }

                if (continueWatching.isNotEmpty()) {
                    item { SectionTitle("Continue watching") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(continueWatching, key = { it.first }) { (path, point) ->
                                val file = File(path)
                                ResumeCard(
                                    title = file.nameWithoutExtension,
                                    detail = "${formatTime(point.timeMs)} of ${formatTime(point.lengthMs)}",
                                    icon = if (MediaFiles.isAudio(file.name)) R.drawable.ic_music else R.drawable.ic_movie,
                                    progress = if (point.lengthMs > 0) point.timeMs.toFloat() / point.lengthMs else 0f,
                                    onClick = {
                                        // The rest of its folder plays on after it, as when opened from the folder.
                                        val folder = file.parentFile?.listFiles()
                                            ?.filter { it.isFile && MediaFiles.isMedia(it.name) }
                                            ?.sortedWith(compareBy(MediaFiles.naturalOrder) { it.name })
                                            ?.takeIf { list -> list.any { it.path == file.path } }
                                            ?: listOf(file)
                                        app.player.playFiles(folder, folder.indexOfFirst { it.path == file.path }.coerceAtLeast(0))
                                        nav.openPlayer()
                                    },
                                )
                            }
                        }
                    }
                }

                if (folders.isNotEmpty()) {
                    item { SectionTitle("Folders with videos and music") }
                    val shown = if (allFolders) folders else folders.take(FOLDERS_SHOWN)
                    items(shown, key = { "folder:" + it.folder.path }) { folder ->
                        ListRow(
                            title = folder.folder.name,
                            subtitle = listOfNotNull(
                                folder.videos.takeIf { it > 0 }?.let { if (it == 1) "1 video" else "$it videos" },
                                folder.songs.takeIf { it > 0 }?.let { if (it == 1) "1 song" else "$it songs" },
                            ).joinToString(" · ") + "  ·  " + shortPath(folder.folder),
                            icon = R.drawable.ic_folder,
                            iconTint = Accent,
                            onClick = { nav.push(Screen.Browser(folder.folder.path, folder.folder.name)) },
                        )
                    }
                    if (folders.size > FOLDERS_SHOWN) {
                        item {
                            TextButton(onClick = { allFolders = !allFolders }, modifier = Modifier.padding(start = 8.dp)) {
                                Text(if (allFolders) "Show fewer" else "Show all ${folders.size} folders", color = Accent)
                            }
                        }
                    }
                }

                if (access != StorageAccess.None && drives.isNotEmpty()) {
                    item { SectionTitle("Storage") }
                    items(drives, key = { "drive:" + it.root.path }) { drive ->
                        ListRow(
                            title = drive.name,
                            subtitle = if (drive.removable) "Browse every folder on it" else "Browse every folder",
                            icon = if (drive.removable) R.drawable.ic_drive else R.drawable.ic_phone,
                            iconTint = Accent,
                            onClick = { nav.push(Screen.Browser(drive.root.path, drive.name)) },
                        )
                    }
                }

                item { SectionTitle("Streams") }
                item {
                    ListRow(
                        title = "Open a stream",
                        subtitle = "Paste an address: HLS, M3U or PLS playlists, web video, rtsp:// cameras",
                        icon = R.drawable.ic_add,
                        iconTint = Accent,
                        onClick = { nav.push(Screen.Streams) },
                    )
                }
                items(streams, key = { "stream:" + it.url }) { stream ->
                    ListRow(
                        title = stream.title,
                        subtitle = stream.url,
                        icon = R.drawable.ic_link,
                        onClick = {
                            app.player.playLocation(stream.url, rememberStream = true)
                            nav.openPlayer()
                        },
                    )
                }
                item { NavigationBarSpace() }
            }
        }
    }
}

/** "/storage/emulated/0/Movies/Films" as "Movies/Films": the storage prefix says nothing to most people. */
private fun shortPath(folder: File): String {
    val path = folder.path
    val match = Regex("^/storage/(?:emulated/\\d+|[^/]+)/?").find(path) ?: return path
    return path.substring(match.range.last + 1).ifEmpty { "Top folder" }
}

@Composable
private fun Notice(text: String, button: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Raised)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Fg, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Button(onClick = onClick) { Text(button) }
    }
}

@Composable
private fun ResumeCard(title: String, detail: String, icon: Int, progress: Float, onClick: () -> Unit) {
    Column(
        Modifier
            .width(180.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Raised)
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, color = Fg, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(40.dp))
        Text(detail, color = FgDim, fontSize = 12.sp, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        ProgressLine(progress)
    }
}
