package com.github.ljarka.picfort.ui.init

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The one-page setup's logic. Open for Android's `SetupHiltViewModel`, which only passes the parameters in. */
open class SetupViewModel(
    private val system: SetupSystem,
    private val pendingJoinLink: PendingJoinLink,
    private val joinableServers: Set<JoinableServer> = emptySet(),
) : ViewModel() {

    private val _state = MutableStateFlow(system.start())
    val state: StateFlow<SetupUi> = _state.asStateFlow()

    /** A picfort://join link that opened the app (system camera), waiting to be taken. */
    val pendingLink: StateFlow<JoinLink?> = pendingJoinLink.link

    /**
     * Joins with the waiting link. Called by the screen on top only: a link can start a second
     * `MainActivity`, and the hidden one must not take it.
     */
    fun takePendingLink() {
        pendingJoinLink.take()?.let(::join)
    }

    /** What the scanner read. */
    fun onScanned(text: String?) {
        val link = JoinLink.parse(text)
        if (link == null) {
            _state.update { it.copy(joinError = "This isn't a Picfort family QR code", unansweredLink = null) }
        } else {
            join(link)
        }
    }

    fun onScanFailed(message: String) = _state.update { it.copy(joinError = message, unansweredLink = null) }

    fun join(link: JoinLink) {
        if (_state.value.busy) return
        _state.update { it.copy(step = SetupStep.Joining, joinError = null, unansweredLink = null) }
        viewModelScope.launch {
            val joined = try {
                system.join(link)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PicfortServerException) {
                val unanswered = link.takeIf { e is PicfortServerException.Unreachable }
                _state.update { it.copy(step = SetupStep.Idle, joinError = e.message, unansweredLink = unanswered) }
                return@launch
            }
            _state.update { joinedState(it, link, joined, joinableServers) }
        }
    }

    /** The server in the QR code didn't answer the last time. */
    fun joinAgain() {
        _state.value.unansweredLink?.let(::join)
    }

    /** Back to typing the addresses (the invite's values stay in the fields). */
    fun cancelInvite() = _state.update { it.copy(invite = null, showApiKey = it.picfortApiKey.isNotEmpty()) }

    fun toggleJoinServer(id: String) = _state.update { s ->
        val invite = s.invite ?: return@update s
        s.copy(
            invite = invite.copy(
                servers = invite.servers.map { if (it.id == id) it.copy(selected = !it.selected) else it },
            ),
        )
    }

    /** A server from the invite failed: go on without the ones left (Settings → Servers has them later). */
    fun continueWithoutServers() = _state.update { it.copy(step = SetupStep.Done, serverError = null) }

    fun onImmichAddress(value: String) = _state.update { it.copy(immichAddress = value, immichError = null) }
    fun onEmail(value: String) = _state.update { it.copy(email = value, loginError = null) }
    fun onPassword(value: String) = _state.update { it.copy(password = value, loginError = null) }
    fun onPicfortAddress(value: String) =
        _state.update { it.copy(picfortAddress = value, picfortError = null, picfortSavedWithProblem = false) }
    fun onPicfortApiKey(value: String) =
        _state.update { it.copy(picfortApiKey = value, picfortError = null, picfortSavedWithProblem = false) }

    /** A server saved with a problem during this setup, then changed and not working: not kept on Skip. */
    private var savedDuringSetup = false
    fun showApiKey() = _state.update { it.copy(showApiKey = true) }

    /** Signed in, but the user wants another Immich account or server. */
    fun changeImmich() {
        system.signOut()
        _state.update { it.copy(signedIn = false, step = SetupStep.Idle) }
    }

    /** The Picfort server failed after signing in: go on without it (Settings has it later). */
    fun skipPicfort() {
        val keep = _state.value.picfortSavedWithProblem
        if (savedDuringSetup && !keep) system.savePicfort("", "")
        system.onPicfortAnswered()
        if (keep) {
            viewModelScope.launch { connectInviteServers() }
        } else {
            _state.update { it.copy(step = SetupStep.Done) }
        }
    }

    fun connect() {
        val s = _state.value
        if (!s.canConnect) return
        viewModelScope.launch {
            if (!s.signedIn && !signIn(s)) return@launch
            _state.value.invite?.immichHomeUrl?.takeIf { it.isNotBlank() }?.let(system::saveHomeAddress)
            val picfort = _state.value.picfortAddress
            if (!_state.value.askPicfort || picfort.isBlank()) {
                if (_state.value.askPicfort) system.onPicfortAnswered()
                _state.update { it.copy(step = SetupStep.Done) }
                return@launch
            }
            _state.update { it.copy(step = SetupStep.CheckingPicfort, picfortError = null) }
            val apiKey = _state.value.picfortApiKey
            when (val result = system.checkPicfort(picfort, apiKey)) {
                is ServerCheck.Failed -> _state.update {
                    it.copy(step = SetupStep.Idle, picfortError = result.message, picfortSavedWithProblem = false)
                }

                // It answers, but has a problem (e.g. can't reach Immich): the address is right, so it is
                // saved, and the page says what to fix on the server before going on (T-086).
                is ServerCheck.Problem -> {
                    system.savePicfort(picfort, apiKey)
                    savedDuringSetup = true
                    _state.update {
                        it.copy(step = SetupStep.Idle, picfortError = result.message, picfortSavedWithProblem = true)
                    }
                }

                ServerCheck.Works -> {
                    system.savePicfort(picfort, apiKey)
                    system.onPicfortAnswered()
                    connectInviteServers()
                }
            }
        }
    }

    /** The invite's ticked servers, once Immich and Picfort work; done when all connected. */
    private suspend fun connectInviteServers() {
        val chosen = _state.value.invite?.servers.orEmpty().filter { it.selected }
        val byId = joinableServers.associateBy { it.id }
        val failed = mutableListOf<String>()
        for (choice in chosen) {
            val server = byId[choice.id] ?: continue
            _state.update { it.copy(step = SetupStep.ConnectingServers, serverError = null) }
            val error = server.connect(JoinServerConfig(choice.url, choice.key))
            if (error == null) {
                // Connected: not again on Try again.
                _state.update { s ->
                    s.copy(invite = s.invite?.copy(servers = s.invite.servers.filterNot { it.id == choice.id }))
                }
            } else {
                failed += "${choice.label}: $error"
            }
        }
        _state.update {
            if (failed.isEmpty()) {
                it.copy(step = SetupStep.Done, serverError = null)
            } else {
                it.copy(step = SetupStep.Idle, serverError = failed.joinToString("\n"))
            }
        }
    }

    /** Immich: ping, then log in. Errors land on the field they belong to. */
    private suspend fun signIn(s: SetupUi): Boolean {
        val url = system.immichTarget(s.immichAddress)
        if (url == null) {
            _state.update { it.copy(immichError = "That doesn't look like a server address") }
            return false
        }
        _state.update { it.copy(step = SetupStep.CheckingImmich, immichError = null, loginError = null) }
        val pingError = system.checkImmich(url)
        if (pingError != null) {
            _state.update { it.copy(step = SetupStep.Idle, immichError = pingError) }
            return false
        }
        _state.update { it.copy(step = SetupStep.SigningIn) }
        val error = system.signIn(url, s.email.trim(), s.password)
        _state.update {
            if (error == null) {
                it.copy(signedIn = true, password = "", step = SetupStep.Idle)
            } else {
                it.copy(loginError = error, step = SetupStep.Idle)
            }
        }
        return error == null
    }
}
