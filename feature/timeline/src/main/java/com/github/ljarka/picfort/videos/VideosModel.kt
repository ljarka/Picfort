package com.github.ljarka.picfort.videos

import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.database.VideoInsightEntity
import com.github.ljarka.picfort.ui.timeline.TimelineIndex
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.json.Json

/** Minimum portrait aspect ratio for feed cards (4:5, Instagram-style). */
const val MIN_FEED_ASPECT_RATIO = 0.8f

/** Maximum landscape aspect ratio for feed cards (16:9, so horizontal videos aren't cropped). */
const val MAX_FEED_ASPECT_RATIO = 16f / 9f

/** Aspect ratio threshold above which a video is treated as horizontal (landscape). */
private const val LANDSCAPE_RATIO_THRESHOLD = 1.05f

/** One video shown in the Instagram-style feed and TikTok-style full-screen pager. */
data class VideoItem(
    val id: String,
    val type: AssetType,
    /** Wall-clock time taken stored as UTC epoch millis (matching [TimelineAsset.dateTaken]). */
    val dateTaken: Long,
    /** Display width / height, or null when unknown. */
    val ratio: Float?,
    val durationMs: Long?,
    val thumbhash: String?,
    val isPartner: Boolean,
    val thumbnailUrl: String,
    val previewUrl: String,
    val videoUrl: String,
    /** Title: the first paragraph of the Immich description (the video AI writes it there, T-124). */
    val summary: String? = null,
    /** The Immich description without its title paragraph; the only description source (T-124). */
    val description: String? = null,
    /** "City, State, Country" from the synced Immich EXIF, when known (T-124). */
    val location: String? = null,
    /** Captions in time order, from the server's transcript (T-123). */
    val segments: List<TranscriptSegment> = emptyList(),
) {
    val hasTranscript: Boolean get() = segments.isNotEmpty()

    /** Stable key across remote and local assets. */
    val key: String get() = "${type.name}:$id"

    /** True when the video is wider than tall (e.g. 16:9 or 4:3 horizontal recordings). */
    val isLandscape: Boolean get() = (ratio ?: 1f) > LANDSCAPE_RATIO_THRESHOLD

    /** Clamped aspect ratio for feed cards so horizontal videos show uncropped and tall ones stay compact. */
    val feedAspectRatio: Float get() = (ratio ?: (16f / 9f)).coerceIn(MIN_FEED_ASPECT_RATIO, MAX_FEED_ASPECT_RATIO)
}

/**
 * Adds the Immich description (title + text, the only source since T-124), the EXIF place and the
 * server's captions to [videos]. Only remote videos have any of these.
 */
fun withInsights(
    videos: List<VideoItem>,
    insights: Map<String, VideoInsightEntity>,
    immichDescriptions: Map<String, String>,
    json: Json,
    locations: Map<String, String?> = emptyMap(),
): List<VideoItem> = videos.map { video ->
    if (video.type != AssetType.REMOTE) return@map video
    val insight = insights[video.id]
    val (summary, description) = splitVideoDescription(immichDescriptions[video.id])
    video.copy(
        summary = summary,
        description = description,
        location = locations[video.id],
        segments = insight?.let { parseSegments(it.segmentsJson, json) }.orEmpty(),
    )
}

/**
 * The Immich description as title and text: the first paragraph is the title (the video AI writes
 * "title\n\ndescription" into Immich, T-124), the rest is the description. A single paragraph is
 * all description, no title.
 */
fun splitVideoDescription(text: String?): Pair<String?, String?> {
    val trimmed = text?.trim().orEmpty()
    if (trimmed.isEmpty()) return null to null
    val cut = trimmed.indexOf("\n\n")
    if (cut < 0) return null to trimmed
    val title = trimmed.substring(0, cut).trim().ifEmpty { null }
    val rest = trimmed.substring(cut + 2).trim().ifEmpty { null }
    return title to rest
}

/** "Kraków, małopolskie, Polska" from EXIF place names, skipping blanks and repeats; null when empty. */
fun formatVideoLocation(city: String?, state: String?, country: String?): String? =
    listOfNotNull(city, state, country).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { null }

/** Videos whose title, description or transcript contains every word of [query] (case and accents ignored). */
fun filterVideos(videos: List<VideoItem>, query: String): List<VideoItem> {
    val words = foldForSearch(query).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return videos
    return videos.filter { video ->
        val haystack = foldForSearch(
            listOfNotNull(video.summary, video.description, video.segments.joinToString(" ") { it.text })
                .joinToString(" "),
        )
        words.all { it in haystack }
    }
}

private val COMBINING_MARKS = Regex("\\p{Mn}+")

/** Lower case without accents, with Polish ł → l, so "zolw" finds "Żółw". */
internal fun foldForSearch(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .replace('ł', 'l')

/** Layout snapshot of one visible video card in the feed, used to pick the auto-playing item. */
data class VisibleFeedItem(val index: Int, val offset: Int, val size: Int)

/** Extracts all videos from [index], preserving its newest-first, deduplicated order. */
fun extractVideos(
    index: TimelineIndex,
    thumbnailUrl: (id: String, type: AssetType) -> String,
    previewUrl: (id: String, type: AssetType) -> String,
    videoUrl: (id: String, type: AssetType) -> String,
): List<VideoItem> = buildList {
    for (month in index.months) {
        for (asset in month.assets) {
            if (!asset.isVideo) continue
            add(
                VideoItem(
                    id = asset.id,
                    type = asset.type,
                    dateTaken = asset.dateTaken,
                    ratio = asset.ratio,
                    durationMs = asset.durationMs,
                    thumbhash = asset.thumbhash,
                    isPartner = asset.isPartner,
                    thumbnailUrl = thumbnailUrl(asset.id, asset.type),
                    previewUrl = previewUrl(asset.id, asset.type),
                    videoUrl = videoUrl(asset.id, asset.type),
                ),
            )
        }
    }
}

/**
 * Picks which video card in the feed should auto-play: the topmost item at least half visible
 * inside `[viewportStart, viewportEnd]`; when none is, the one with the largest visible part
 * (ties go to the higher item). Playback follows the top of the list, not its center (T-124).
 */
fun pickActiveFeedVideoIndex(visibleItems: List<VisibleFeedItem>, viewportStart: Int, viewportEnd: Int): Int? {
    if (visibleItems.isEmpty() || viewportEnd <= viewportStart) return null
    var fallbackIndex: Int? = null
    var fallbackVisible = 0

    for (item in visibleItems.sortedBy { it.index }) {
        if (item.size <= 0) continue
        val top = maxOf(item.offset, viewportStart)
        val bottom = minOf(item.offset + item.size, viewportEnd)
        val visible = (bottom - top).coerceAtLeast(0)
        if (visible <= 0) continue
        if (visible * 2 >= item.size) return item.index
        if (visible > fallbackVisible) {
            fallbackVisible = visible
            fallbackIndex = item.index
        }
    }
    return fallbackIndex
}

/** Formats milliseconds as `m:ss` or `h:mm:ss`, or null when missing / non-positive. */
fun formatVideoDuration(durationMs: Long?): String? {
    if (durationMs == null || durationMs <= 0L) return null
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(1L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** Formats a wall-clock UTC timestamp (as stored by [TimelineAsset.dateTaken]) for card headers. */
fun formatVideoDate(dateTakenUtcMillis: Long, locale: Locale = Locale.getDefault()): String {
    if (dateTakenUtcMillis <= 0L) return ""
    val formatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    return Instant.ofEpochMilli(dateTakenUtcMillis).atZone(ZoneOffset.UTC).format(formatter)
}
