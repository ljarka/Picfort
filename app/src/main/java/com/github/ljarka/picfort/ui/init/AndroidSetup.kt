package com.github.ljarka.picfort.ui.init

import com.github.ljarka.picfort.backup.BackupSettingsStore
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.CleartextNotAllowedException
import com.github.ljarka.picfort.core.network.FrameSettingsStore
import com.github.ljarka.picfort.core.network.ServerCheck
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.core.network.immichUnreachableMessage
import com.github.ljarka.picfort.core.network.normalizeFrameUrl
import com.github.ljarka.picfort.core.network.notImmichMessage
import com.github.ljarka.picfort.network.normalizeServerUrl
import com.github.ljarka.picfort.ui.frame.ConnectionTest
import com.github.ljarka.picfort.ui.frame.PicfortServerCheck
import com.github.ljarka.picfort.ui.join.JoinClient
import com.github.ljarka.picfort.ui.join.JoinLink
import com.github.ljarka.picfort.ui.login.LoginRequestBody
import com.github.ljarka.picfort.ui.login.LoginService
import java.io.IOException
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException

/** Typed addresses as OkHttp reads them. */
object TypedAddresses : SetupAddresses {
    override fun immichTarget(address: String): String? = normalizeServerUrl(address)?.toString()?.trimEnd('/')

    override fun picfortTarget(address: String): String? = normalizeFrameUrl(address)?.toString()?.trimEnd('/')
}

/** The setup page's Android side (T-058): OkHttp and Retrofit, the login in the stores the whole app reads. */
class AndroidSetup @Inject constructor(
    private val serverUrlStore: ServerUrlStore,
    private val backupSettingsStore: BackupSettingsStore,
    private val accessTokenStore: AccessTokenStore,
    private val frameSettingsStore: FrameSettingsStore,
    /** Built only once the Immich address is saved: Retrofit takes its base URL from the store. */
    private val loginService: Provider<LoginService>,
    private val okHttpClient: OkHttpClient,
    private val picfortServer: PicfortServerCheck,
    private val joinClient: JoinClient,
) : SetupSystem,
    SetupAddresses by TypedAddresses {

    override fun start() = SetupUi(
        immichAddress = serverUrlStore.serverUrl,
        askPicfort = !frameSettingsStore.hasData(),
    )

    override suspend fun join(link: JoinLink) = joinClient.join(link)

    override suspend fun checkImmich(url: String): String? = withContext(Dispatchers.IO) { ping(url) }

    override suspend fun signIn(url: String, email: String, password: String): String? {
        serverUrlStore.serverUrl = url
        return try {
            val result = loginService.get().login(LoginRequestBody(email, password))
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
    }

    override fun signOut() {
        accessTokenStore.accessToken = ""
    }

    override suspend fun checkPicfort(address: String, apiKey: String): ServerCheck =
        when (val result = picfortServer.check(address, apiKey)) {
            is ConnectionTest.Failed -> ServerCheck.Failed(result.message)
            is ConnectionTest.Partial -> ServerCheck.Problem(result.message)
            else -> ServerCheck.Works
        }

    override fun savePicfort(address: String, apiKey: String) = picfortServer.save(address, apiKey)

    override fun onPicfortAnswered() = picfortServer.markPrompted()

    override fun saveHomeAddress(url: String) {
        backupSettingsStore.homeUrl = url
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
