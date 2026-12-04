package com.github.ljarka.picfort.videos

import com.github.ljarka.picfort.core.database.VideoInsightEntity
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Ids per `POST /video-insights/batch`, the server's limit (T-122). */
internal const val VIDEO_INSIGHTS_BATCH_MAX = 200

/** One caption: the server cuts the audio at pauses into pieces of a few seconds (ADR 0022). */
data class TranscriptSegment(val startMs: Long, val endMs: Long, val text: String)

/** The server's segment, times in seconds. */
@Serializable
data class SegmentDto(val start: Double = 0.0, val end: Double = 0.0, val text: String = "")

/** One video's transcript and AI description from `/video-insights/batch` (T-122). */
@Serializable
data class VideoInsightDto(
    @SerialName("asset_id") val assetId: String,
    val status: String = "",
    val language: String = "",
    val summary: String = "",
    val description: String = "",
    val transcript: String = "",
    val segments: List<SegmentDto> = emptyList(),
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
private data class BatchRequest(@SerialName("asset_ids") val assetIds: List<String>)

@Serializable
private data class BatchResponse(val items: Map<String, VideoInsightDto> = emptyMap())

private val segmentsSerializer = ListSerializer(SegmentDto.serializer())

fun VideoInsightDto.toEntity(json: Json): VideoInsightEntity = VideoInsightEntity(
    assetId = assetId,
    status = status,
    language = language,
    summary = summary.trim(),
    description = description.trim(),
    transcript = transcript.trim(),
    segmentsJson = json.encodeToString(segmentsSerializer, segments),
    updatedAt = updatedAt,
)

/** Captions from the cached `segmentsJson`, in time order; unreadable JSON gives none. */
fun parseSegments(segmentsJson: String, json: Json): List<TranscriptSegment> {
    if (segmentsJson.isBlank()) return emptyList()
    val dtos = runCatching { json.decodeFromString(segmentsSerializer, segmentsJson) }.getOrNull().orEmpty()
    return dtos.mapNotNull { seg ->
        val text = seg.text.trim()
        if (text.isEmpty()) return@mapNotNull null
        val start = (seg.start * 1000).toLong().coerceAtLeast(0L)
        TranscriptSegment(startMs = start, endMs = (seg.end * 1000).toLong().coerceAtLeast(start), text = text)
    }.sortedBy { it.startMs }
}

/** A caption's start as `m:ss` (or `h:mm:ss`), rounded down: the first one is 0:00. */
fun formatCaptionTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val sec = total % 60L
    return if (h >
        0L
    ) {
        "$h:${m.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')}"
    } else {
        "$m:${sec.toString().padStart(2, '0')}"
    }
}

/**
 * Index of the caption spoken at [positionMs], or null between captions (in a pause the server
 * skipped) and before the first or after the last one. `start <= position < end`.
 */
fun activeCaptionAt(segments: List<TranscriptSegment>, positionMs: Long): Int? {
    if (segments.isEmpty() || positionMs < 0L) return null
    var low = 0
    var high = segments.lastIndex
    while (low <= high) {
        val mid = (low + high) ushr 1
        val seg = segments[mid]
        when {
            positionMs < seg.startMs -> high = mid - 1
            positionMs >= seg.endMs -> low = mid + 1
            else -> return mid
        }
    }
    return null
}

/**
 * Fetches insights in chunks of [VIDEO_INSIGHTS_BATCH_MAX]. [post] answers null when the server has
 * no video AI (older server, 404): then nothing more is asked.
 */
internal suspend fun fetchInsightsInChunks(
    assetIds: List<String>,
    post: suspend (List<String>) -> List<VideoInsightDto>?,
): List<VideoInsightDto> {
    val out = mutableListOf<VideoInsightDto>()
    for (chunk in assetIds.distinct().chunked(VIDEO_INSIGHTS_BATCH_MAX)) {
        val items = post(chunk) ?: break
        out += items
    }
    return out
}

/**
 * Reads video transcripts and AI descriptions stored on the Picfort server (ADR 0022, T-122).
 * Like the photo AI, the app never talks to the speech or language models itself.
 */
@Singleton
class VideoInsightsClient @Inject constructor(private val server: PicfortServerClient, private val json: Json) {
    val isConfigured: Boolean get() = server.isConfigured

    /** Insights of the analyzed videos among [assetIds]; empty without a Picfort server or video AI. */
    suspend fun fetch(assetIds: List<String>): List<VideoInsightDto> {
        if (!server.isConfigured || assetIds.isEmpty()) return emptyList()
        return fetchInsightsInChunks(assetIds) { chunk ->
            val url = server.base().newBuilder()
                .addPathSegment("video-insights")
                .addPathSegment("batch")
                .build()
            val body = json.encodeToString(BatchRequest.serializer(), BatchRequest(chunk))
                .toRequestBody("application/json".toMediaType())
            try {
                val reply = server.execute(Request.Builder().url(url).post(body).build()) {
                    PicfortServerException.Other("No video AI on this server", httpCode = 404)
                }
                json.decodeFromString(BatchResponse.serializer(), reply.body).items.values.toList()
            } catch (e: PicfortServerException.Other) {
                if (e.httpCode == 404) null else throw e
            }
        }
    }
}
