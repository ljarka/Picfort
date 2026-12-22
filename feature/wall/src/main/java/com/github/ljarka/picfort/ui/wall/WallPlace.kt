package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.model.CurrentLocation
import com.github.ljarka.picfort.core.network.PicfortHttpClient
import com.github.ljarka.picfort.core.network.ServerUrlStore
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** The server's limit. */
private const val MAX_PLACE_LENGTH = 100
private const val NAME_TIMEOUT_MS = 6_000L

/** A position less accurate than this is worth mentioning before posting an exact place. */
private const val ROUGH_FROM_M = 200.0

/** Where a post was written (T-154); [name] is null when Immich doesn't know the place. Never log it (ADR 0027). */
data class PostPlace(val lat: Double, val lon: Double, val name: String?) {
    /** On the post's card. */
    val label: String get() = name ?: "On the map"
}

/** The place in the compose sheet. */
sealed interface PlaceState {
    data object None : PlaceState

    data object Finding : PlaceState

    /** [accuracyM] only when the position is too rough to say nothing about it. */
    data class Found(val place: PostPlace, val accuracyM: Double? = null) : PlaceState

    /** [denied]: Android doesn't let Picfort use the position. */
    data class Failed(val denied: Boolean) : PlaceState
}

/** Names of places from the person's own Immich server, so no outside service sees them. */
fun interface PlaceNames {
    suspend fun nameOf(lat: Double, lon: Double): String?
}

@Serializable
private class PlaceNameDto(val city: String? = null, val state: String? = null, val country: String? = null)

/** The most exact name in Immich's answer to `GET /api/map/reverse-geocode`. */
internal fun parsePlaceName(json: Json, body: String): String? = json.decodeFromString<List<PlaceNameDto>>(body)
    .firstNotNullOfOrNull { p -> listOf(p.city, p.state, p.country).firstOrNull { !it.isNullOrBlank() } }
    ?.trim()?.take(MAX_PLACE_LENGTH)

class ImmichPlaceNames @Inject constructor(
    @PicfortHttpClient private val client: OkHttpClient,
    private val serverUrl: ServerUrlStore,
    private val json: Json,
) : PlaceNames {
    /** AuthInterceptor adds the Immich token. */
    override suspend fun nameOf(lat: Double, lon: Double): String? = withContext(Dispatchers.IO) {
        val url = "${serverUrl.serverUrl.trimEnd('/')}/api/map/reverse-geocode".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("lat", lat.toString())
            ?.addQueryParameter("lon", lon.toString())
            ?.build() ?: return@withContext null
        client.newCall(Request.Builder().url(url).build()).execute().use {
            if (it.isSuccessful) parsePlaceName(json, it.body.string()) else null
        }
    }
}

/** The place for a post: always where the phone is now, never one that was picked (ADR 0027). */
class PlaceFinder @Inject constructor(private val location: CurrentLocation, private val names: PlaceNames) {
    val isAllowed: Boolean get() = location.isAllowed

    /** [exact] for a note added on the map; otherwise about 100 m. A missing name is no reason to fail. */
    suspend fun find(exact: Boolean): PlaceState {
        if (!location.isAllowed) return PlaceState.Failed(denied = true)
        val here = location.current() ?: return PlaceState.Failed(denied = false)
        val lat = if (exact) here.lat else roundPlace(here.lat)
        val lon = if (exact) here.lon else roundPlace(here.lon)
        val name = try {
            withTimeoutOrNull(NAME_TIMEOUT_MS) { names.nameOf(lat, lon) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return PlaceState.Found(PostPlace(lat, lon, name), here.accuracyM?.takeIf { exact && it >= ROUGH_FROM_M })
    }
}

/** To 3 decimals: about 100 m. */
internal fun roundPlace(degrees: Double): Double = Math.round(degrees * 1000) / 1000.0

/** What the chip in the compose sheet says. */
internal fun PlaceState.Found.chipText(): String {
    val name = place.name ?: "Location added"
    val rough = accuracyM ?: return name
    val meters = rough.roundToInt()
    val distance = if (meters < 1000) "$meters m" else "${(rough / 1000).roundToInt()} km"
    return "$name, within about $distance"
}
