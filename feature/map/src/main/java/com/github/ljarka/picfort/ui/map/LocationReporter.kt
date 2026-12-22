package com.github.ljarka.picfort.ui.map

import com.github.ljarka.picfort.core.model.LocationSharing
import com.github.ljarka.picfort.core.model.NotificationChecker
import com.github.ljarka.picfort.core.network.PicfortServerException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private const val SIGN_OUT_TIMEOUT_MS = 3_000L
private const val SEND_EVERY_MS = 15 * 60_000L

/** Who is signed in; blank values mean nobody. */
internal data class Account(val userId: String, val token: String)

/**
 * Sends my position to the Picfort server from the shared 15-minute job (T-151, ADR 0027), and
 * deletes it there when I stop sharing. One instance per process: [lock] keeps a position that is
 * being sent from landing after the delete.
 */
class LocationReporter internal constructor(
    private val backend: MyLocationBackend,
    private val phone: PhoneLocation,
    private val store: LocationSharingStore,
    private val account: () -> Account,
    /** Outlives the screens and the wait in [onSignOut]. */
    private val scope: CoroutineScope,
    /** Milliseconds since boot, for the pause between two positions. */
    private val elapsed: () -> Long,
    /** Gets no coordinates, ever. */
    private val log: (String) -> Unit,
) : NotificationChecker,
    LocationSharing {
    private val lock = Mutex()

    @Volatile
    private var signedOutToken: String? = null

    @Volatile
    private var lastSent: Pair<Account, Long>? = null

    override val id: String = "location"

    /** Waiting for a position can take [FIX_TIMEOUT_MS]: notifications go first. */
    override val runsLast: Boolean = true

    val isSharing: Boolean get() = store.isSharing(account().userId)

    internal val access: LocationAccess get() = phone.access()

    override fun isEnabled(): Boolean = canCall() &&
        (store.isDeletePending(account().userId) || (isSharing && phone.access() == LocationAccess.Always))

    override suspend fun check() = report()

    /** Sends the position now if I share it; also allowed with "while using the app" when Picfort is open. */
    suspend fun report() = logged {
        if (!canCall()) return@logged
        deletePending()
        val before = account()
        if (!store.isSharing(before.userId) || phone.access() == LocationAccess.None) return@logged
        val fix = phone.current() ?: return@logged log("no fix")
        lock.withLock {
            // Things may have changed while the phone looked for its position.
            if (account() == before && canCall() && store.isSharing(before.userId)) {
                backend.put(fix)
                lastSent = before to elapsed()
                log("sent")
            }
        }
    }

    override suspend fun shareWhileOpen() {
        while (true) {
            // The background job, or opening the app a moment ago, may have sent one already.
            val sinceLast = lastSent?.takeIf { it.first == account() }?.let { elapsed() - it.second }
            if (sinceLast != null && sinceLast < SEND_EVERY_MS) {
                delay(SEND_EVERY_MS - sinceLast)
            } else {
                report()
                // Also after a failure: the next try is the next round, or opening the app again.
                delay(SEND_EVERY_MS)
            }
        }
    }

    /** Remembers the choice. Follow it with [report], which sends or deletes. */
    fun setSharing(on: Boolean) {
        val userId = account().userId
        store.setSharing(userId, on)
        store.setDeletePending(userId, !on)
    }

    override suspend fun onSignOut() = logged {
        val leaving = account()
        val wasConfigured = canCall()
        signedOutToken = leaving.token
        if (!wasConfigured) return@logged
        // A blocking network call ignores the timeout, so wait for it from outside.
        val delete = scope.launch { logged { lock.withLock { backend.delete() } } }
        withTimeoutOrNull(SIGN_OUT_TIMEOUT_MS) { delete.join() }
    }

    private suspend fun deletePending() = lock.withLock {
        val userId = account().userId
        if (!store.isDeletePending(userId)) return@withLock
        try {
            backend.delete()
        } catch (_: PicfortServerException.Outdated) {
            // A server without the family map has nothing to delete.
        }
        store.setDeletePending(userId, false)
        log("deleted")
    }

    private fun canCall(): Boolean {
        val (userId, token) = account()
        return backend.isConfigured && userId.isNotBlank() && token.isNotBlank() && token != signedOutToken
    }

    private suspend fun logged(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // offline, older server: the next run tries again
            log("failed: ${e.javaClass.simpleName}")
        }
    }
}
