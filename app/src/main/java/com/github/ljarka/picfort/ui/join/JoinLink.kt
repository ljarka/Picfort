package com.github.ljarka.picfort.ui.join

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val SCHEME = "picfort"
private const val HOST = "join"

/**
 * `picfort://join?server=<Picfort URL>&code=<one-time code>` (T-148, ADR 0026): what the family
 * QR code holds. The system camera opens it in Picfort too (intent filter on `MainActivity`).
 */
data class JoinLink(val server: String, val code: String) {
    override fun toString(): String = "$SCHEME://$HOST?server=${encode(server)}&code=${encode(code)}"

    companion object {
        /** The link in [text] (a scanned QR or an intent's data), or null when it isn't one. */
        fun parse(text: String?): JoinLink? {
            val uri = text?.trim()?.let { runCatching { URI(it) }.getOrNull() } ?: return null
            if (!uri.scheme.equals(SCHEME, ignoreCase = true) || !uri.host.equals(HOST, ignoreCase = true)) return null
            val query = uri.rawQuery?.split('&').orEmpty().mapNotNull { part ->
                val at = part.indexOf('=')
                if (at <= 0) null else part.substring(0, at) to decode(part.substring(at + 1))
            }.toMap()
            val server = query["server"]?.trim().orEmpty()
            val code = query["code"]?.trim().orEmpty()
            if (code.isEmpty() || !(server.startsWith("http://") || server.startsWith("https://"))) return null
            return JoinLink(server.trimEnd('/'), code)
        }

        private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())

        private fun decode(value: String) = runCatching {
            URLDecoder.decode(value, Charsets.UTF_8.name())
        }.getOrDefault("")
    }
}

/** A join link that opened the app, waiting for the setup screen (or ignored once signed in). */
@Singleton
class PendingJoinLink @Inject constructor() {
    private val _link = MutableStateFlow<JoinLink?>(null)
    val link: StateFlow<JoinLink?> = _link.asStateFlow()

    fun offer(link: JoinLink) {
        _link.value = link
    }

    /** The link, once: the setup screen takes it. */
    fun take(): JoinLink? = _link.value.also { _link.value = null }
}
