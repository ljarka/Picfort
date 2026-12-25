package com.github.ljarka.picfort.ui.wall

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

/** Scheme, whoever signs in, then the host (1) and the path (2). */
private val HOST_AND_PATH =
    Regex("""^[a-z][a-z0-9+.-]*://(?:[^/?#@]*@)?([^/?#:\s]+)(?::\d*)?([^?#]*)""", RegexOption.IGNORE_CASE)

/** "kuchnia.example.com" from a URL, without `www.`/`m.`; the URL itself when it has no host. */
internal fun linkDomain(url: String): String =
    HOST_AND_PATH.find(url)?.groupValues?.get(1)?.removePrefix("www.")?.removePrefix("m.")?.takeIf { it.isNotBlank() }
        ?: url

/**
 * A video whose thumbnail is landscape: YouTube, except Shorts. These get a full-width 16:9 card;
 * reels and TikToks (portrait) keep the tall thumbnail next to the title.
 */
internal fun isWideVideoUrl(url: String): Boolean {
    val (host, path) = HOST_AND_PATH.find(url)?.destructured ?: return false
    return when {
        host.equals("youtu.be", ignoreCase = true) -> true

        host.equals("youtube.com", ignoreCase = true) || host.endsWith(".youtube.com", ignoreCase = true) ->
            !path.startsWith("/shorts")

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
fun isGif(header: ByteArray): Boolean = header.size >= 4 &&
    header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() &&
    header[2] == 'F'.code.toByte() && header[3] == '8'.code.toByte()
