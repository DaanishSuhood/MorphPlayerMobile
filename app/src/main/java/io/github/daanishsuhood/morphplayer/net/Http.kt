package io.github.daanishsuhood.morphplayer.net

import io.github.daanishsuhood.morphplayer.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Small HTTP helpers for update checks and playlists on web servers. */
object Http {
    val userAgent = "MorphPlayerMobile/${BuildConfig.VERSION_NAME}"

    fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
        }

    /** The body of [url] as text, refusing anything over [maxBytes]. */
    fun getText(url: String, maxBytes: Int = 5 shl 20, accept: String? = null): String {
        val connection = open(url)
        try {
            if (accept != null) connection.setRequestProperty("Accept", accept)
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from $url")
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > maxBytes) throw IOException("$url is larger than expected")
                }
                return out.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}
