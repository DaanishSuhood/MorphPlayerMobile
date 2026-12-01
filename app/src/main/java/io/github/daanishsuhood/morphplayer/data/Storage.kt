package io.github.daanishsuhood.morphplayer.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/** A place to browse: the phone's own storage, a memory card or a USB drive. */
data class Drive(val name: String, val root: File, val removable: Boolean)

/** A folder holding videos or music, as Android's media index knows it. */
data class MediaFolder(val folder: File, val videos: Int, val songs: Int, val newestMs: Long)

/** How much of the storage MorphPlayer can see. */
enum class StorageAccess {
    /** Every file, so subtitle files beside videos are found too. */
    Full,

    /** Videos and music only. Android hides other files, subtitles among them. */
    MediaOnly,

    /** Nothing yet: the permission hasn't been given. */
    None,
}

object Storage {
    /** The runtime permissions that show videos and music. */
    val mediaPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    fun access(context: Context): StorageAccess {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return StorageAccess.Full
        val media = mediaPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        return when {
            !media -> StorageAccess.None
            // Before Android 11 the storage permission covers every file.
            Build.VERSION.SDK_INT < 30 -> StorageAccess.Full
            else -> StorageAccess.MediaOnly
        }
    }

    /** The settings screen for "All files access", or null before Android 11, where it isn't needed. */
    fun allFilesAccessIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < 30) return null
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
        )
        return candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
    }

    /** Mounted storage: the phone's own first, then memory cards and USB drives. */
    fun drives(context: Context): List<Drive> {
        val drives = mutableListOf<Drive>()
        val manager = context.getSystemService(StorageManager::class.java)
        for (volume in manager?.storageVolumes.orEmpty()) {
            val state = volume.state
            if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
            val root = directoryOf(volume) ?: continue
            val name = volume.getDescription(context)?.takeIf { it.isNotBlank() }
                ?: if (volume.isRemovable) "Memory card or USB drive" else "Phone storage"
            drives += Drive(if (volume.isPrimary) "Phone storage" else name, root, volume.isRemovable)
        }
        return drives.sortedBy { it.removable }
    }

    private fun directoryOf(volume: StorageVolume): File? {
        if (Build.VERSION.SDK_INT >= 30) return volume.directory
        // Before Android 11 the path is only reachable through a hidden method.
        return try {
            val path = StorageVolume::class.java.getMethod("getPath").invoke(volume) as? String
            path?.let(::File)
        } catch (_: ReflectiveOperationException) {
            null
        }
    }

    /**
     * Every folder that holds videos or music, newest first, from Android's media index. On a phone, media is
     * spread over Camera, Download, WhatsApp, Telegram and more; this finds them without browsing for them.
     */
    fun mediaFolders(context: Context): List<MediaFolder> {
        data class Count(var videos: Int = 0, var songs: Int = 0, var newest: Long = 0)
        val counts = HashMap<String, Count>()
        fun scan(uri: Uri, isVideo: Boolean) {
            @Suppress("DEPRECATION") // DATA is still the only way to a file's path, and reading it is allowed.
            val columns = arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_MODIFIED)
            try {
                context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(0) ?: continue
                        val parent = path.substringBeforeLast('/', "")
                        if (parent.isEmpty()) continue
                        val count = counts.getOrPut(parent) { Count() }
                        if (isVideo) count.videos++ else count.songs++
                        count.newest = maxOf(count.newest, cursor.getLong(1) * 1000)
                    }
                }
            } catch (_: Exception) {
                // No permission yet, or a media index that's being rebuilt: show nothing rather than fail.
            }
        }
        scan(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isVideo = true)
        scan(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, isVideo = false)
        return counts
            .map { (path, count) -> MediaFolder(File(path), count.videos, count.songs, count.newest) }
            .filter { it.folder.isDirectory }
            .sortedByDescending { it.newestMs }
    }

    /**
     * Brings Android's media index up to date under [roots], down to [maxDepth] folders below them: files copied in
     * that it hasn't noticed yet are added, and files deleted behind its back are dropped. Android catches up by
     * itself eventually (sometimes only after a restart); a pull to refresh shouldn't have to wait for that.
     * Returns once the index has taken the changes in, or after a few seconds. Call it off the main thread.
     */
    suspend fun updateMediaIndex(context: Context, roots: List<File>, maxDepth: Int) {
        val indexed = HashSet<String>()
        for (uri in listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)) {
            try {
                @Suppress("DEPRECATION") // MediaColumns.DATA, as above.
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) cursor.getString(0)?.let(indexed::add)
                }
            } catch (_: Exception) {
                return // No permission, or the index is being rebuilt: nothing to compare against.
            }
        }

        val onDisk = HashSet<String>()
        var budget = MAX_FOLDERS_WALKED
        fun walk(folder: File, depth: Int) {
            if (budget-- <= 0) return
            val children = folder.listFiles() ?: return
            // Android leaves folders with a .nomedia file out of the index on purpose (app caches, WhatsApp's Sent…).
            if (children.any { it.name == ".nomedia" }) return
            for (child in children) {
                if (child.name.startsWith('.')) continue
                if (child.isDirectory) {
                    // Apps' private folders can't be read anyway.
                    if (depth < maxDepth && !(child.parentFile?.name == "Android" && child.name in setOf("data", "obb"))) {
                        walk(child, depth + 1)
                    }
                } else if (MediaFiles.isMedia(child.name)) {
                    onDisk += child.path
                }
            }
        }
        roots.forEach { walk(it, 0) }

        val added = onDisk.filter { it !in indexed }
        // Only under the folders walked, and only as deep: elsewhere "not found" proves nothing.
        val removed = indexed.filter { path ->
            roots.any { root -> isWithin(path, root.path, maxDepth) } && !File(path).exists()
        }
        val changed = (added + removed).toTypedArray()
        if (changed.isEmpty()) return

        val done = CompletableDeferred<Unit>()
        val remaining = AtomicInteger(changed.size)
        MediaScannerConnection.scanFile(context.applicationContext, changed, null) { _, _ ->
            if (remaining.decrementAndGet() == 0) done.complete(Unit)
        }
        withTimeoutOrNull(INDEX_WAIT_MS) { done.await() }
    }

    /** Whether [path] is a file in [root] or at most [maxDepth] folders below it. */
    private fun isWithin(path: String, root: String, maxDepth: Int): Boolean {
        val prefix = root.trimEnd('/') + "/"
        if (!path.startsWith(prefix)) return false
        return path.substring(prefix.length).count { it == '/' } <= maxDepth
    }

    /** A cap on the folders one refresh looks through, so a huge memory card can't keep it going for minutes. */
    private const val MAX_FOLDERS_WALKED = 20_000
    private const val INDEX_WAIT_MS = 10_000L

    /**
     * The file behind a content:// address another app handed over, when MorphPlayer may read it directly: then
     * its subtitle files are found and its position is kept, as for a file opened from a folder here.
     */
    @Suppress("DEPRECATION") // MediaColumns.DATA, as above.
    fun fileFor(context: Context, uri: Uri): File? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return uri.path?.let(::File)?.takeIf { it.canRead() }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        val path = try {
            when {
                // The Files app's own documents: "primary:Movies/Film.mkv", or "1234-ABCD:Film.mkv" on a card.
                uri.authority == "com.android.externalstorage.documents" && DocumentsContract.isDocumentUri(context, uri) -> {
                    val id = DocumentsContract.getDocumentId(uri)
                    val volume = id.substringBefore(':')
                    val relative = id.substringAfter(':', "")
                    val root = if (volume.equals("primary", ignoreCase = true)) "/storage/emulated/0" else "/storage/$volume"
                    "$root/$relative"
                }
                // Anything indexed: the media index has the path.
                else -> context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }
        } catch (_: Exception) {
            null
        }
        return path?.let(::File)?.takeIf { it.isFile && it.canRead() }
    }
}
