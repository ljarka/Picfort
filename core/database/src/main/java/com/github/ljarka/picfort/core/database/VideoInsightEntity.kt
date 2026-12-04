package com.github.ljarka.picfort.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A video's transcript and AI description from the Picfort server (`POST /video-insights/batch`, T-122, T-123).
 * [segmentsJson] is the server's `[{"start", "end", "text"}]` (seconds), parsed by the Videos screen.
 */
@Entity(tableName = "video_insights")
data class VideoInsightEntity(
    @PrimaryKey val assetId: String,
    /** done | no_audio | too_long */
    val status: String,
    val language: String,
    val summary: String,
    val description: String,
    val transcript: String,
    val segmentsJson: String,
    val updatedAt: String,
)

/** Immich description of a video, from the synced EXIF. */
data class VideoDescription(val assetId: String, val description: String)

@Dao
interface VideoInsightsDao {
    @Query("SELECT * FROM video_insights")
    fun observeAll(): Flow<List<VideoInsightEntity>>

    @Upsert
    suspend fun upsertAll(items: List<VideoInsightEntity>)

    /** Non-empty Immich descriptions of synced videos (T-123 fallback when there is no AI description). */
    @Query(
        """
        SELECT e.assetId AS assetId, e.description AS description FROM remote_asset_exif e
        INNER JOIN remote_assets a ON a.id = e.assetId
        WHERE a.isVideo = 1 AND e.description IS NOT NULL AND e.description != ''
        """,
    )
    fun observeVideoDescriptions(): Flow<List<VideoDescription>>
}
