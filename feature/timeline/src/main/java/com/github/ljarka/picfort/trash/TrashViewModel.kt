package com.github.ljarka.picfort.trash

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.cleanup.PhotoInsightsClient
import com.github.ljarka.picfort.collections.BulkIdsRequest
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.CollectionsService
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.collections.SearchAssetDto
import com.github.ljarka.picfort.collections.TrashSearchRequest
import com.github.ljarka.picfort.collections.describeError
import com.github.ljarka.picfort.collections.parseSearchDuration
import com.github.ljarka.picfort.core.database.AssetType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "TrashViewModel"
internal const val TRASH_VIEWER_SOURCE = "trash"
private const val EPOCH_ISO = "1970-01-01T00:00:00.000Z"
private const val MAX_EMPTY_PAGES = 10

/**
 * Maps search results to Trash grid items, skipping assets with `status == "deleted"` (already
 * queued for permanent deletion by `POST /api/trash/empty`, whose thumbnails are already gone).
 */
internal fun List<SearchAssetDto>.toTrashedGridAssets(): List<GridAsset> =
    filterNot { it.status.equals("deleted", ignoreCase = true) }
        .map {
            val isVideo = it.type == "VIDEO"
            GridAsset(
                id = it.id,
                isVideo = isVideo,
                durationMs = if (isVideo) parseSearchDuration(it.duration) else null,
            )
        }

data class TrashUi(
    val items: List<GridAsset> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val service: Provider<CollectionsService>,
    private val collections: CollectionsRepository,
    private val assetActions: AssetActions,
    private val insights: PhotoInsightsClient,
    private val urlProvider: UrlProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(TrashUi())
    val state: StateFlow<TrashUi> = _state.asStateFlow()

    private var nextPage: Int? = 1

    init {
        refresh()
    }

    fun thumbnail(asset: GridAsset): String = urlProvider.getThumbnail(asset.id, AssetType.REMOTE, asset.isVideo)

    fun refresh() {
        nextPage = 1
        _state.update { it.copy(loading = true, loadingMore = false, error = null, selectedIds = emptySet()) }
        viewModelScope.launch {
            try {
                val page = fetchPage(1)
                publishViewerList(page.first)
                nextPage = page.second
                _state.update { it.copy(items = page.first, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load trash", e)
                _state.update { it.copy(loading = false, error = describeError(e)) }
            }
        }
    }

    fun loadMore() {
        val page = nextPage ?: return
        if (_state.value.loading || _state.value.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val (more, next) = fetchPage(page)
                val merged = (_state.value.items + more).distinctBy { it.id }
                publishViewerList(merged)
                nextPage = next
                _state.update { it.copy(items = merged, loadingMore = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load more trash", e)
                _state.update { it.copy(loadingMore = false) }
            }
        }
    }

    fun toggleSelect(assetId: String) {
        _state.update { s ->
            val next = if (assetId in s.selectedIds) s.selectedIds - assetId else s.selectedIds + assetId
            s.copy(selectedIds = next)
        }
    }

    fun clearSelection() = _state.update { it.copy(selectedIds = emptySet()) }

    fun restoreSelected() {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val reply = service.get().restoreTrashedAssets(BulkIdsRequest(ids))
                if (!reply.isSuccessful) error("Restore failed (HTTP ${reply.code()})")
                removeItems(
                    ids.toSet(),
                    if (ids.size == 1) "Restored 1 item" else "Restored ${ids.size} items",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Restore selected failed", e)
                _state.update { it.copy(busy = false, message = describeError(e)) }
            }
        }
    }

    fun deleteSelectedPermanently() {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                assetActions.deleteRemotePermanently(ids)
                forgetInsightsQuietly(ids)
                removeItems(
                    ids.toSet(),
                    if (ids.size == 1) "Permanently deleted 1 item" else "Permanently deleted ${ids.size} items",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Permanent delete failed", e)
                _state.update { it.copy(busy = false, message = describeError(e)) }
            }
        }
    }

    fun restoreAll() {
        if (_state.value.items.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val reply = service.get().restoreAllTrash()
                if (!reply.isSuccessful) error("Restore failed (HTTP ${reply.code()})")
                nextPage = null
                publishViewerList(emptyList())
                _state.update {
                    it.copy(items = emptyList(), selectedIds = emptySet(), busy = false, message = "Trash restored")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Restore all failed", e)
                _state.update { it.copy(busy = false, message = describeError(e)) }
            }
        }
    }

    fun emptyTrash() {
        if (_state.value.items.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                val ids = _state.value.items.map { it.id }
                val reply = service.get().emptyTrash()
                if (!reply.isSuccessful) error("Empty trash failed (HTTP ${reply.code()})")
                forgetInsightsQuietly(ids)
                nextPage = null
                publishViewerList(emptyList())
                _state.update {
                    it.copy(items = emptyList(), selectedIds = emptySet(), busy = false, message = "Trash emptied")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Empty trash failed", e)
                _state.update { it.copy(busy = false, message = describeError(e)) }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private suspend fun fetchPage(startPage: Int): Pair<List<GridAsset>, Int?> {
        var page = startPage
        repeat(MAX_EMPTY_PAGES) {
            val response = service.get().trashedAssets(
                TrashSearchRequest(
                    withDeleted = true,
                    trashedAfter = EPOCH_ISO,
                    page = page,
                    size = 100,
                    order = "desc",
                ),
            )
            val assets = response.assets.items.toTrashedGridAssets()
            val next = response.assets.nextPage?.toIntOrNull()
            if (assets.isNotEmpty() || next == null) return assets to next
            page = next
        }
        return emptyList<GridAsset>() to null
    }

    private fun removeItems(ids: Set<String>, message: String) {
        val remaining = _state.value.items.filterNot { it.id in ids }
        publishViewerList(remaining)
        _state.update {
            it.copy(
                items = remaining,
                selectedIds = it.selectedIds - ids,
                busy = false,
                message = message,
            )
        }
    }

    private fun publishViewerList(items: List<GridAsset>) {
        collections.putList(TRASH_VIEWER_SOURCE, items)
    }

    private suspend fun forgetInsightsQuietly(assetIds: List<String>) {
        if (assetIds.isEmpty() || !insights.isConfigured) return
        try {
            insights.deleteRecords(assetIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not forget insights of permanently deleted photos", e)
        }
    }
}
