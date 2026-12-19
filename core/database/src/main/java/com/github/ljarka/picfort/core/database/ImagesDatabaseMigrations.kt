package com.github.ljarka.picfort.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Additive steps that keep the cache instead of wiping it, so an update doesn't force a full
 * timeline re-sync and backup re-hash. Anything without a step here still falls back to a wipe.
 * The SQL is Room's own `createAllTables` statements for those entities.
 */
internal val MIGRATION_23_24 = object : Migration(23, 24) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // T-088: camera EXIF and OCR document caches. New/changed EXIF arrives with the sync
        // stream (it is checkpointed); rows synced before these columns existed are backfilled
        // over REST (T-128). Documents refill on the next OCR refresh.
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `remote_asset_exif` " +
                "(`assetId` TEXT NOT NULL, `hasCameraExif` INTEGER NOT NULL, PRIMARY KEY(`assetId`))",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_documents` (`assetId` TEXT NOT NULL, PRIMARY KEY(`assetId`))")
    }
}

internal val MIGRATION_24_25 = object : Migration(24, 25) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // T-094: best-of-the-month cache, filled by the next tag refresh.
        db.execSQL("CREATE TABLE IF NOT EXISTS `remote_best` (`assetId` TEXT NOT NULL, PRIMARY KEY(`assetId`))")
    }
}

internal val MIGRATION_25_26 = object : Migration(25, 26) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // T-102/T-099: the photo AI's labels, filled by the next refresh.
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `ai_labels` (`assetId` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                "`sensitive` INTEGER NOT NULL, PRIMARY KEY(`assetId`))",
        )
    }
}

internal val MIGRATION_27_28 = object : Migration(27, 28) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // T-123: Immich descriptions (from EXIFs synced from now on) and the server's video insights,
        // filled by the next refresh of the Videos screen.
        db.execSQL("ALTER TABLE `remote_asset_exif` ADD COLUMN `description` TEXT")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `video_insights` (`assetId` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`language` TEXT NOT NULL, `summary` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`transcript` TEXT NOT NULL, `segmentsJson` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, " +
                "PRIMARY KEY(`assetId`))",
        )
    }
}

internal val MIGRATION_28_29 = object : Migration(28, 29) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // T-124: place names for the Videos feed. EXIF is checkpointed in Immich's sync stream,
        // so old rows never re-send: the T-128 backfill fetches them over REST once per login.
        // Descriptions live only in Immich now, so the insights cache
        // loses its summary/description copies; transcripts refill on the next Videos visit.
        db.execSQL("ALTER TABLE `remote_asset_exif` ADD COLUMN `city` TEXT")
        db.execSQL("ALTER TABLE `remote_asset_exif` ADD COLUMN `state` TEXT")
        db.execSQL("ALTER TABLE `remote_asset_exif` ADD COLUMN `country` TEXT")
        db.execSQL("DROP TABLE IF EXISTS `video_insights`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `video_insights` (`assetId` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                "`language` TEXT NOT NULL, `transcript` TEXT NOT NULL, `segmentsJson` TEXT NOT NULL, " +
                "`updatedAt` TEXT NOT NULL, PRIMARY KEY(`assetId`))",
        )
    }
}

internal val MIGRATION_29_30 = object : Migration(29, 30) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // T-125: best-video flag from `/video-insights/batch`, filled on the next Videos visit.
        db.execSQL("ALTER TABLE `video_insights` ADD COLUMN `isBest` INTEGER NOT NULL DEFAULT 0")
    }
}

internal val IMAGES_DATABASE_MIGRATIONS =
    arrayOf(MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30)
