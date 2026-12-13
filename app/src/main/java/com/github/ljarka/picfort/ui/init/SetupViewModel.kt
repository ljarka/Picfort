package com.github.ljarka.picfort.ui.init

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.backup.BackupSettingsStore
import com.github.ljarka.picfort.core.model.JoinServerConfig
import com.github.ljarka.picfort.core.model.JoinableServer
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.CleartextNotAllowedException
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.core.network.immichUnreachableMessage
import com.github.ljarka.picfort.core.network.isLocalNetworkHost
import com.github.ljarka.picfort.core.network.normalizeFrameUrl
import com.github.ljarka.picfort.core.network.notImmichMessage
import com.github.ljarka.picfort.network.normalizeServerUrl
import com.github.ljarka.picfort.ui.frame.ConnectionTest
import com.github.ljarka.picfort.ui.frame.PicfortServerCheck
import com.github.ljarka.picfort.ui.join.JoinClient
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.join.JoinedFamily
import com.github.ljarka.picfort.ui.join.PendingJoinLink
import com.github.ljarka.picfort.ui.login.LoginRequestBody
import com.github.ljarka.picfort.ui.login.LoginService
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException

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
    /** A server from the invite didn't connect (Picfort is done): Try again, or Continue without it. */
    val serverError: String? = null,
) {
    val busy: Boolean get() = step != SetupStep.Idle && step != SetupStep.Done
    val canConnect: Boolean
        get() = !busy && (signedIn || (immichAddress.isNotBlank() && email.isNotBlank() && password.isNotEmpty()))
}

/** "Will connect to https://photos.example.com": what a typed address becomes, or null. */
fun immichTarget(address: String): String? =
    if (address.isBlank()) null else normalizeServerUrl(address)?.toString()?.trimEnd('/')

fun picfortTarget(address: String): String? =
    if (address.isBlank()) null else normalizeFrameUrl(address)?.toString()?.trimEnd('/')

/** The Picfort server usually runs on the same computer as Immich, on port 5000 (docker/example.env). */
fun picfortSuggestion(immichAddress: String): String? {
    val url = normalizeServerUrl(immichAddress) ?: return null
    if (!isLocalNetworkHost(url.host)) return null
    val host = if (':' in url.host) "[${url.host}]" else url.host
    return "$host:5000"
}

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val serverUrlStore: ServerUrlStore,
    private val backupSettingsStore: BackupSettingsStore,
    private val accessTokenStore: AccessTokenStore,
    private val frameSettingsStore: FrameSettingsStore,
    /** Built only once the Immich address is saved: Retrofit takes its base URL from the store. */
    private val loginService: Provider<LoginService>,
    private val okHttpClient: OkHttpClient,
    private val picfortServer: PicfortServerCheck,
    private val joinClient: JoinClient,
    private val pendingJoinLink: PendingJoinLink,
    private val joinableServers: Set<@JvmSuppressWildcards JoinableServer>,
) : ViewModel() {

    private val _state = MutableStateFlow(
        SetupUi(
            immichAddress = serverUrlStore.serverUrl,
            askPicfort = !frameSettingsStore.hasData(),
        ),
    )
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

    /** What the Google code scanner read. */
    fun onScanned(text: String?) {
        val link = JoinLink.parse(text)
        if (link == null) {
            _state.update { it.copy(joinError = "This isn't a Picfort family QR code") }
        } else {
            join(link)
        }
    }

    fun onScanFailed(message: String) = _state.update { it.copy(joinError = message) }

    fun join(link: JoinLink) {
        if (_state.value.busy) return
        _state.update { it.copy(step = SetupStep.Joining, joinError = null) }
        viewModelScope.launch {
            val joined = try {
                joinClient.join(link)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PicfortServerException) {
                _state.update { it.copy(step = SetupStep.Idle, joinError = e.message) }
                return@launch
            }
            _state.update { joinedState(it, link, joined, joinableServers) }
        }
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
        accessTokenStore.accessToken = ""
        _state.update { it.copy(signedIn = false, step = SetupStep.Idle) }
    }

    /** The Picfort server failed after signing in: go on without it (Settings has it later). */
    fun skipPicfort() {
        val keep = _state.value.picfortSavedWithProblem
        if (savedDuringSetup && !keep) picfortServer.save("", "")
        picfortServer.markPrompted()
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
            _state.value.invite?.immichHomeUrl?.takeIf { it.isNotBlank() }?.let { backupSettingsStore.homeUrl = it }
            val picfort = _state.value.picfortAddress
            if (!_state.value.askPicfort || picfort.isBlank()) {
                if (_state.value.askPicfort) picfortServer.markPrompted()
                _state.update { it.copy(step = SetupStep.Done) }
                return@launch
            }
            _state.update { it.copy(step = SetupStep.CheckingPicfort, picfortError = null) }
            val apiKey = _state.value.picfortApiKey
            when (val result = picfortServer.check(picfort, apiKey)) {
                is ConnectionTest.Failed -> _state.update {
                    it.copy(step = SetupStep.Idle, picfortError = result.message, picfortSavedWithProblem = false)
                }

                // It answers, but has a problem (e.g. can't reach Immich): the address is right, so it is
                // saved, and the page says what to fix on the server before going on (T-086).
                is ConnectionTest.Partial -> {
                    picfortServer.save(picfort, apiKey)
                    savedDuringSetup = true
                    _state.update {
                        it.copy(step = SetupStep.Idle, picfortError = result.message, picfortSavedWithProblem = true)
                    }
                }

                else -> {
                    picfortServer.save(picfort, apiKey)
                    picfortServer.markPrompted()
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
        val url = normalizeServerUrl(s.immichAddress)?.toString()?.trimEnd('/')
        if (url == null) {
            _state.update { it.copy(immichError = "That doesn't look like a server address") }
            return false
        }
        _state.update { it.copy(step = SetupStep.CheckingImmich, immichError = null, loginError = null) }
        val pingError = withContext(Dispatchers.IO) { ping(url) }
        if (pingError != null) {
            _state.update { it.copy(step = SetupStep.Idle, immichError = pingError) }
            return false
        }
        serverUrlStore.serverUrl = url
        _state.update { it.copy(step = SetupStep.SigningIn) }
        val error = try {
            val result = loginService.get().login(LoginRequestBody(s.email.trim(), s.password))
            accessTokenStore.userId = result.userId
            accessTokenStore.userEmail = result.userEmail
            accessTokenStore.accessToken = result.accessToken
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            if (e.code() == 401 || e.code() == 400) "Wrong email or password" else "Server error (HTTP ${e.code()})"
        } catch (e: CleartextNotAllowedException) {
            e.message ?: "Use https://"
        } catch (e: IOException) {
            "Can't reach the server"
        } catch (e: Exception) { // e.g. unexpected response shape; must not crash the first screen
            "Login failed: ${e.message}"
        }
        _state.update {
            if (error == null) {
                it.copy(signedIn = true, password = "", step = SetupStep.Idle)
            } else {
                it.copy(loginError = error, step = SetupStep.Idle)
            }
        }
        return error == null
    }

    private fun ping(baseUrl: String): String? = try {
        val request = Request.Builder().url("$baseUrl/api/server/ping").build()
        okHttpClient.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (response.isSuccessful && "pong" in body) {
                null
            } else {
                notImmichMessage(baseUrl, response.code, response.header("Server"), request.url.port)
            }
        }
    } catch (e: CleartextNotAllowedException) {
        e.message
    } catch (e: IOException) {
        immichUnreachableMessage(baseUrl)
    } catch (e: IllegalArgumentException) {
        "That doesn't look like a server address"
    }
}

/** [s] filled in from a redeemed invite: Immich and Picfort addresses, key, and the known servers. */
internal fun joinedState(s: SetupUi, link: JoinLink, joined: JoinedFamily, known: Set<JoinableServer>): SetupUi {
    val labels = known.associate { it.id to it.label }
    val servers = joined.servers.mapNotNull { (id, server) ->
        labels[id]?.let { JoinServerChoice(id, it, server.url, server.key) }
    }.sortedBy { it.label }
    return s.copy(
        step = SetupStep.Idle,
        joinError = null,
        immichAddress = if (s.signedIn) s.immichAddress else joined.immichUrl,
        immichError = null,
        picfortAddress = link.server,
        picfortApiKey = joined.apiKey,
        picfortError = null,
        askPicfort = true,
        invite = JoinInvite(link.server, servers, if (s.signedIn) "" else joined.immichHomeUrl),
    )
}
