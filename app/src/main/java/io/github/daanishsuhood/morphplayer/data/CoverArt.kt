package io.github.daanishsuhood.morphplayer.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.File

/** A song's tags and cover, for the player and the media notification. */
data class SongInfo(val title: String?, val artist: String?, val album: String?, val cover: Bitmap?)

/**
 * Reads a song's title, artist, album and cover art, as desktop MorphPlayer shows them: art embedded in the file,
 * else a cover.jpg or folder.jpg beside it.
 */
object CoverArt {
    private val folderCovers = listOf("cover", "folder", "front", "album", "albumart")
    private const val MAX_SIZE = 768

    fun read(file: File): SongInfo {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            val artist = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.takeIf { it.isNotBlank() }
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }
            val cover = retriever.embeddedPicture?.let(::decode) ?: folderCover(file)
            return SongInfo(title, artist, album, cover)
        } catch (_: Exception) {
            // A format Android's own reader doesn't know (LibVLC still plays it): the folder's cover at least.
            return SongInfo(null, null, null, folderCover(file))
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun folderCover(file: File): Bitmap? {
        val images = file.parentFile?.listFiles()?.filter {
            it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png")
        }.orEmpty()
        val picked = folderCovers.firstNotNullOfOrNull { name -> images.firstOrNull { it.nameWithoutExtension.equals(name, ignoreCase = true) } }
            ?: return null
        return try { decode(picked.readBytes()) } catch (_: Exception) { null }
    }

    /** Decodes at no more than [MAX_SIZE] pixels a side: a 3000-pixel scan would only waste memory. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIZE || bounds.outHeight / (sample * 2) >= MAX_SIZE) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
