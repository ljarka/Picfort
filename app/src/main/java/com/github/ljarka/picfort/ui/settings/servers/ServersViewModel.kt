package com.github.ljarka.picfort.ui.settings.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.backup.BackupSettingsStore
import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.AppScope
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.network.normalizeServerUrl
import com.github.ljarka.picfort.ui.frame.ConnectionTest
import com.github.ljarka.picfort.ui.frame.PicfortServerCheck
import com.github.ljarka.picfort.ui.init.JoinServerChoice
import com.github.ljarka.picfort.ui.join.JoinClient
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A server a feature connects to on its own (e.g. the school journal): its address or null. */
data class OtherServer(val label: String, val address: String?)

/** The QR code on screen: [link] works until [expiresAt] (epoch millis), once. */
data class InviteQr(val link: String, val expiresAt: Long)

/** A family invite scanned on Settings → Servers, waiting for the user to confirm. */
data class ScannedInvite(
    val picfortServer: String,
    val picfortApiKey: String = "",
    /** Non-empty only when the invite's Immich matches this phone's Immich. */
    val immichHomeUrl: String = "",
    /** Non-null when the invite points to a different Immich server than this phone's. */
    val immichMismatch: String? = null,
    val servers: List<JoinServerChoice> = emptyList(),
)

data class ServersUi(
    val immichAddress: String = "",
    val immichAccount: String = "",
    /** Saved Picfort server address, "" when not set. */
    val picfortSaved: String = "",
    val picfortSavedKey: String = "",
    val picfortAddress: String = "",
    val picfortApiKey: String = "",
    val picfortTest: ConnectionTest = ConnectionTest.Idle,
    val others: List<OtherServer> = emptyList(),
    val invite: InviteQr? = null,
    val inviteBusy: Boolean = false,
    val inviteError: String? = null,
    val scanned: ScannedInvite? = null,
    val scanBusy: Boolean = false,
    val scanError: String? = null,
) {
    /** The form differs from what is saved: Save is offered. */
    val picfortChanged: Boolean
        get() = picfortAddress.trim().trimEnd('/') != picfortSaved || picfortApiKey != picfortSavedKey
}

/** Settings → Servers (T-148): Immich, Picfort, the features' servers and the family invite. */
@HiltViewModel
class ServersViewModel @Inject constructor(
    private val serverUrlStore: ServerUrlStore,
    private val backupSettings: BackupSettingsStore,
    private val tokens: AccessTokenStore,
    private val frameSettings: FrameSettingsStore,
    private val picfortCheck: PicfortServerCheck,
    private val joinClient: JoinClient,
    private val joinableServers: Set<@JvmSuppressWildcards JoinableServer>,
    /** Outlives the screen, so leaving it still withdraws the invite. */
    @AppScope private val appScope: CoroutineScope,
) : ViewModel() {
    private val _state = MutableStateFlow(load(ServersUi()))
    val state: StateFlow<ServersUi> = _state.asStateFlow()

    private fun load(base: ServersUi) = base.copy(
        immichAddress = serverUrlStore.serverUrl,
        immichAccount = tokens.userEmail,
        picfortSaved = frameSettings.frameUrl,
        picfortSavedKey = frameSettings.apiKey,
        picfortAddress = frameSettings.frameUrl,
        picfortApiKey = frameSettings.apiKey,
        others = joinableServers.sortedBy { it.label }.map { OtherServer(it.label, it.current()?.url) },
    )

    /** Back on screen (e.g. from the school journal's own settings). */
    fun reload() = _state.update { s ->
        val fresh = load(s)
        // Unsaved edits stay in the form.
        if (s.picfortChanged) fresh.copy(picfortAddress = s.picfortAddress, picfortApiKey = s.picfortApiKey) else fresh
    }

    fun onPicfortAddress(value: String) = _state.update {
        it.copy(picfortAddress = value, picfortTest = ConnectionTest.Idle)
    }

    fun onPicfortApiKey(value: String) = _state.update {
        it.copy(picfortApiKey = value, picfortTest = ConnectionTest.Idle)
    }

    fun testPicfort() {
        val s = _state.value
        _state.update { it.copy(picfortTest = ConnectionTest.Running) }
        viewModelScope.launch {
            val result = picfortCheck.check(s.picfortAddress, s.picfortApiKey)
            _state.update { it.copy(picfortTest = result) }
        }
    }

    fun savePicfort() {
        val s = _state.value
        picfortCheck.save(s.picfortAddress, s.picfortApiKey)
        _state.update { load(it.copy(invite = null)) }
    }

    /** A new one-time invite on the saved Picfort server, shown as a QR code. */
    fun createInvite() {
        if (_state.value.inviteBusy) return
        _state.update { it.copy(inviteBusy = true, inviteError = null) }
        viewModelScope.launch {
            try {
                val servers = joinableServers.mapNotNull { server -> server.current()?.let { server.id to it } }.toMap()
                val homeUrl = normalizeServerUrl(backupSettings.homeUrl)?.toString()?.trimEnd('/').orEmpty()
                val created = joinClient.createInvite(serverUrlStore.serverUrl, servers, homeUrl)
                val link = JoinLink(frameSettings.frameUrl, created.code).toString()
                val qr = InviteQr(link, System.currentTimeMillis() + created.ttlSeconds * 1000L)
                _state.update { it.copy(invite = qr, inviteBusy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PicfortServerException) {
                _state.update { it.copy(inviteBusy = false, inviteError = e.message) }
            }
        }
    }

    /** The QR is gone from the screen: the code stops working (best effort; it expires anyway). */
    fun closeInvite() {
        if (_state.value.invite == null) return
        _state.update { it.copy(invite = null) }
        appScope.launch(Dispatchers.IO) { runCatching { joinClient.withdrawInvite() } }
    }

    /** What the Google code scanner read on Settings → Servers. */
    fun onScanned(text: String?) {
        val link = JoinLink.parse(text)
        if (link == null) {
            _state.update { it.copy(scanError = "This isn't a Picfort family QR code") }
            return
        }
        if (_state.value.scanBusy) return
        closeInvite()
        _state.update { it.copy(scanBusy = true, scanError = null) }
        viewModelScope.launch {
            val joined = try {
                joinClient.join(link)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PicfortServerException) {
                _state.update { it.copy(scanBusy = false, scanError = e.message) }
                return@launch
            }
            val scanned = scannedInviteFrom(serverUrlStore.serverUrl, link, joined, joinableServers)
            _state.update { it.copy(scanBusy = false, scanned = scanned, scanError = null) }
        }
    }

    fun onScanFailed(message: String) = _state.update { it.copy(scanError = message) }

    fun toggleScannedServer(id: String) = _state.update { s ->
        val scanned = s.scanned ?: return@update s
        s.copy(
            scanned = scanned.copy(
                servers = scanned.servers.map { if (it.id == id) it.copy(selected = !it.selected) else it },
            ),
        )
    }

    fun cancelScanned() = _state.update { it.copy(scanned = null, scanError = null) }

    /** Saves Picfort, optional home address, and connects every ticked server without touching Immich login. */
    fun applyScanned(onPicfortSaved: () -> Unit) {
        val scanned = _state.value.scanned ?: return
        if (_state.value.scanBusy) return
        _state.update { it.copy(scanBusy = true, scanError = null) }
        viewModelScope.launch {
            picfortCheck.save(scanned.picfortServer, scanned.picfortApiKey)
            onPicfortSaved()
            scanned.immichHomeUrl.takeIf { it.isNotBlank() }?.let { backupSettings.homeUrl = it }
            val byId = joinableServers.associateBy { it.id }
            val failed = mutableListOf<String>()
            val remaining = mutableListOf<JoinServerChoice>()
            for (choice in scanned.servers.filter { it.selected }) {
                val server = byId[choice.id] ?: continue
                val error = server.connect(JoinServerConfig(choice.url, choice.key))
                if (error != null) {
                    failed += "${choice.label}: $error"
                    remaining += choice
                }
            }
            _state.update { s ->
                val fresh = load(s).copy(scanBusy = false)
                if (failed.isEmpty()) {
                    fresh.copy(scanned = null, scanError = null)
                } else {
                    fresh.copy(
                        scanned = scanned.copy(servers = remaining),
                        scanError = failed.joinToString("\n"),
                    )
                }
            }
        }
    }

    override fun onCleared() {
        if (_state.value.invite != null) appScope.launch(Dispatchers.IO) { runCatching { joinClient.withdrawInvite() } }
    }
}

/** Builds a [ScannedInvite] for a phone that is already signed in to [currentImmich]. */
internal fun scannedInviteFrom(
    currentImmich: String,
    link: JoinLink,
    joined: JoinedFamily,
    known: Set<JoinableServer>,
): ScannedInvite {
    val currentNorm = normalizeServerUrl(currentImmich)?.toString()?.trimEnd('/')
        ?: currentImmich.trim().trimEnd('/')
    val inviteNorm = normalizeServerUrl(joined.immichUrl)?.toString()?.trimEnd('/')
        ?: joined.immichUrl.trim().trimEnd('/')
    val sameImmich = inviteNorm.isEmpty() || currentNorm.equals(inviteNorm, ignoreCase = true)
    val labels = known.associate { it.id to it.label }
    val servers = joined.servers.mapNotNull { (id, server) ->
        labels[id]?.let { JoinServerChoice(id, it, server.url, server.key) }
    }.sortedBy { it.label }
    return ScannedInvite(
        picfortServer = link.server,
        picfortApiKey = joined.apiKey,
        immichHomeUrl = if (sameImmich) joined.immichHomeUrl.trim() else "",
        immichMismatch = if (sameImmich) null else joined.immichUrl.trim(),
        servers = servers,
    )
}
