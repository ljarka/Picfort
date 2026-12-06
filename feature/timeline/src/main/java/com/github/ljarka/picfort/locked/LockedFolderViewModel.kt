package com.github.ljarka.picfort.locked

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.collections.describeError
import com.github.ljarka.picfort.collections.parseSearchDuration
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.ui.timeline.BucketResponse
import com.github.ljarka.picfort.ui.timeline.TimeBucket
import com.github.ljarka.picfort.ui.timeline.TimelineBucketsService
import com.github.ljarka.picfort.ui.timeline.TimelineRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

private const val TAG = "LockedFolderViewModel"
internal const val LOCKED_FOLDER_VIEWER_SOURCE = "locked_folder"
private const val MIN_ITEMS_PER_LOAD = 60
private const val IMMICH_PIN_LENGTH = 6

internal fun validateNewPin(pinCode: String, confirmPin: String): String? = when {
    pinCode.length != IMMICH_PIN_LENGTH || !pinCode.all(Char::isDigit) -> "PIN must be $IMMICH_PIN_LENGTH digits"
    pinCode != confirmPin -> "PINs don't match"
    else -> null
}

internal fun BucketResponse.toLockedGridAssets(): List<GridAsset> = id.mapIndexed { i, assetId ->
    val isVideo = isImage.getOrNull(i) == false
    GridAsset(
        id = assetId,
        isVideo = isVideo,
        durationMs = if (isVideo) parseSearchDuration(duration.getOrNull(i)) else null,
    )
}

enum class LockedFolderMode {
    Checking,
    SetupPin,
    EnterPin,
    Unlocked,
}

data class LockedFolderUi(
    val mode: LockedFolderMode = LockedFolderMode.Checking,
    val unlocking: Boolean = false,
    val pinError: String? = null,
    val items: List<GridAsset> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
) {
    val unlocked: Boolean get() = mode == LockedFolderMode.Unlocked
}

@HiltViewModel
class LockedFolderViewModel @Inject constructor(
    private val buckets: Provider<TimelineBucketsService>,
    private val collections: CollectionsRepository,
    private val assetActions: AssetActions,
    private val timelineRepository: TimelineRepository,
    private val urlProvider: UrlProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(LockedFolderUi())
    val state: StateFlow<LockedFolderUi> = _state.asStateFlow()

    private var pendingBuckets: List<TimeBucket> = emptyList()

    init {
        viewModelScope.launch { collections.trashedAssets.collect(::dropRemovedInViewer) }
        checkAuthStatus()
    }

    private fun checkAuthStatus() {
        _state.update { it.copy(mode = LockedFolderMode.Checking, pinError = null) }
        viewModelScope.launch {
            try {
                val status = assetActions.authStatus()
                when {
                    status.isElevated -> {
                        _state.update { it.copy(mode = LockedFolderMode.Unlocked) }
                        refresh()
                    }

                    !status.pinCode -> _state.update { it.copy(mode = LockedFolderMode.SetupPin) }

                    else -> _state.update { it.copy(mode = LockedFolderMode.EnterPin) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Auth status check failed; falling back to PIN prompt", e)
                _state.update { it.copy(mode = LockedFolderMode.EnterPin) }
            }
        }
    }

    private fun dropRemovedInViewer(ids: Set<String>) {
        _state.update { s ->
            val remaining = s.items.filterNot { it.id in ids }
            s.copy(items = remaining, selectedIds = s.selectedIds - ids)
        }
    }

    fun thumbnail(asset: GridAsset): String = urlProvider.getThumbnail(asset.id, AssetType.REMOTE, asset.isVideo)

    fun setupPin(pinCode: String, confirmPin: String) {
        if (_state.value.unlocking) return
        val error = validateNewPin(pinCode, confirmPin)
        if (error != null) {
            _state.update { it.copy(pinError = error) }
            return
        }
        _state.update { it.copy(unlocking = true, pinError = null) }
        viewModelScope.launch {
            try {
                assetActions.setupPinCode(pinCode)
                assetActions.unlockSession(pinCode)
                _state.update {
                    it.copy(
                        mode = LockedFolderMode.Unlocked,
                        unlocking = false,
                        pinError = null,
                        message = "Locked folder PIN set",
                    )
                }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                Log.w(TAG, "PIN setup failed", e)
                val msg = when (e.code()) {
                    400 -> "PIN must be 6 digits (or is already set)"
                    else -> describeError(e)
                }
                _state.update { it.copy(unlocking = false, pinError = msg) }
            } catch (e: Exception) {
                Log.w(TAG, "PIN setup failed", e)
                _state.update { it.copy(unlocking = false, pinError = describeError(e)) }
            }
        }
    }

    fun unlock(pinCode: String) {
        if (_state.value.unlocking || pinCode.isBlank()) return
        _state.update { it.copy(unlocking = true, pinError = null) }
        viewModelScope.launch {
            try {
                assetActions.unlockSession(pinCode)
                _state.update { it.copy(mode = LockedFolderMode.Unlocked, unlocking = false, pinError = null) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                Log.w(TAG, "PIN unlock failed", e)
                val msg = when (e.code()) {
                    400, 401 -> "Wrong PIN"
                    403 -> "Set up a Locked Folder PIN in Immich first"
                    else -> describeError(e)
                }
                _state.update { it.copy(unlocking = false, pinError = msg) }
            } catch (e: Exception) {
                Log.w(TAG, "PIN unlock failed", e)
                _state.update { it.copy(unlocking = false, pinError = describeError(e)) }
            }
        }
    }

    fun refresh() {
        pendingBuckets = emptyList()
        _state.update { it.copy(loading = true, loadingMore = false, error = null, selectedIds = emptySet()) }
        viewModelScope.launch {
            try {
                pendingBuckets = buckets.get().getTimeBuckets(
                    withPartners = false,
                    isArchived = false,
                    visibility = "locked",
                )
                val first = fetchNextBatch()
                publishViewerList(first)
                _state.update { it.copy(items = first, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                if (e.code() == 401 || e.code() == 403) {
                    _state.update {
                        it.copy(
                            mode = LockedFolderMode.EnterPin,
                            loading = false,
                            pinError = "Session locked — enter PIN",
                        )
                    }
                } else {
                    Log.w(TAG, "Failed to load locked folder", e)
                    _state.update { it.copy(loading = false, error = describeError(e)) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load locked folder", e)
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
                Log.w(TAG, "Failed to load more locked items", e)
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

    fun unlockSelectedToTimeline() {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                assetActions.setRemoteVisibility(ids, "timeline")
                runCatching { timelineRepository.refresh() }
                removeItems(
                    ids.toSet(),
                    if (ids.size == 1) "Moved 1 item back to timeline" else "Moved ${ids.size} items back to timeline",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Unlock to timeline failed", e)
                _state.update { it.copy(busy = false, message = describeError(e)) }
            }
        }
    }

    fun trashSelected() {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                assetActions.deleteRemoteIgnoringGone(ids)
                removeItems(
                    ids.toSet(),
                    if (ids.size == 1) "Moved 1 item to trash" else "Moved ${ids.size} items to trash",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trash selected failed", e)
                _state.update { it.copy(busy = false, message = describeError(e)) }
            }
        }
    }

    fun lockNow() {
        pendingBuckets = emptyList()
        publishViewerList(emptyList())
        _state.update { LockedFolderUi(mode = LockedFolderMode.EnterPin) }
        viewModelScope.launch { assetActions.lockSessionQuietly() }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        super.onCleared()
        if (_state.value.unlocked) {
            // Re-lock Immich session once the user leaves the Locked Folder.
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { assetActions.lockSessionQuietly() }
        }
    }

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
                visibility = "locked",
            )
            collected.addAll(response.toLockedGridAssets())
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
        collections.putList(LOCKED_FOLDER_VIEWER_SOURCE, items)
    }
}
