package com.github.ljarka.picfort.ui.settings.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.backup.BackupSettingsStore
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.AppScope
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.network.normalizeServerUrl
import com.github.ljarka.picfort.ui.frame.ConnectionTest
import com.github.ljarka.picfort.ui.frame.PicfortServerCheck
import com.github.ljarka.picfort.ui.join.JoinClient
import com.github.ljarka.picfort.ui.join.JoinLink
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

    override fun onCleared() {
        if (_state.value.invite != null) appScope.launch(Dispatchers.IO) { runCatching { joinClient.withdrawInvite() } }
    }
}
