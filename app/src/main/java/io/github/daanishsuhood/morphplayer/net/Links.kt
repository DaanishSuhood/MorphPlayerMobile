package io.github.daanishsuhood.morphplayer.net

/** Stream addresses: the ones typed in, and the ones found in text shared from another app. */
object Links {
    private val schemes = setOf("http", "https", "rtsp", "rtsps", "rtmp", "rtmps", "rtp", "udp", "mms", "mmsh", "srt")
    private val inText = Regex("""\b(?:https?|rtsps?|rtmps?|rtp|udp|mmsh?|srt)://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    /** A network address LibVLC can play: never a file:// or javascript: one. */
    fun isStreamAddress(url: String): Boolean {
        if (url.length > 4096 || url.any { it.isWhitespace() }) return false
        val scheme = url.substringBefore("://", "").lowercase()
        return scheme in schemes && url.length > scheme.length + 3
    }

    /**
     * The first stream address in shared text. Apps share "Watch this: https://… (via SomeApp)", so the address
     * is picked out, without the punctuation that often ends a sentence after it.
     */
    fun findIn(text: String): String? =
        inText.find(text)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';', ':')?.takeIf(::isStreamAddress)
}
