package com.github.ljarka.picfort.ui.timeline

import android.content.Context
import androidx.room.withTransaction
import com.github.ljarka.picfort.assets.AssetsService
import com.github.ljarka.picfort.assets.ExifInfo
import com.github.ljarka.picfort.cleanup.PhotoInsightsClient
import com.github.ljarka.picfort.collections.CollectionsService
import com.github.ljarka.picfort.collections.MetadataSearchRequest
import com.github.ljarka.picfort.collections.OcrSearchRequest
import com.github.ljarka.picfort.core.database.AiLabelEntity
import com.github.ljarka.picfort.core.database.ImagesDatabase
import com.github.ljarka.picfort.core.database.LargeRemoteAsset
import com.github.ljarka.picfort.core.database.RemoteAssetEntity
import com.github.ljarka.picfort.core.database.RemoteAssetExifEntity
import com.github.ljarka.picfort.core.database.RemoteBestEntity
import com.github.ljarka.picfort.core.database.RemoteDocumentEntity
import com.github.ljarka.picfort.core.network.AccessTokenStore
import com.github.ljarka.picfort.core.network.ServerUrlStore
import com.github.ljarka.picfort.sync.SyncEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import retrofit2.HttpException

private val DOCUMENT_OCR_TERMS = listOf("PARAGON", "NIP", "FAKTURA", "SUMA PLN", "VAT", "UMOWA", "PESEL")
private const val SIGNAL_PREFS = "timeline_signals"

/** Tag the Picfort server gives its frame-worthy picks (ADR 0019); feeds "Best of the month" (T-094). */
const val BEST_TAG_VALUE = "ai/best/frame-worthy"
private const val BEST_PAGE_SIZE = 1000
private const val BEST_MAX_PAGES = 50

/**
 * The timeline's Immich assets: a local copy kept up to date by the sync stream (ADR 0005).
 * Month keys are midnight UTC on the 1st. Servers older than v2 are not supported.
 */
@Singleton
class SyncTimelineSource @Inject constructor(
    @ApplicationContext context: Context,
    private val engine: SyncEngine,
    private val database: ImagesDatabase,
    private val collections: Provider<CollectionsService>,
    private val photoInsights: Provider<PhotoInsightsClient>,
    private val assets: Provider<AssetsService>,
    private val serverUrlStore: ServerUrlStore,
    private val accessTokenStore: AccessTokenStore,
) {
    private val dao = database.remoteAssetsDao()
    private val schedule = OptionalSignalSchedule(
        SharedSignalPrefs(context.getSharedPreferences(SIGNAL_PREFS, Context.MODE_PRIVATE)),
        now = System::currentTimeMillis,
    )

    /**
     * Server and login session. Checkpoints live on the server per session; the token is
     * hashed so it isn't stored a second time.
     */
    private fun owner(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(accessTokenStore.accessToken.toByteArray())
        return serverUrlStore.serverUrl + "|" + digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * Syncs with the server (throws on network errors; the copy stays usable offline).
     * Returns whether anything may have changed.
     */
    suspend fun refresh(): Boolean {
        val owner = owner()
        // The optional signals run beside the sync, not after it (T-136): the video EXIF backfill
        // reads ids already in the copy, so a sync that fails or is cancelled mid-stream must not
        // keep the place names and descriptions away. A sync failure still propagates to callers.
        var syncError: Exception? = null
        val result = supervisorScope {
            // Each due signal runs concurrently on its own interval, persisted across restarts (T-109).
            if (schedule.isDue(OptionalSignal.Documents, owner)) {
                launch {
                    if (refreshDocumentsQuietly()) schedule.markFetched(OptionalSignal.Documents, owner)
                }
            }
            if (schedule.isDue(OptionalSignal.Best, owner)) {
                launch {
                    if (refreshBestQuietly()) schedule.markFetched(OptionalSignal.Best, owner)
                }
            }
            if (schedule.isDue(OptionalSignal.AiLabels, owner)) {
                launch {
                    if (refreshAiLabelsQuietly(owner)) schedule.markFetched(OptionalSignal.AiLabels, owner)
                }
            }
            if (schedule.isDue(OptionalSignal.VideoExif, owner)) {
                launch {
                    if (refreshVideoExifQuietly()) schedule.markFetched(OptionalSignal.VideoExif, owner)
                }
            }
            val sync = async {
                try {
                    engine.sync(owner)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    syncError = e
                    null
                }
            }
            sync.await()
        }
        if (result?.wasReset == true) schedule.reset(owner)
        syncError?.let { throw it }
        // A stream with no changes is just SyncCompleteV1.
        return result != null && (result.wasReset || result.lines > 1)
    }

    /** Refreshes OCR document ids (T-088); failures (e.g. older Immich without OCR) are ignored. */
    private suspend fun refreshDocumentsQuietly(): Boolean {
        try {
            val service = collections.get()
            val limit = Semaphore(3)
            val ids = coroutineScope {
                DOCUMENT_OCR_TERMS.map { term ->
                    async {
                        limit.withPermit {
                            service.ocrSearch(OcrSearchRequest(ocr = term, type = "IMAGE", size = 1000))
                                .assets.items.map { it.id }
                        }
                    }
                }.awaitAll().flatten().toCollection(LinkedHashSet())
            }
            database.withTransaction {
                dao.clearDocuments()
                if (ids.isNotEmpty()) dao.upsertDocuments(ids.map(::RemoteDocumentEntity))
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Optional signal: keep whatever was cached previously.
            return false
        }
    }

    /**
     * One-time backfill of video EXIF (place names, description) over REST (T-128): Immich
     * checkpoints `AssetExifV1`, so rows synced before the place columns existed are never
     * re-sent by the stream. New and changed EXIF still arrives with the sync; a network failure
     * leaves the signal due so the next sync retries. Gone/forbidden assets are skipped.
     */
    private suspend fun refreshVideoExifQuietly(): Boolean = try {
        val service = assets.get()
        val ids = dao.videoIds()
        val limit = Semaphore(4)
        val exifs = coroutineScope {
            ids.map { id ->
                async {
                    limit.withPermit {
                        try {
                            videoExifOf(id, service.getAssetInfo(id).exifInfo)
                        } catch (e: HttpException) {
                            if (e.code() == 404 || e.code() == 403) null else throw e
                        }
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (exifs.isNotEmpty()) dao.upsertExifs(exifs)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /**
     * Refreshes the ids tagged [BEST_TAG_VALUE] (T-094). No such tag (server tagging off) empties
     * the cache; any failure keeps what was cached before.
     */
    private suspend fun refreshBestQuietly(): Boolean {
        try {
            val service = collections.get()
            val tagId = service.tags().firstOrNull { it.value.equals(BEST_TAG_VALUE, ignoreCase = true) }?.id
            val ids = LinkedHashSet<String>()
            if (tagId != null) {
                var page = 1
                while (page <= BEST_MAX_PAGES) {
                    val result = service.metadataSearch(
                        MetadataSearchRequest(
                            personIds = emptyList(),
                            page = page,
                            size = BEST_PAGE_SIZE,
                            order = "desc",
                            type = "IMAGE",
                            tagIds = listOf(tagId),
                        ),
                    ).assets
                    result.items.forEach { ids += it.id }
                    page = result.nextPage?.toIntOrNull() ?: break
                }
            }
            database.withTransaction {
                dao.clearBest()
                if (ids.isNotEmpty()) dao.upsertBest(ids.map(::RemoteBestEntity))
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Optional signal: keep whatever was cached previously.
            return false
        }
    }

    /**
     * Refreshes the photo AI's labels from the Picfort server (T-102, T-099). No server, or one
     * without photo insights: keeps the previous cache (then the guesses decide). An unchanged
     * set (ETag, 304) leaves the Room table as it is (T-109).
     */
    private suspend fun refreshAiLabelsQuietly(owner: String): Boolean {
        val client = photoInsights.get()
        if (!client.isConfigured) return false
        try {
            // An emptied cache (e.g. a wiped database) must download again, whatever the ETag says.
            val known = schedule.labelsEtag(owner)?.takeIf { dao.aiLabelsCount() > 0 }
            val fetch = client.labels(knownEtag = known)
            val labels = fetch.labels
            if (labels != null) {
                database.withTransaction {
                    dao.clearAiLabels()
                    labels.chunked(1000).forEach { chunk ->
                        dao.upsertAiLabels(chunk.map { AiLabelEntity(it.assetId, it.category, it.sensitive) })
                    }
                }
            }
            schedule.setLabelsEtag(owner, fetch.etag)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Optional signal: keep whatever was cached previously.
            return false
        }
    }

    /** The photo AI's labels, split for the filters (T-102, T-099). */
    fun aiLabels(): Flow<AiLabels> = dao.aiLabelsFlow().map(::aiLabelsOf)

    /** Immich asset ids tagged [BEST_TAG_VALUE] (T-094). */
    fun bestAssetIds(): Flow<Set<String>> = dao.bestAssetIdsFlow().map { it.toSet() }

    /** True when the synced asset [id] belongs to a partner, not the signed-in user. */
    suspend fun isPartnerAsset(id: String): Boolean {
        val me = dao.syncState()?.userId?.takeIf { it.isNotBlank() } ?: return false
        val owner = dao.ownerOf(id) ?: return false
        return owner != me
    }

    /** The signed-in Immich user id (empty until the first sync). */
    fun userId(): Flow<String> = dao.syncStateFlow().map { it?.userId.orEmpty() }.distinctUntilChanged()

    /** The timeline's Immich assets, newest first; follows every change to the copy. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun assets(): Flow<List<RemoteAssetEntity>> = userId().flatMapLatest { userId -> dao.timelineAll(userId) }

    /** Immich asset ids whose synced EXIF has no camera make/model (T-088). */
    fun nonCameraAssetIds(): Flow<Set<String>> = dao.nonCameraAssetIdsFlow().map { it.toSet() }

    /** Immich asset ids matched by document/receipt OCR terms (T-088). */
    fun documentAssetIds(): Flow<Set<String>> = dao.documentAssetIdsFlow().map { it.toSet() }

    /** Largest non-deleted timeline assets owned by the signed-in user (>= [minBytes]). */
    suspend fun largeAssets(minBytes: Long, limit: Int = 100): List<LargeRemoteAsset> {
        val userId = dao.syncState()?.userId?.takeIf { it.isNotBlank() } ?: return emptyList()
        return dao.largeAssets(userId, minBytes, limit)
    }
}

/** EXIF row for the T-128 backfill from a live `GET /api/assets/{id}`; null without EXIF. */
internal fun videoExifOf(assetId: String, exif: ExifInfo?): RemoteAssetExifEntity? {
    if (exif == null) return null
    return RemoteAssetExifEntity(
        assetId = assetId,
        hasCameraExif = !exif.make.isNullOrBlank() || !exif.model.isNullOrBlank(),
        fileSizeInByte = exif.fileSizeInByte,
        description = exif.description?.trim()?.ifEmpty { null },
        city = exif.city?.trim()?.ifEmpty { null },
        state = exif.state?.trim()?.ifEmpty { null },
        country = exif.country?.trim()?.ifEmpty { null },
    )
}
