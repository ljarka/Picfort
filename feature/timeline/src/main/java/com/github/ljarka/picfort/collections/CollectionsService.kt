package com.github.ljarka.picfort.collections

import com.github.ljarka.picfort.memories.MemoryDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
data class AlbumDto(
    val id: String,
    val albumName: String = "",
    val albumThumbnailAssetId: String? = null,
    val assetCount: Int = 0,
    val shared: Boolean = false,
    val hasSharedLink: Boolean = false,
    val albumUsers: List<AlbumUserDto> = emptyList(),
)

@Serializable
data class AlbumUserRef(val id: String, val name: String = "", val email: String = "", val avatarColor: String? = null)

/** Someone with access to an album; the owner has role "owner" (Immich 3). */
@Serializable
data class AlbumUserDto(val user: AlbumUserRef, val role: String = "")

/** True when the album is shared with at least one other user or via a shared link. */
val AlbumDto.isShared: Boolean
    get() = shared || hasSharedLink || albumUsers.any { !it.role.equals("owner", ignoreCase = true) }

/** Filter for the Albums list. */
enum class AlbumsFilter(val label: String) {
    All("All"),
    Shared("Shared"),
    Mine("My albums"),
}

/** Filters [albums] by [filter] for the current user [myId]. */
fun filterAlbums(albums: List<AlbumDto>, filter: AlbumsFilter, myId: String): List<AlbumDto> = when (filter) {
    AlbumsFilter.All -> albums
    AlbumsFilter.Shared -> albums.filter { it.isShared }
    AlbumsFilter.Mine -> albums.filter { it.canDelete(myId) }
}

/** The Immich user id of the album's owner, if the response names one. */
val AlbumDto.ownerId: String? get() = albumUsers.firstOrNull { it.role == "owner" }?.user?.id

/**
 * Only the owner can delete an album (Immich answers others with 403). With no id for me (Immich users
 * not synced yet) or no owner in the response the menu shows, and a refusal says why (T-070).
 */
fun AlbumDto.canDelete(myId: String): Boolean = myId.isBlank() || ownerId == null || ownerId == myId

@Serializable
data class CreateAlbumUser(val userId: String, val role: String = "editor")

@Serializable
data class CreateAlbumRequest(
    val albumName: String,
    val assetIds: List<String> = emptyList(),
    val albumUsers: List<CreateAlbumUser>? = null,
)

@Serializable
data class ShareAlbumUsersRequest(val albumUsers: List<CreateAlbumUser>)

@Serializable
data class UpdateAlbumUserRequest(val role: String)

/** An Immich public shared link for an album (`GET /api/shared-links`, `POST /api/shared-links`). */
@Serializable
data class SharedLinkDto(
    val id: String,
    val key: String,
    val type: String = "ALBUM",
    val slug: String? = null,
    val description: String? = null,
    val expiresAt: String? = null,
    val allowDownload: Boolean = true,
    val allowUpload: Boolean = false,
    val showMetadata: Boolean = true,
    /** Immich returns the password string, a boolean, or null depending on version. */
    val password: JsonElement? = null,
)

/** True when this shared link requires a password. */
val SharedLinkDto.hasPassword: Boolean
    get() = when (val p = password) {
        is JsonPrimitive -> if (p.isString) p.content.isNotEmpty() else p.booleanOrNull == true
        else -> false
    }

/** Creates a public Immich share link for an album. No defaults on required fields: Json skips defaults. */
@Serializable
data class CreateSharedLinkRequest(
    val type: String,
    val albumId: String,
    val allowDownload: Boolean,
    val allowUpload: Boolean,
    val showMetadata: Boolean,
    val expiresAt: String? = null,
    val password: String? = null,
    val description: String? = null,
)

@Serializable
data class BulkIdsRequest(val ids: List<String>)

@Serializable
data class BulkIdResult(val id: String, val success: Boolean = false, val error: String? = null)

/** [personIds] and [tagIds]: only photos matching all of them (null is left out: Json skips defaults). */
@Serializable
data class SmartSearchRequest(
    val query: String,
    val page: Int = 1,
    val size: Int = 100,
    val personIds: List<String>? = null,
    val tagIds: List<String>? = null,
    /** "IMAGE" or "VIDEO"; null for both (T-071). */
    val type: String? = null,
)

/** A face group in Immich ("people"); unnamed ones have an empty name. */
@Serializable
data class PersonDto(
    val id: String,
    val name: String = "",
    val isHidden: Boolean = false,
    val thumbnailPath: String = "",
    val assetCount: Int = 0,
)

/** Full detail for one person: same fields as [PersonDto] plus an optional [albumId] auto-created by Immich. */
@Serializable
data class PersonDetailDto(
    val id: String,
    val name: String = "",
    val isHidden: Boolean = false,
    val thumbnailPath: String = "",
    val assetCount: Int = 0,
    val albumId: String? = null,
)

@Serializable
data class PeopleResponse(val people: List<PersonDto> = emptyList(), val hasNextPage: Boolean = false)

/** An Immich tag (hierarchical value like `"ai/type/nature"`, T-090). */
@Serializable
data class TagDto(val id: String, val name: String = "", val value: String = "")

/** Photos with a person and/or tag (T-052, T-090). No default values on required fields: Json skips defaults. */
@Serializable
data class MetadataSearchRequest(
    val personIds: List<String>,
    val page: Int,
    val size: Int,
    val order: String,
    /** "IMAGE" or "VIDEO"; null (left out) for both (T-071). */
    val type: String? = null,
    val tagIds: List<String>? = null,
)

/** A new Immich API key (T-104): only what the Picfort server's photo AI needs. */
@Serializable
data class ApiKeyCreateRequest(val name: String, val permissions: List<String>)

@Serializable
data class ApiKeyInfo(val id: String)

/** `secret` is shown once: the app hands it straight to the Picfort server. */
@Serializable
data class ApiKeyCreated(val secret: String, val apiKey: ApiKeyInfo)

/** Document/receipt OCR search (T-088). No defaults: the app's Json skips default values. */
@Serializable
data class OcrSearchRequest(val ocr: String, val type: String, val size: Int)

/** Trashed Immich assets query. No defaults: the app's Json skips default values. */
@Serializable
data class TrashSearchRequest(
    val withDeleted: Boolean,
    val trashedAfter: String,
    val page: Int,
    val size: Int,
    val order: String,
)

/** Search filter: everything, only photos or only videos (Immich asset type, T-071). */
enum class MediaFilter(val label: String, val immichType: String?) {
    All("All", null),
    Photos("Photos", "IMAGE"),
    Videos("Videos", "VIDEO"),
}

@Serializable
data class SearchAssetDto(
    val id: String,
    val type: String = "IMAGE",
    /** "H:MM:SS.ffffff" on older servers, milliseconds on newer ones. */
    val duration: JsonElement? = null,
    /** Immich asset status: "active", "trashed", or "deleted" (queued for permanent deletion). */
    val status: String? = null,
)

@Serializable
data class SearchAssetsPage(
    val items: List<SearchAssetDto> = emptyList(),
    /** Next page number as a string, or null on the last page. */
    val nextPage: String? = null,
)

@Serializable
data class SearchResponse(val assets: SearchAssetsPage = SearchAssetsPage())

interface CollectionsService {
    @GET("/api/albums")
    suspend fun albums(): List<AlbumDto>

    @GET("/api/albums/{id}")
    suspend fun album(@Path("id") albumId: String): AlbumDto

    @POST("/api/albums")
    suspend fun createAlbum(@Body body: CreateAlbumRequest): AlbumDto

    @PUT("/api/albums/{id}/users")
    suspend fun shareAlbum(@Path("id") albumId: String, @Body body: ShareAlbumUsersRequest): AlbumDto

    /** Updates one user's role in an album ("editor" or "viewer"). 204 No Content. */
    @PUT("/api/albums/{id}/user/{userId}")
    suspend fun updateAlbumUser(
        @Path("id") albumId: String,
        @Path("userId") userId: String,
        @Body body: UpdateAlbumUserRequest,
    ): Response<Unit>

    /** Removes a user from a shared album (or "me" to leave). 204 No Content. */
    @DELETE("/api/albums/{id}/user/{userId}")
    suspend fun removeAlbumUser(@Path("id") albumId: String, @Path("userId") userId: String): Response<Unit>

    /** Lists public shared links for an album. */
    @GET("/api/shared-links")
    suspend fun sharedLinks(@Query("albumId") albumId: String): List<SharedLinkDto>

    /** Creates a public shared link for an album. */
    @POST("/api/shared-links")
    suspend fun createSharedLink(@Body body: CreateSharedLinkRequest): SharedLinkDto

    /** Deletes (revokes) a public shared link. 204 No Content. */
    @DELETE("/api/shared-links/{id}")
    suspend fun deleteSharedLink(@Path("id") linkId: String): Response<Unit>

    /** The album only: its photos and videos stay in Immich. 204 No Content. */
    @DELETE("/api/albums/{id}")
    suspend fun deleteAlbum(@Path("id") albumId: String): Response<Unit>

    @PUT("/api/albums/{id}/assets")
    suspend fun addToAlbum(@Path("id") albumId: String, @Body body: BulkIdsRequest): List<BulkIdResult>

    /** Removes assets from the album (they stay in Immich). */
    @HTTP(method = "DELETE", path = "/api/albums/{id}/assets", hasBody = true)
    suspend fun removeFromAlbum(@Path("id") albumId: String, @Body body: BulkIdsRequest): List<BulkIdResult>

    /** CLIP "smart" search: natural-language queries like "dog on the beach". */
    @POST("/api/search/smart")
    suspend fun smartSearch(@Body body: SmartSearchRequest): SearchResponse

    /** Immich's order: favourites first, then those in the most photos. */
    @GET("/api/people")
    suspend fun people(
        @Query("page") page: Int,
        @Query("size") size: Int = 500,
        @Query("withHidden") withHidden: Boolean = false,
    ): PeopleResponse

    /** Full detail for one person, including [PersonDetailDto.albumId] when Immich has created one. */
    @GET("/api/people/{id}")
    suspend fun person(@Path("id") personId: String): PersonDetailDto

    @POST("/api/search/metadata")
    suspend fun metadataSearch(@Body body: MetadataSearchRequest): SearchResponse

    @POST("/api/search/metadata")
    suspend fun ocrSearch(@Body body: OcrSearchRequest): SearchResponse

    @GET("/api/tags")
    suspend fun tags(): List<TagDto>

    /** Immich memories ("On this day", birthdays) that are showing now, not trashed (T-096). */
    @GET("/api/memories")
    suspend fun memories(
        @Query("isUpcoming") isUpcoming: Boolean = false,
        @Query("isTrashed") isTrashed: Boolean = false,
    ): List<MemoryDto>

    /** Creates an API key for the logged-in user (T-104). */
    @POST("/api/api-keys")
    suspend fun createApiKey(@Body body: ApiKeyCreateRequest): ApiKeyCreated

    /** Deletes one of the user's API keys (T-104). */
    @DELETE("/api/api-keys/{id}")
    suspend fun deleteApiKey(@Path("id") id: String): Response<Unit>

    /** Deletes a tag from Immich (its photos stay). 204 No Content (T-092). */
    @DELETE("/api/tags/{id}")
    suspend fun deleteTag(@Path("id") tagId: String): Response<Unit>

    /** Lists trashed Immich assets via metadata search. */
    @POST("/api/search/metadata")
    suspend fun trashedAssets(@Body body: TrashSearchRequest): SearchResponse

    /** Restores specific assets from Immich's trash. */
    @POST("/api/trash/restore/assets")
    suspend fun restoreTrashedAssets(@Body body: BulkIdsRequest): Response<Unit>

    /** Restores every asset in Immich's trash. */
    @POST("/api/trash/restore")
    suspend fun restoreAllTrash(): Response<Unit>

    /** Permanently deletes every asset in Immich's trash. */
    @POST("/api/trash/empty")
    suspend fun emptyTrash(): Response<Unit>
}
