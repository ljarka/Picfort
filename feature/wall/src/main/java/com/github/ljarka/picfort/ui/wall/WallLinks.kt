package com.github.ljarka.picfort.ui.wall

import android.content.Context
import android.provider.Settings
import java.io.InputStream
import java.net.URI

/** The same rule as the server's `wall_links.first_url` (T-147): first http(s) URL, sentence punctuation dropped. */
private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
private const val TRAILING_PUNCTUATION = ".,!?;:)]}…»”"

/** Every URL in [text] with its position, for clickable links in a post. */
internal fun urlsIn(text: String): List<IntRange> = URL_REGEX.findAll(text).map { match ->
    val trimmed = match.value.trimEnd { it in TRAILING_PUNCTUATION }
    match.range.first until match.range.first + trimmed.length
}.filter { !it.isEmpty() }.toList()

/** The URL that will get a preview: the first one in [text], or null. */
internal fun firstUrl(text: String?): String? = text?.let { t -> urlsIn(t).firstOrNull()?.let { t.substring(it) } }

/** "kuchnia.example.com" from a URL, without `www.`/`m.`; the URL itself when it has no host. */
internal fun linkDomain(url: String): String =
    runCatching { URI(url).host }.getOrNull()?.removePrefix("www.")?.removePrefix("m.")?.takeIf { it.isNotBlank() }
        ?: url

/**
 * A video whose thumbnail is landscape: YouTube, except Shorts. These get a full-width 16:9 card;
 * reels and TikToks (portrait) keep the tall thumbnail next to the title.
 */
internal fun isWideVideoUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    val host = uri.host?.lowercase() ?: return false
    val path = uri.path.orEmpty()
    return when {
        host == "youtu.be" -> true
        host == "youtube.com" || host.endsWith(".youtube.com") -> !path.startsWith("/shorts")
        else -> false
    }
}

/** [text] without [url] and the spaces around it, for ✕ on the link being written. */
internal fun withoutUrl(text: String, url: String): String {
    val at = text.indexOf(url)
    if (at < 0) return text
    return (text.substring(0, at).trimEnd() + " " + text.substring(at + url.length).trimStart()).trim()
}

/** GIF files start with "GIF87a" or "GIF89a". */
internal fun isGif(header: ByteArray): Boolean = header.size >= 4 &&
    header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() &&
    header[2] == 'F'.code.toByte() && header[3] == '8'.code.toByte()

/** "Remove animations" in the system settings: GIFs then show their first frame (T-147). */
internal fun animationsOff(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** At most [limit] bytes from the stream (`readNBytes` needs API 33). */
internal fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}
