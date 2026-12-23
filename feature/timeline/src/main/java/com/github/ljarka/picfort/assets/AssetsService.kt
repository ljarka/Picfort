package com.github.ljarka.picfort.assets

import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable
data class AssetInfo(
    val id: String,
    val type: String = "IMAGE", // IMAGE, VIDEO, AUDIO, OTHER
    val originalFileName: String = "",
    val originalMimeType: String? = null,
    val fileCreatedAt: String? = null,
    val exifInfo: ExifInfo? = null,
    val people: List<PersonInfo> = emptyList(),
    /** Immich tags on the asset (T-097); `value` is the full path, e.g. `ai/type/nature`. */
    val tags: List<AssetTagInfo> = emptyList(),
)

@Serializable
data class AssetTagInfo(val name: String = "", val value: String = "", val id: String = "")

/** Numbers are Double because older servers send e.g. 4000.0 for integers. */
@Serializable
data class ExifInfo(
    val make: String? = null,
    val model: String? = null,
    val lensModel: String? = null,
    val fNumber: Double? = null,
    val exposureTime: String? = null,
    val focalLength: Double? = null,
    val iso: Double? = null,
    val exifImageWidth: Double? = null,
    val exifImageHeight: Double? = null,
    val fileSizeInByte: Long? = null,
    val dateTimeOriginal: String? = null,
    val timeZone: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val description: String? = null,
)

@Serializable
data class PersonInfo(val name: String = "")

@Serializable
data class AssetBulkDeleteRequest(
    val ids: List<String>,
    /** false = move to Immich's trash (recoverable). */
    val force: Boolean = false,
)

@Serializable
data class AssetBulkUpdateRequest(
    val ids: List<String>,
    /** Immich visibility: "locked" (Locked Folder) or "timeline" (normal library). */
    val visibility: String,
)

@Serializable
data class SessionUnlockRequest(val pinCode: String)

@Serializable
data class AuthStatusDto(val pinCode: Boolean = false, val isElevated: Boolean = false)

interface AssetsService {

    @GET("/api/assets/{id}")
    suspend fun getAssetInfo(@Path("id") id: String): AssetInfo

    @HTTP(method = "DELETE", path = "/api/assets", hasBody = true)
    suspend fun deleteAssets(@Body body: AssetBulkDeleteRequest)

    /** Updates asset properties such as visibility ("locked" / "timeline") (T-143). */
    @PATCH("/api/assets")
    suspend fun updateAssets(@Body body: AssetBulkUpdateRequest): Response<Unit>

    /** Checks whether the user has a Locked Folder PIN configured and whether the session is unlocked. */
    @GET("/api/auth/status")
    suspend fun authStatus(): AuthStatusDto

    /** Creates the user's Locked Folder PIN on first use (Immich requires a 6-digit PIN). */
    @POST("/api/auth/pin-code")
    suspend fun setupPinCode(@Body body: SessionUnlockRequest): Response<Unit>

    /** Unlocks the user's Immich session with their PIN so locked assets can be viewed/modified (T-143). */
    @POST("/api/auth/session/unlock")
    suspend fun unlockSession(@Body body: SessionUnlockRequest): Response<Unit>

    /** Locks the user's Immich session again when leaving the Locked Folder (T-143). */
    @POST("/api/auth/session/lock")
    suspend fun lockSession(): Response<Unit>
}
