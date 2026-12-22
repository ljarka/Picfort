package com.github.ljarka.picfort.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.github.ljarka.picfort.core.model.CurrentLocation
import com.github.ljarka.picfort.core.model.PhonePoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Where the phone was at [timeMillis]. Never log it (ADR 0027). */
internal class Fix(val lat: Double, val lon: Double, val accuracyM: Float?, val timeMillis: Long)

/** What Android lets Picfort do with the phone's position. */
enum class LocationAccess { None, WhileInUse, Always }

internal interface PhoneLocation {
    fun access(): LocationAccess

    /** The current position, or null when the phone can't tell in time. */
    suspend fun current(): Fix?
}

internal const val FIX_TIMEOUT_MS = 30_000L
internal const val PROVIDER_TIMEOUT_MS = 12_000L
internal const val LAST_KNOWN_MAX_AGE_MS = 15 * 60_000L

/** For "I am here now" on a note (T-154): a position from before a drive would be the wrong place. */
internal const val HERE_NOW_MAX_AGE_MS = 2 * 60_000L

/**
 * Asks [providers] one after another, [FIX_TIMEOUT_MS] in total. When none answers, the newest of
 * [lastKnown] is good enough while younger than [lastKnownMaxAge].
 */
internal suspend fun findFix(
    providers: List<String>,
    now: () -> Long,
    lastKnown: (String) -> Fix?,
    lastKnownMaxAge: Long = LAST_KNOWN_MAX_AGE_MS,
    request: suspend (String) -> Fix?,
): Fix? {
    val fresh = withTimeoutOrNull(FIX_TIMEOUT_MS) {
        providers.withIndex().firstNotNullOfOrNull { (index, provider) ->
            // The last one (GPS) is slow: it gets all the time that is left.
            if (index == providers.lastIndex) {
                request(provider)
            } else {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) { request(provider) }
            }
        }
    }
    return fresh ?: providers.mapNotNull(lastKnown)
        .filter { now() - it.timeMillis < lastKnownMaxAge }
        .maxByOrNull { it.timeMillis }
}

/** Android's own [LocationManager]: works without Google Play services (ADR 0027). */
internal class AndroidPhoneLocation @Inject constructor(@ApplicationContext private val context: Context) :
    PhoneLocation {
    override fun access(): LocationAccess = locationAccess(context)

    override suspend fun current(): Fix? = current(LAST_KNOWN_MAX_AGE_MS)

    @SuppressLint("MissingPermission") // checked with access()
    suspend fun current(lastKnownMaxAge: Long): Fix? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        if (access() == LocationAccess.None) return null
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (context.isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) add(LocationManager.GPS_PROVIDER)
        }
        val available = manager.allProviders
        return findFix(
            providers = wanted.filter { it in available && manager.isProviderEnabled(it) },
            now = System::currentTimeMillis,
            lastKnown = { manager.getLastKnownLocation(it)?.toFix() },
            lastKnownMaxAge = lastKnownMaxAge,
            request = { provider ->
                suspendCancellableCoroutine { continuation ->
                    val cancel = CancellationSignal()
                    continuation.invokeOnCancellation { cancel.cancel() }
                    LocationManagerCompat.getCurrentLocation(manager, provider, cancel, Executor(Runnable::run)) {
                        if (continuation.isActive) continuation.resume(it?.toFix())
                    }
                }
            },
        )
    }

    private fun Location.toFix() = Fix(latitude, longitude, if (hasAccuracy()) accuracy else null, time)
}

/** The phone's position for a place on a Wall post (T-154). */
internal class HereNow @Inject constructor(private val phone: AndroidPhoneLocation) : CurrentLocation {
    override val isAllowed: Boolean get() = phone.access() != LocationAccess.None

    override suspend fun current(): PhonePoint? =
        phone.current(HERE_NOW_MAX_AGE_MS)?.let { PhonePoint(it.lat, it.lon, it.accuracyM?.toDouble()) }
}

/** An approximate position is enough: people choose it on Android 12+. */
internal fun locationAccess(context: Context): LocationAccess = when {
    !context.isGranted(Manifest.permission.ACCESS_COARSE_LOCATION) -> LocationAccess.None
    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> LocationAccess.Always
    context.isGranted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) -> LocationAccess.Always
    else -> LocationAccess.WhileInUse
}

private fun Context.isGranted(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
