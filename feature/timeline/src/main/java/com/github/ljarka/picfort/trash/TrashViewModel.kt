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
import com.github.ljarka.picfort.collections.describeError
import com.github.ljarka.picfort.collections.parseSearchDuration
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.ui.timeline.BucketResponse
import com.github.ljarka.picfort.ui.timeline.TimeBucket
import com.github.ljarka.picfort.ui.timeline.TimelineBucketsService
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
private const val MIN_ITEMS_PER_LOAD = 60

/**
 * Maps a trashed timeline bucket to Trash grid items, skipping any asset whose `status` is
 * `"deleted"` (queued for permanent deletion, whose thumbnail is already gone).
 */
internal fun BucketResponse.toTrashedGridAssets(): List<GridAsset> = id.mapIndexedNotNull { i, assetId ->
    if (status.getOrNull(i).equals("deleted", ignoreCase = true)) return@mapIndexedNotNull null
    val isVideo = isImage.getOrNull(i) == false
    GridAsset(
        id = assetId,
        isVideo = isVideo,
        durationMs = if (isVideo) parseSearchDuration(duration.getOrNull(i)) else null,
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
    private val buckets: Provider<TimelineBucketsService>,
    private val collections: CollectionsRepository,
    private val assetActions: AssetActions,
    private val insights: PhotoInsightsClient,
    private val urlProvider: UrlProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(TrashUi())
    val state: StateFlow<TrashUi> = _state.asStateFlow()

    private var pendingBuckets: List<TimeBucket> = emptyList()

    init {
        refresh()
    }

    fun thumbnail(asset: GridAsset): String = urlProvider.getThumbnail(asset.id, AssetType.REMOTE, asset.isVideo)

    fun refresh() {
        pendingBuckets = emptyList()
        _state.update { it.copy(loading = true, loadingMore = false, error = null, selectedIds = emptySet()) }
        viewModelScope.launch {
            try {
                pendingBuckets = buckets.get().getTimeBuckets(
                    withPartners = false,
                    isArchived = false,
                    isTrashed = true,
                    visibility = null,
                )
                val first = fetchNextBatch()
                publishViewerList(first)
                _state.update { it.copy(items = first, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load trash", e)
                _state.update { it.copy(loading = false, error = describeError(e)) }
            }
        }
    }

    fun loadMore() {
        if (pendingBuckets.isEmpty() || _state.value.loading || _state.value.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            try {
                val more = fetchNextBatch()
                val merged = (_state.value.items + more).distinctBy { it.id }
                publishViewerList(merged)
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
                pendingBuckets = emptyList()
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
                pendingBuckets = emptyList()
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

    private suspend fun fetchNextBatch(): List<GridAsset> {
        val api = buckets.get()
        val collected = mutableListOf<GridAsset>()
        while (pendingBuckets.isNotEmpty() && collected.size < MIN_ITEMS_PER_LOAD) {
            val bucket = pendingBuckets.first()
            pendingBuckets = pendingBuckets.drop(1)
            val response = api.getBucket(
                timeBucket = bucket.timeBucket,
                withPartners = false,
                isArchived = false,
                isTrashed = true,
                visibility = null,
            )
            collected.addAll(response.toTrashedGridAssets())
        }
        return collected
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
