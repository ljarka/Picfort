# :core:database

Room database, entities and DAOs for local caching and offline storage.

## Scope & Table Classification (ADR 0016)
`ImagesDatabase` (version 30) keeps `fallbackToDestructiveMigration(dropAllTables = true)` because **every table in it is a cache** that can be rebuilt without data loss. Cheap additive steps live in `ImagesDatabaseMigrations.kt` (`MIGRATION_23_24`, `MIGRATION_24_25`, `MIGRATION_25_26`, `MIGRATION_27_28`, `MIGRATION_28_29`, `MIGRATION_29_30`, SQL copied from Room's generated `createAllTables`; checked by installing over the previous version on the emulator, there is no Room migration test setup) so such updates skip the full re-sync:

| Table | Entity | Kind | Rebuilt from |
|---|---|---|---|
| `users` | `UserEntity` | cache | Immich sync stream / users API |
| `remote_assets` | `RemoteAssetEntity` | cache | Immich sync stream |
| `remote_asset_exif` | `RemoteAssetExifEntity` | cache | Immich sync stream (`AssetExifV1`: `hasCameraExif`, `fileSizeInByte`, `description`, T-123; `city`/`state`/`country`, T-124); EXIF is checkpointed, so pre-upgrade rows arrive via the one-time REST backfill (T-128) |
| `remote_documents` | `RemoteDocumentEntity` | cache | Immich metadata OCR search (T-088) |
| `remote_best` | `RemoteBestEntity` | cache | Immich `ai/best/frame-worthy` tag search (T-094) |
| `ai_labels` | `AiLabelEntity` | cache | Picfort server `/photo-insights/labels` (T-102, T-099) |
| `video_insights` | `VideoInsightEntity` (`VideoInsightsDao`) | cache | Picfort server `POST /video-insights/batch` — transcripts only; descriptions live in Immich (T-123/T-124) |
| `remote_stacks` | `RemoteStackEntity` | cache | Immich sync stream |
| `partners` | `PartnerEntity` | cache | Immich sync stream |
| `sync_state` | `SyncStateEntity` | cache | Immich sync cursor (full re-sync on wipe) |
| `local_backup` | `LocalBackupEntity` | cache | Local MediaStore re-hash; server dedupes, nothing is uploaded twice |

If a future table holds user state that cannot be rebuilt (e.g. local reminders or unsynced drafts), replace the destructive fallback with explicit Room `Migration`s and `MigrationTestHelper` tests.

## Large queries
Queries whose result can exceed one CursorWindow (~2 MB, e.g. `timelineAll`) must be `@Transaction`:
otherwise a concurrent delete between window fills crashes with "Couldn't read row N … CursorWindow".

## Verification
```bash
./gradlew :core:database:build
```
