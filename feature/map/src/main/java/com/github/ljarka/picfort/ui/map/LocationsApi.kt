package com.github.ljarka.picfort.ui.map

import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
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

/** `/locations` on the Picfort server. */
internal class LocationsApi @Inject constructor(private val client: PicfortServerClient) : MyLocationBackend {
    override val isConfigured: Boolean get() = client.isConfigured

    override suspend fun put(fix: Fix) {
        val body = locationJson(fix).toRequestBody("application/json".toMediaType())
        client.execute(Request.Builder().url(mine()).put(body).build(), ::outdated)
    }

    override suspend fun delete() {
        client.execute(Request.Builder().url(mine()).delete().build(), ::outdated)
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
