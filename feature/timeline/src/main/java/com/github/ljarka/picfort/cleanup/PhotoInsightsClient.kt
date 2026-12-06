package com.github.ljarka.picfort.cleanup

import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class CleanupFilter(val label: String, val queryParam: String) {
    LowQuality("Low quality", "low_quality"),
    Documents("Screenshots & docs", "documents"),

    /** Photos the AI marked `is_sensitive` (ID cards, bank or medical papers): better not kept at all. */
    Sensitive("Sensitive", "sensitive"),
    Similar("Similar", "similar"),
    LargeFiles("Large files", "large_files"),
}

@Serializable
data class PhotoInsightsStatus(
    val enabled: Boolean = false,
    val model: String = "",
    @SerialName("analyzed_count") val analyzedCount: Int = 0,
    @SerialName("cleanup_count") val cleanupCount: Int = 0,
    val running: Boolean = false,
)

@Serializable
data class CleanupCandidateDto(
    @SerialName("asset_id") val assetId: String,
    val scene: String = "",
    val category: String = "photo",
    @SerialName("is_nature") val isNature: Boolean = false,
    val quality: Int = 3,
    val issues: List<String> = emptyList(),
    @SerialName("cleanup_reason") val cleanupReason: String = "",
    @SerialName("analyzed_at") val analyzedAt: String = "",
    @SerialName("is_sensitive") val isSensitive: Boolean = false,
    val fileSizeBytes: Long? = null,
    @SerialName("is_video") val isVideo: Boolean = false,
    val durationMs: Long? = null,
)

/** One analyzed asset from `/photo-insights/labels`: `[id, category, sensitive 0/1]` (T-102). */
@Serializable
private data class LabelsResponse(val items: List<kotlinx.serialization.json.JsonArray> = emptyList())

data class AiLabel(val assetId: String, val category: String, val sensitive: Boolean)

/** `/photo-insights/labels` fetched with If-None-Match: [labels] is null when unchanged (304). */
data class AiLabelsFetch(val labels: List<AiLabel>?, val etag: String?)

@Serializable
private data class DeleteBatchRequest(@SerialName("asset_ids") val assetIds: List<String>)

/** Ids per `POST /photo-insights/delete-batch`, the server's limit. */
private const val DELETE_BATCH_MAX = 500

/** Whether the photo AI covers the logged-in user's own library (T-104). */
@Serializable
data class MyLibraryStatus(
    @SerialName("ai_enabled") val aiEnabled: Boolean = false,
    val enabled: Boolean = false,
    /** The server's own IMMICH_API_KEY is this user's: covered without a key of their own. */
    @SerialName("via_server") val viaServer: Boolean = false,
    @SerialName("key_id") val keyId: String = "",
    val analyzed: Int = 0,
    val images: Int? = null,
    @SerialName("last_error") val lastError: String? = null,
    /** Immich permissions the server was refused on this user's own key (T-141): renew the key. */
    @SerialName("missing_permissions") val missingPermissions: List<String> = emptyList(),
)

@Serializable
private data class MyLibraryKey(@SerialName("api_key") val apiKey: String, @SerialName("key_id") val keyId: String)

@Serializable
private data class RemovedKey(@SerialName("key_id") val keyId: String = "")

@Serializable
private data class CleanupResponse(val items: List<CleanupCandidateDto> = emptyList())

@Serializable
data class AlbumSuggestionDto(
    @SerialName("cluster_key") val clusterKey: String,
    val title: String,
    val subtitle: String = "",
    @SerialName("cover_asset_id") val coverAssetId: String,
    @SerialName("asset_ids") val assetIds: List<String> = emptyList(),
    @SerialName("start_date") val startDate: String = "",
    @SerialName("end_date") val endDate: String = "",
)

@Serializable
private data class AlbumSuggestionsResponse(val items: List<AlbumSuggestionDto> = emptyList())

@Serializable
data class SimilarGroupDto(
    @SerialName("group_key") val groupKey: String,
    @SerialName("asset_ids") val assetIds: List<String> = emptyList(),
    @SerialName("best_asset_id") val bestAssetId: String = "",
    val reason: String = "",
    @SerialName("taken_at") val takenAt: String = "",
)

@Serializable
private data class SimilarGroupsResponse(val items: List<SimilarGroupDto> = emptyList())

/**
 * Reads AI photo insights stored on the Picfort server (ADR 0019, T-089).
 * The app never talks to Ollama directly: it only displays and acts on stored candidates.
 */
@Singleton
class PhotoInsightsClient @Inject constructor(private val server: PicfortServerClient, private val json: Json) {
    val isConfigured: Boolean get() = server.isConfigured

    suspend fun status(): PhotoInsightsStatus? {
        if (!server.isConfigured) return null
        return runCatching {
            val url = server.base().newBuilder()
                .addPathSegment("photo-insights")
                .addPathSegment("status")
                .build()
            val reply = server.execute(Request.Builder().url(url).get().build()) {
                PicfortServerException.Other("Photo insights not available on this server")
            }
            json.decodeFromString<PhotoInsightsStatus>(reply.body)
        }.getOrNull()
    }

    private fun myLibraryUrl() = server.base().newBuilder()
        .addPathSegment("photo-insights")
        .addPathSegment("my-library")
        .build()

    /** The logged-in user's library on the photo AI (T-104); null when the server can't say. */
    suspend fun myLibrary(): MyLibraryStatus? {
        if (!server.isConfigured) return null
        return runCatching {
            val reply = server.execute(Request.Builder().url(myLibraryUrl()).get().build()) {
                PicfortServerException.Other("Photo insights not available on this server")
            }
            json.decodeFromString<MyLibraryStatus>(reply.body)
        }.getOrNull()
    }

    /** Hands the user's new Immich key to the server; throws with the server's reason when refused. */
    suspend fun addMyLibrary(apiKey: String, keyId: String): MyLibraryStatus {
        val body = json.encodeToString(MyLibraryKey.serializer(), MyLibraryKey(apiKey, keyId))
            .toRequestBody("application/json".toMediaType())
        val reply = server.execute(Request.Builder().url(myLibraryUrl()).put(body).build()) {
            PicfortServerException.Other("The Picfort server refused the key")
        }
        return json.decodeFromString<MyLibraryStatus>(reply.body)
    }

    /** Forgets the user's key on the server; returns its Immich key id ("" if unknown). */
    suspend fun removeMyLibrary(): String {
        val reply = server.execute(Request.Builder().url(myLibraryUrl()).delete().build()) {
            PicfortServerException.Other("No key stored for you")
        }
        return json.decodeFromString<RemovedKey>(reply.body).keyId
    }

    /**
     * Every asset the server's photo AI analyzed (T-102, T-099); throws when unavailable.
     * With [knownEtag], an unchanged set comes back as `labels = null` without a download (T-109).
     */
    suspend fun labels(knownEtag: String? = null): AiLabelsFetch {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment("labels")
            .build()
        val request = Request.Builder().url(url).get()
            .apply { knownEtag?.let { header("If-None-Match", it) } }
            .build()
        val reply = server.execute(request) {
            PicfortServerException.Other("Photo insights not available on this server")
        }
        if (reply.code == 304) return AiLabelsFetch(labels = null, etag = reply.etag ?: knownEtag)
        return AiLabelsFetch(parseLabels(reply.body), reply.etag)
    }

    private fun parseLabels(body: String): List<AiLabel> =
        json.decodeFromString<LabelsResponse>(body).items.mapNotNull { row ->
            val id = (row.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
            val category = (row.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "photo"
            val sensitive = (row.getOrNull(2) as? kotlinx.serialization.json.JsonPrimitive)?.content == "1"
            AiLabel(id, category, sensitive)
        }

    suspend fun cleanup(filter: CleanupFilter = CleanupFilter.LowQuality, limit: Int = 100): List<CleanupCandidateDto> {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment("cleanup")
            .addQueryParameter("filter", filter.queryParam)
            .addQueryParameter("limit", limit.toString())
            .build()
        val reply = server.execute(Request.Builder().url(url).get().build()) {
            PicfortServerException.Other("Photo insights not available on this server")
        }
        return json.decodeFromString<CleanupResponse>(reply.body).items
    }

    suspend fun dismiss(assetId: String) {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment(assetId)
            .addPathSegment("dismiss")
            .build()
        val body = "{}".toRequestBody("application/json".toMediaType())
        server.execute(Request.Builder().url(url).post(body).build()) {
            PicfortServerException.Other("Photo insight not found")
        }
    }

    /**
     * Forgets the insights of trashed photos in one call per [DELETE_BATCH_MAX] ids (T-109). A
     * server without the batch endpoint (404, or 405 because Flask matches `/photo-insights/<id>`
     * with DELETE only) gets the old one-by-one deletes. Best-effort: photos the server refuses
     * (someone else's) are skipped.
     */
    suspend fun deleteRecords(assetIds: List<String>) {
        deleteRecordsWithFallback(
            assetIds = assetIds,
            deleteBatch = { chunk ->
                val url = server.base().newBuilder()
                    .addPathSegment("photo-insights")
                    .addPathSegment("delete-batch")
                    .build()
                val body = json.encodeToString(DeleteBatchRequest.serializer(), DeleteBatchRequest(chunk))
                    .toRequestBody("application/json".toMediaType())
                server.execute(Request.Builder().url(url).post(body).build()) {
                    PicfortServerException.Other("No batch delete on this server", httpCode = 404)
                }
            },
            deleteOne = ::deleteRecord,
        )
    }

    suspend fun deleteRecord(assetId: String) {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment(assetId)
            .build()
        server.execute(Request.Builder().url(url).delete().build()) {
            PicfortServerException.Other("Photo insight not found")
        }
    }

    /** Pending album suggestions grouped by location/date on the Picfort server (T-098). */
    suspend fun albumSuggestions(): List<AlbumSuggestionDto> {
        if (!server.isConfigured) return emptyList()
        return runCatching {
            val url = server.base().newBuilder()
                .addPathSegment("photo-insights")
                .addPathSegment("album-suggestions")
                .build()
            val reply = server.execute(Request.Builder().url(url).get().build()) {
                PicfortServerException.Other("Album suggestions not available")
            }
            json.decodeFromString<AlbumSuggestionsResponse>(reply.body).items
        }.getOrDefault(emptyList())
    }

    suspend fun dismissAlbumSuggestion(clusterKey: String) = postAlbumSuggestionAction(clusterKey, "dismiss")

    suspend fun markAlbumSuggestionCreated(clusterKey: String) = postAlbumSuggestionAction(clusterKey, "created")

    /** Near-duplicate burst groups with an AI-selected best shot. */
    suspend fun similarGroups(limit: Int = 50): List<SimilarGroupDto> {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment("similar")
            .addQueryParameter("limit", limit.toString())
            .build()
        val reply = server.execute(Request.Builder().url(url).get().build()) {
            PicfortServerException.Other("Similar photos not available on this server")
        }
        return json.decodeFromString<SimilarGroupsResponse>(reply.body).items
    }

    suspend fun dismissSimilarGroup(groupKey: String) = postSimilarGroupAction(groupKey, "dismiss")

    suspend fun resolveSimilarGroup(groupKey: String) = postSimilarGroupAction(groupKey, "resolve")

    private suspend fun postSimilarGroupAction(groupKey: String, action: String) {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment("similar")
            .addPathSegment(groupKey)
            .addPathSegment(action)
            .build()
        val body = "{}".toRequestBody("application/json".toMediaType())
        server.execute(Request.Builder().url(url).post(body).build()) {
            PicfortServerException.Other("Similar group not found")
        }
    }

    private suspend fun postAlbumSuggestionAction(clusterKey: String, action: String) {
        val url = server.base().newBuilder()
            .addPathSegment("photo-insights")
            .addPathSegment("album-suggestions")
            .addPathSegment(clusterKey)
            .addPathSegment(action)
            .build()
        val body = "{}".toRequestBody("application/json".toMediaType())
        server.execute(Request.Builder().url(url).post(body).build()) {
            PicfortServerException.Other("Album suggestion not found")
        }
    }
}

internal suspend fun deleteRecordsWithFallback(
    assetIds: List<String>,
    deleteBatch: suspend (List<String>) -> Unit,
    deleteOne: suspend (String) -> Unit,
) {
    for (chunk in assetIds.distinct().chunked(DELETE_BATCH_MAX)) {
        try {
            deleteBatch(chunk)
        } catch (e: PicfortServerException.Other) {
            if (e.httpCode != 404 && e.httpCode != 405) throw e
            for (id in chunk) {
                try {
                    deleteOne(id)
                } catch (_: PicfortServerException) {
                    // Not found or someone else's: nothing left to forget.
                }
            }
        }
    }
}
