package com.github.ljarka.picfort.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Rows the timeline shows (ADR 0005, rule 6): in the timeline (not archived, hidden or
 * locked), not in the trash, owned by the user or by a partner shown in the timeline, and
 * not a non-primary member of a stack. `a` is `remote_assets`.
 */
private const val TIMELINE_FILTER = """
    a.visibility = 'timeline' AND a.deletedAt IS NULL AND a.localDateTime IS NOT NULL
    AND (a.ownerId = :userId OR a.ownerId IN (SELECT sharedById FROM partners WHERE inTimeline = 1))
    AND (a.stackId IS NULL
        OR NOT EXISTS (SELECT 1 FROM remote_stacks s WHERE s.id = a.stackId)
        OR a.id = (SELECT s.primaryAssetId FROM remote_stacks s WHERE s.id = a.stackId))
"""

/** An Immich asset owned by the user that exceeds a size threshold, for Clean up -> Large files. */
data class LargeRemoteAsset(
    val id: String,
    val isVideo: Boolean,
    val duration: Long?,
    val originalFileName: String?,
    val fileSizeInByte: Long,
)

@Dao
interface RemoteAssetsDao {

    @Upsert
    suspend fun upsertAssets(assets: List<RemoteAssetEntity>)

    /** Unknown ids are fine: a full stream deletes assets this copy never had. */
    @Query("DELETE FROM remote_assets WHERE id IN (:ids)")
    suspend fun deleteAssets(ids: List<String>)

    @Upsert
    suspend fun upsertStacks(stacks: List<RemoteStackEntity>)

    @Query("DELETE FROM remote_stacks WHERE id IN (:ids)")
    suspend fun deleteStacks(ids: List<String>)

    @Upsert
    suspend fun upsertPartners(partners: List<PartnerEntity>)

    @Query("DELETE FROM partners WHERE sharedById IN (:ids)")
    suspend fun deletePartners(ids: List<String>)

    @Query("DELETE FROM remote_assets")
    suspend fun clearAssets()

    @Query("DELETE FROM remote_stacks")
    suspend fun clearStacks()

    @Query("DELETE FROM partners")
    suspend fun clearPartners()

    @Query("SELECT * FROM sync_state WHERE id = 0")
    suspend fun syncState(): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE id = 0")
    fun syncStateFlow(): Flow<SyncStateEntity?>

    @Upsert
    suspend fun setSyncState(state: SyncStateEntity)

    @Query("DELETE FROM sync_state")
    suspend fun clearSyncState()

    /**
     * The whole timeline, newest first; re-emits on every change to the tables.
     *
     * [Transaction] keeps the read on one snapshot: the result spans several CursorWindows, and
     * a delete between window fills (e.g. Clean up trashing photos) otherwise leaves the cursor's
     * row count stale and crashes with "Couldn't read row N, col 0 from CursorWindow".
     */
    @Transaction
    @Query("SELECT * FROM remote_assets a WHERE $TIMELINE_FILTER ORDER BY a.localDateTime DESC, a.id")
    fun timelineAll(userId: String): Flow<List<RemoteAssetEntity>>

    /**
     * Timeline assets taken (local time, [localDateTime] in ms) on one of [monthDays] ("MM-DD")
     * from [fromMillis] on, newest first. The caller keeps the exact days it wants (T-055).
     */
    @Query(
        "SELECT * FROM remote_assets a WHERE $TIMELINE_FILTER AND a.localDateTime >= :fromMillis" +
            " AND strftime('%m-%d', a.localDateTime / 1000, 'unixepoch') IN (:monthDays)" +
            " ORDER BY a.localDateTime DESC, a.id",
    )
    suspend fun takenOnMonthDays(userId: String, fromMillis: Long, monthDays: List<String>): List<RemoteAssetEntity>

    /** Who owns an Immich asset in the local copy; null when it isn't there (e.g. a shared album's). */
    @Query("SELECT ownerId FROM remote_assets WHERE id = :id")
    suspend fun ownerOf(id: String): String?

    @Query("SELECT COUNT(*) FROM remote_assets")
    suspend fun countAll(): Int

    /**
     * Non-deleted videos with neither a place name nor a description in the copy: what the
     * one-time EXIF backfill over REST (T-128) still has to fetch, so an interrupted run resumes
     * instead of starting over (T-138).
     */
    @Query(
        """SELECT a.id FROM remote_assets a LEFT JOIN remote_asset_exif e ON e.assetId = a.id
        WHERE a.isVideo = 1 AND a.deletedAt IS NULL AND e.city IS NULL AND e.description IS NULL""",
    )
    suspend fun videoIdsWithoutPlaceOrDescription(): List<String>

    @Upsert
    suspend fun upsertExifs(exifs: List<RemoteAssetExifEntity>)

    @Query("DELETE FROM remote_asset_exif WHERE assetId IN (:ids)")
    suspend fun deleteExifs(ids: List<String>)

    @Query("DELETE FROM remote_asset_exif")
    suspend fun clearExifs()

    /** Asset ids whose synced EXIF has neither camera make nor model (T-088). */
    @Query("SELECT assetId FROM remote_asset_exif WHERE hasCameraExif = 0")
    fun nonCameraAssetIdsFlow(): Flow<List<String>>

    /**
     * Largest non-deleted timeline assets owned by [userId] with synced EXIF size >= [minBytes],
     * largest first. Partner assets are excluded because only the owner can trash them in Immich.
     */
    @Query(
        """
        SELECT a.id, a.isVideo, a.duration, a.originalFileName, e.fileSizeInByte
        FROM remote_assets a
        INNER JOIN remote_asset_exif e ON a.id = e.assetId
        WHERE a.ownerId = :userId
          AND a.visibility = 'timeline'
          AND a.deletedAt IS NULL
          AND e.fileSizeInByte IS NOT NULL
          AND e.fileSizeInByte >= :minBytes
        ORDER BY e.fileSizeInByte DESC, a.localDateTime DESC
        LIMIT :limit
        """,
    )
    suspend fun largeAssets(userId: String, minBytes: Long, limit: Int): List<LargeRemoteAsset>

    @Upsert
    suspend fun upsertDocuments(docs: List<RemoteDocumentEntity>)

    @Query("DELETE FROM remote_documents")
    suspend fun clearDocuments()

    /** Asset ids matched by document/receipt OCR queries (T-088). */
    @Query("SELECT assetId FROM remote_documents")
    fun documentAssetIdsFlow(): Flow<List<String>>

    @Upsert
    suspend fun upsertBest(best: List<RemoteBestEntity>)

    @Query("DELETE FROM remote_best")
    suspend fun clearBest()

    @Upsert
    suspend fun upsertAiLabels(labels: List<AiLabelEntity>)

    @Query("DELETE FROM ai_labels")
    suspend fun clearAiLabels()

    /** The photo AI's labels (T-102, T-099). */
    @Query("SELECT * FROM ai_labels")
    fun aiLabelsFlow(): Flow<List<AiLabelEntity>>

    @Query("SELECT COUNT(*) FROM ai_labels")
    suspend fun aiLabelsCount(): Int

    /** Asset ids tagged `ai/best/frame-worthy` (T-094). */
    @Query("SELECT assetId FROM remote_best")
    fun bestAssetIdsFlow(): Flow<List<String>>
}
