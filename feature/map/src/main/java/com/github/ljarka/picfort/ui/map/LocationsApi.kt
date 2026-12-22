package com.github.ljarka.picfort.ui.map

import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** My own position on the Picfort server (T-150): only the last one is kept there. */
internal interface MyLocationBackend {
    val isConfigured: Boolean

    suspend fun put(fix: Fix)

    suspend fun delete()
}

/** The family's last positions, by Immich user id. */
internal interface FamilyPositionsBackend {
    val isConfigured: Boolean

    suspend fun all(): Map<String, Position>
}

/** Where a member was at [recordedAt]. Never log it (ADR 0027). */
internal class Position(val lat: Double, val lon: Double, val accuracyM: Double?, val recordedAt: Instant)

@Serializable
private class PositionDto(
    @SerialName("user_id") val userId: String,
    val lat: Double,
    val lon: Double,
    @SerialName("accuracy_m") val accuracyM: Double? = null,
    @SerialName("recorded_at") val recordedAt: String,
)

@Serializable
private class PositionsDto(val locations: List<PositionDto> = emptyList())

internal fun parsePositions(json: Json, body: String): Map<String, Position> =
    json.decodeFromString<PositionsDto>(body).locations.associate {
        it.userId to Position(it.lat, it.lon, it.accuracyM, Instant.parse(it.recordedAt))
    }

/** `/locations` on the Picfort server. */
internal class LocationsApi @Inject constructor(private val client: PicfortServerClient, private val json: Json) :
    MyLocationBackend,
    FamilyPositionsBackend {
    override val isConfigured: Boolean get() = client.isConfigured

    override suspend fun put(fix: Fix) {
        val body = locationJson(fix).toRequestBody("application/json".toMediaType())
        client.execute(Request.Builder().url(mine()).put(body).build(), ::outdated)
    }

    override suspend fun delete() {
        client.execute(Request.Builder().url(mine()).delete().build(), ::outdated)
    }

    override suspend fun all(): Map<String, Position> {
        val url = client.base().newBuilder().addPathSegment("locations").build()
        return parsePositions(json, client.execute(Request.Builder().url(url).build(), ::outdated).body)
    }

    private fun mine() = client.base().newBuilder().addPathSegments("locations/me").build()

    private fun outdated(): PicfortServerException = PicfortServerException.Outdated("family map")
}

internal fun locationJson(fix: Fix): String = buildJsonObject {
    put("lat", fix.lat)
    put("lon", fix.lon)
    put("accuracy_m", fix.accuracyM)
    put("recorded_at", Instant.ofEpochMilli(fix.timeMillis).truncatedTo(ChronoUnit.SECONDS).toString())
}.toString()
