package com.github.ljarka.picfort.core.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * A video's transcript from the Picfort server (`POST /video-insights/batch`, T-122, T-123).
 * [segmentsJson] is the server's `[{"start", "end", "text"}]` (seconds), parsed by the Videos screen.
 * Descriptions live only in Immich (T-124), synced through [RemoteAssetExifEntity.description].
 */
@Entity(tableName = "video_insights")
data class VideoInsightEntity(
    @PrimaryKey val assetId: String,
    /** done | no_audio | too_long */
    val status: String,
    val language: String,
    val transcript: String,
    val segmentsJson: String,
    val updatedAt: String,
    /** True when the server's video AI picked this video for `ai/best/video` (T-125). */
    val isBest: Boolean = false,
)

/** Immich description of a video, from the synced EXIF. */
data class VideoDescription(val assetId: String, val description: String)

/** Place names of a video, from the synced EXIF (T-124). */
data class VideoLocation(val assetId: String, val city: String?, val state: String?, val country: String?)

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

    /** Place names of synced videos that have any (T-124, shown under the feed card). */
    @Query(
        """
        SELECT e.assetId AS assetId, e.city AS city, e.state AS state, e.country AS country
        FROM remote_asset_exif e
        INNER JOIN remote_assets a ON a.id = e.assetId
        WHERE a.isVideo = 1 AND (e.city IS NOT NULL OR e.state IS NOT NULL OR e.country IS NOT NULL)
        """,
    )
    fun observeVideoLocations(): Flow<List<VideoLocation>>
}
