package com.github.ljarka.picfort.videos

import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.database.VideoInsightEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoInsightsTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val captions = listOf(
        TranscriptSegment(0L, 5_210L, "Cześć babciu!"),
        TranscriptSegment(5_210L, 11_010L, "Zobacz, jak jeżdżę."),
        // A pause the server skipped: 11.01 s .. 20.2 s.
        TranscriptSegment(20_200L, 30_000L, "Jutro jedziemy nad morze."),
    )

    @Test
    fun `activeCaptionAt finds the caption spoken at a position`() {
        assertEquals(0, activeCaptionAt(captions, 0L))
        assertEquals(0, activeCaptionAt(captions, 5_209L))
        assertEquals(1, activeCaptionAt(captions, 5_210L)) // end is exclusive, the next one starts
        assertEquals(2, activeCaptionAt(captions, 29_999L))
    }

    @Test
    fun `activeCaptionAt is null in pauses, outside the captions and without any`() {
        assertNull(activeCaptionAt(captions, 15_000L))
        assertNull(activeCaptionAt(captions, 30_000L))
        assertNull(activeCaptionAt(captions, -1L))
        assertNull(activeCaptionAt(emptyList(), 1_000L))
    }

    @Test
    fun `segments survive the Room round trip in milliseconds and time order`() {
        val dto = VideoInsightDto(
            assetId = "v1",
            status = "done",
            transcript = "Raz. Dwa.",
            segments = listOf(
                SegmentDto(start = 7.0, end = 12.25, text = " Dwa. "),
                SegmentDto(start = 0.0, end = 7.0, text = "Raz."),
                SegmentDto(start = 12.25, end = 13.0, text = "  "),
            ),
        )
        val entity = dto.toEntity(json)
        assertEquals("Raz. Dwa.", entity.transcript)
        assertEquals(
            listOf(TranscriptSegment(0L, 7_000L, "Raz."), TranscriptSegment(7_000L, 12_250L, "Dwa.")),
            parseSegments(entity.segmentsJson, json),
        )
    }

    @Test
    fun `caption times round down`() {
        assertEquals("0:00", formatCaptionTime(0L))
        assertEquals("0:00", formatCaptionTime(999L))
        assertEquals("1:05", formatCaptionTime(65_400L))
        assertEquals("1:00:01", formatCaptionTime(3_601_000L))
    }

    @Test
    fun `unreadable or empty segments give no captions`() {
        assertEquals(emptyList<TranscriptSegment>(), parseSegments("not json", json))
        assertEquals(emptyList<TranscriptSegment>(), parseSegments("", json))
    }

    @Test
    fun `server answer parses with unknown fields`() {
        val body = """{"asset_id":"v1","status":"no_audio","summary":"Tata","duration_sec":12.5,
            |"segments":[{"start":0,"end":1.5,"text":"Hej"}],"updated_at":"2026-12-04T02:00:00Z"}
        """.trimMargin()
        val dto = json.decodeFromString(VideoInsightDto.serializer(), body)
        assertEquals("no_audio", dto.status)
        assertEquals(listOf(SegmentDto(0.0, 1.5, "Hej")), dto.segments)
    }

    @Test
    fun `fetch asks in chunks of 200 distinct ids`() = runBlocking {
        val asked = mutableListOf<List<String>>()
        val ids = (1..450).map { "v$it" } + "v1"
        val items = fetchInsightsInChunks(ids) { chunk ->
            asked += chunk
            chunk.take(1).map { VideoInsightDto(assetId = it) }
        }
        assertEquals(listOf(200, 200, 50), asked.map { it.size })
        assertEquals(listOf("v1", "v201", "v401"), items.map { it.assetId })
    }

    @Test
    fun `a server without video AI stops after the first chunk`() = runBlocking {
        var calls = 0
        val items = fetchInsightsInChunks((1..450).map { "v$it" }) {
            calls++
            null
        }
        assertEquals(1, calls)
        assertTrue(items.isEmpty())
    }

    private fun video(id: String, type: AssetType = AssetType.REMOTE) = VideoItem(
        id = id,
        type = type,
        dateTaken = 0L,
        ratio = null,
        durationMs = null,
        thumbhash = null,
        isPartner = false,
        thumbnailUrl = "",
        previewUrl = "",
        videoUrl = "",
    )

    private fun insight(id: String) = VideoInsightEntity(
        assetId = id,
        status = "done",
        language = "pl",
        transcript = "Żółw idzie",
        segmentsJson = """[{"start":0,"end":2,"text":"Żółw idzie"}]""",
        updatedAt = "",
    )

    @Test
    fun `Immich description is the only text source, its first paragraph the title, phone videos get nothing`() {
        val videos = withInsights(
            videos = listOf(video("v1"), video("v2"), video("v3"), video("v1", AssetType.LOCAL)),
            insights = mapOf("v1" to insight("v1"), "v2" to insight("v2")),
            immichDescriptions = mapOf(
                "v1" to "Rower\n\nOla jedzie.",
                "v2" to "Z Immicha",
                "v3" to "Tylko Immich",
            ),
            json = json,
            locations = mapOf("v1" to "Kraków, Polska"),
        )
        assertEquals(listOf("Rower", null, null, null), videos.map { it.summary })
        assertEquals(listOf("Ola jedzie.", "Z Immicha", "Tylko Immich", null), videos.map { it.description })
        assertEquals(listOf("Kraków, Polska", null, null, null), videos.map { it.location })
        assertEquals(listOf(true, true, false, false), videos.map { it.hasTranscript })
    }

    @Test
    fun `search ignores case and Polish accents and needs every word`() {
        val videos = withInsights(
            videos = listOf(video("v1"), video("v2")),
            insights = mapOf("v1" to insight("v1")),
            immichDescriptions = mapOf("v1" to "Wycieczka\n\nNad jeziorem", "v2" to "Urodziny Stasia"),
            json = json,
        )
        assertEquals(listOf("v1"), filterVideos(videos, "zolw").map { it.id })
        assertEquals(listOf("v1"), filterVideos(videos, "JEZIOREM wycieczka").map { it.id })
        assertEquals(listOf("v2"), filterVideos(videos, "stasia").map { it.id })
        assertTrue(filterVideos(videos, "zolw stasia").isEmpty())
        assertEquals(2, filterVideos(videos, "  ").size)
        assertFalse(foldForSearch("Łódź").contains('ł'))
        assertEquals("lodz", foldForSearch("Łódź"))
    }
}
