package com.github.ljarka.picfort.ui.init

import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.network.isLocalNetworkHost
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily

/** What the setup screen is doing right now. */
enum class SetupStep(val label: String) {
    Idle(""),
    Joining("Joining the family…"),
    CheckingImmich("Connecting to Immich…"),
    SigningIn("Signing in…"),
    CheckingPicfort("Checking the Picfort server…"),
    ConnectingServers("Connecting the other servers…"),
    Done(""),
}

/** A server from the family invite (T-148), e.g. the school journal; untick to skip it. */
data class JoinServerChoice(
    val id: String,
    val label: String,
    val url: String,
    val key: String,
    val selected: Boolean = true,
)

/** The family invite this phone is joining with (T-148): the addresses come from it. */
data class JoinInvite(
    val picfortServer: String,
    val servers: List<JoinServerChoice> = emptyList(),
    val immichHomeUrl: String = "",
)

/**
 * Everything needed to start (T-058): Immich address and login, and the optional Picfort server,
 * on one screen. [signedIn]: Immich is done and only the Picfort server is left (it failed).
 */
data class SetupUi(
    val immichAddress: String = "",
    val email: String = "",
    val password: String = "",
    val picfortAddress: String = "",
    val picfortApiKey: String = "",
    val showApiKey: Boolean = false,
    /** False when a Picfort server is already set (logged out later): the section isn't shown. */
    val askPicfort: Boolean = true,
    val step: SetupStep = SetupStep.Idle,
    val signedIn: Boolean = false,
    val immichError: String? = null,
    val loginError: String? = null,
    val picfortError: String? = null,
    /**
     * The Picfort server answered and is saved, but it has a problem of its own ([picfortError] says
     * which and how to fix it, T-086): Try again after fixing, or Continue anyway.
     */
    val picfortSavedWithProblem: Boolean = false,
    /** Joining with a QR code (T-148): Immich and Picfort come from the invite. */
    val invite: JoinInvite? = null,
    val joinError: String? = null,
    /** The server in the QR code didn't answer, so its code is still good: Try again without scanning. */
    val unansweredLink: JoinLink? = null,
    /** A server from the invite didn't connect (Picfort is done): Try again, or Continue without it. */
    val serverError: String? = null,
    /**
     * On an iPhone (ADR 0028): only the family's features, so the Picfort server isn't optional. Photos and the
     * QR code for others are on Android.
     */
    val familyOnly: Boolean = false,
) {
    val busy: Boolean get() = step != SetupStep.Idle && step != SetupStep.Done
    val canConnect: Boolean
        get() = !busy &&
            (signedIn || (immichAddress.isNotBlank() && email.isNotBlank() && password.isNotEmpty())) &&
            !(familyOnly && picfortAddress.isBlank())
}

/** The Picfort server usually runs on the same computer as Immich, on port 5000 (docker/example.env). */
fun picfortSuggestion(immichTarget: String?): String? {
    val address = immichTarget?.substringAfter("://")?.substringBefore('/')?.substringAfterLast('@') ?: return null
    val host = if (address.startsWith("[")) address.substringBefore(']') + "]" else address.substringBefore(':')
    return if (isLocalNetworkHost(host)) "$host:5000" else null
}

/** [s] filled in from a redeemed invite: Immich and Picfort addresses, key, and the known servers. */
fun joinedState(s: SetupUi, link: JoinLink, joined: JoinedFamily, known: Set<JoinableServer>): SetupUi {
    val labels = known.associate { it.id to it.label }
    val servers = joined.servers.mapNotNull { (id, server) ->
        labels[id]?.let { JoinServerChoice(id, it, server.url, server.key) }
    }.sortedBy { it.label }
    return s.copy(
        step = SetupStep.Idle,
        joinError = null,
        unansweredLink = null,
        immichAddress = if (s.signedIn) s.immichAddress else joined.immichUrl,
        immichError = null,
        picfortAddress = link.server,
        picfortApiKey = joined.apiKey,
        picfortError = null,
        askPicfort = true,
        invite = JoinInvite(link.server, servers, if (s.signedIn) "" else joined.immichHomeUrl),
    )
}
