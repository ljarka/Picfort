package com.github.ljarka.picfort.ui.join

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val JOIN = "picfort://join"

/** What `java.net.URLEncoder` left as it is: links look the same as before this code was shared. */
private val PLAIN = (('a'..'z') + ('A'..'Z') + ('0'..'9') + listOf('.', '-', '*', '_')).toSet()
private val ESCAPED = Regex("(%[0-9A-Fa-f]{2})+")

/**
 * `picfort://join?server=<Picfort URL>&code=<one-time code>` (T-148, ADR 0026): what the family
 * QR code holds. The system camera opens it in Picfort too (an intent filter on Android, a URL type on iOS).
 */
data class JoinLink(val server: String, val code: String) {
    override fun toString(): String = "$JOIN?server=${encode(server)}&code=${encode(code)}"

    companion object {
        /** The link in [text] (a scanned QR or what opened the app), or null when it isn't one. */
        fun parse(text: String?): JoinLink? {
            val link = text?.trim()?.substringBefore('#') ?: return null
            if (!link.substringBefore('?').removeSuffix("/").equals(JOIN, ignoreCase = true)) return null
            val query = link.substringAfter('?', "").split('&').mapNotNull { part ->
                val at = part.indexOf('=')
                if (at <= 0) null else part.substring(0, at) to decode(part.substring(at + 1))
            }.toMap()
            val server = query["server"]?.trim().orEmpty()
            val code = query["code"]?.trim().orEmpty()
            if (code.isEmpty() || !(server.startsWith("http://") || server.startsWith("https://"))) return null
            return JoinLink(server.trimEnd('/'), code)
        }

        private fun encode(value: String) = value.encodeToByteArray().joinToString("") { byte ->
            val char = byte.toInt().toChar()
            if (char in PLAIN) "$char" else "%" + byte.toUByte().toString(16).uppercase().padStart(2, '0')
        }

        private fun decode(value: String) = ESCAPED.replace(value.replace('+', ' ')) { escaped ->
            val bytes = escaped.value.split('%').drop(1).map { it.toInt(16).toByte() }
            bytes.toByteArray().decodeToString()
        }
    }
}

/** A join link that opened the app, waiting for the setup screen (or ignored once signed in). One for the whole app. */
class PendingJoinLink {
    private val _link = MutableStateFlow<JoinLink?>(null)
    val link: StateFlow<JoinLink?> = _link.asStateFlow()

    fun offer(link: JoinLink) {
        _link.value = link
    }

    /** The link, once: the setup screen takes it. */
    fun take(): JoinLink? = _link.value.also { _link.value = null }
}
