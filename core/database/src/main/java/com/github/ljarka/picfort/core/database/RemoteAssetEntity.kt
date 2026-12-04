package com.github.ljarka.picfort.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** An Immich asset (own or a partner's) from the sync stream. Times are epoch millis. */
@Entity(
    tableName = "remote_assets",
    indices = [Index("localDateTime"), Index("ownerId"), Index("stackId")],
)
data class RemoteAssetEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    /** Wall-clock time where it was taken, stored as if UTC: group months in UTC. */
    val localDateTime: Long?,
    val fileCreatedAt: Long?,
    val isVideo: Boolean,
    /** timeline | archive | hidden | locked */
    val visibility: String,
    /** Set while in the trash; a permanent delete removes the row. */
    val deletedAt: Long?,
    /** Display size, already corrected for EXIF orientation by the server. Null until processed. */
    val width: Int?,
    val height: Int?,
    val thumbhash: String?,
    /** `AssetV2.duration` in milliseconds (checked on Immich 3.3, T-062). */
    val duration: Long?,
    val livePhotoVideoId: String?,
    val stackId: String?,
    val isFavorite: Boolean,
    /** SHA-1, base64. */
    val checksum: String,
    /** As uploaded; with the time taken it recognises phone photos backed up by another app. */
    val originalFileName: String? = null,
)

@Entity(tableName = "remote_stacks")
data class RemoteStackEntity(@PrimaryKey val id: String, val primaryAssetId: String, val ownerId: String)

/** A user who shares their library with us. */
@Entity(tableName = "partners")
data class PartnerEntity(@PrimaryKey val sharedById: String, val inTimeline: Boolean)

/**
 * Whose copy the remote tables hold. Kept in the same database so a wipe (schema change)
 * clears it too; otherwise the server would only send deltas to an empty copy.
 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 0,
    /** Server and login session; checkpoints live on the server per session. */
    val owner: String,
    /** The synced account's Immich user id, from `AuthUserV2`. */
    val userId: String,
)

/**
 * Whether an Immich asset has camera make/model and its file size in EXIF, from `AssetExifV1` (T-088);
 * its Immich [description] (written by the family, or by the server's video AI, T-123/T-124) and
 * the place names [city], [state], [country] shown on Videos cards (T-124).
 */
@Entity(tableName = "remote_asset_exif")
data class RemoteAssetExifEntity(
    @PrimaryKey val assetId: String,
    val hasCameraExif: Boolean,
    val fileSizeInByte: Long? = null,
    val description: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
)

/** Immich asset ids matched by document/receipt OCR terms (T-088). */
@Entity(tableName = "remote_documents")
data class RemoteDocumentEntity(@PrimaryKey val assetId: String)

/**
 * What the Picfort server's photo AI saw in an Immich asset (T-102, T-099): its [category]
 * ("photo", "screenshot", "document", …) and whether it holds private data ([sensitive]).
 */
@Entity(tableName = "ai_labels")
data class AiLabelEntity(@PrimaryKey val assetId: String, val category: String, val sensitive: Boolean)

/** Immich asset ids tagged `ai/best/frame-worthy` by the Picfort server (T-094). */
@Entity(tableName = "remote_best")
data class RemoteBestEntity(@PrimaryKey val assetId: String)
