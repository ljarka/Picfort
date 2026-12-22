package com.github.ljarka.picfort.collections

import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.database.ImagesDatabase
import com.github.ljarka.picfort.core.model.MapPhoto
import com.github.ljarka.picfort.core.model.MapPhotos
import com.github.ljarka.picfort.ui.timeline.BEST_TAG_VALUE
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private const val PAGE_SIZE = 1000
private const val MAX_PAGES = 50

/** The viewer's list of photos tapped on the family map. */
private const val MAP_VIEWER_SOURCE = "map"

/**
 * Photos on the family map (T-153). Only my own: Immich tags belong to one user, so partners' best
 * photos aren't known here (owner decision).
 */
class MapPhotosRepository(
    private val service: Provider<CollectionsService>,
    private val collections: CollectionsRepository,
    private val thumbnail: (assetId: String) -> String,
    /** From the phone's copy (T-094). */
    private val bestIds: suspend () -> Set<String>,
) : MapPhotos {
    @Inject
    constructor(
        service: Provider<CollectionsService>,
        collections: CollectionsRepository,
        urls: UrlProvider,
        database: ImagesDatabase,
    ) : this(
        service,
        collections,
        { urls.getThumbnail(it, AssetType.REMOTE) },
        { database.remoteAssetsDao().bestAssetIdsFlow().first().toSet() },
    )

    override suspend fun best(): List<MapPhoto> {
        val best = bestIds()
        if (best.isEmpty()) return emptyList()
        val markers = service.get().mapMarkers()
        return withContext(Dispatchers.Default) {
            markers.filter { it.id in best }.map { MapPhoto(it.id, it.lat, it.lon, thumbnail(it.id)) }
        }
    }

    override suspend fun bestIdsOf(personId: String): Set<String> {
        val api = service.get()
        val tag = api.tags().firstOrNull { it.value.equals(BEST_TAG_VALUE, ignoreCase = true) } ?: return emptySet()
        val ids = HashSet<String>()
        var page: Int? = 1
        while (page != null && page <= MAX_PAGES) {
            val result = api.metadataSearch(
                MetadataSearchRequest(
                    personIds = listOf(personId),
                    page = page,
                    size = PAGE_SIZE,
                    order = "desc",
                    type = "IMAGE",
                    tagIds = listOf(tag.id),
                ),
            ).assets
            result.items.mapTo(ids) { it.id }
            page = result.nextPage?.toIntOrNull()
        }
        return ids
    }

    override fun viewerSource(ids: List<String>): String {
        collections.putList(MAP_VIEWER_SOURCE, ids.map { GridAsset(it) })
        return MAP_VIEWER_SOURCE
    }
}
