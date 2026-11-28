package com.github.ljarka.picfort.cleanup

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.core.database.AssetType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "CleanupViewModel"
internal const val CLEANUP_VIEWER_SOURCE = "cleanup"

data class CleanupUi(
    val filter: CleanupFilter = CleanupFilter.All,
    val items: List<CleanupCandidateDto> = emptyList(),
    val similarGroups: List<SimilarGroupDto> = emptyList(),
    /** Asset ids kept per similar group; defaults to the AI's recommended best shot. */
    val keepByGroup: Map<String, Set<String>> = emptyMap(),
    val selectedIds: Set<String> = emptySet(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

@HiltViewModel
class CleanupViewModel @Inject constructor(
    private val insights: PhotoInsightsClient,
    private val assetActions: AssetActions,
    private val collections: CollectionsRepository,
    private val urlProvider: UrlProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(CleanupUi())
    val state: StateFlow<CleanupUi> = _state.asStateFlow()

    init {
        load(CleanupFilter.All)
    }

    fun thumbnail(assetId: String): String = urlProvider.getThumbnail(assetId, AssetType.REMOTE, isVideo = false)

    fun setFilter(filter: CleanupFilter) {
        if (filter == _state.value.filter && !_state.value.loading) return
        load(filter)
    }

    fun refresh() = load(_state.value.filter)

    private fun load(filter: CleanupFilter) {
        _state.update { it.copy(filter = filter, loading = true, error = null, selectedIds = emptySet()) }
        viewModelScope.launch {
            try {
                if (filter == CleanupFilter.Similar) {
                    val groups = insights.similarGroups()
                    val defaults = groups.associate { g ->
                        val best = g.bestAssetId.takeIf { it in g.assetIds } ?: g.assetIds.firstOrNull()
                        g.groupKey to setOfNotNull(best)
                    }
                    _state.update {
                        it.copy(similarGroups = groups, keepByGroup = defaults, loading = false)
                    }
                } else {
                    val items = insights.cleanup(filter)
                    publishViewerList(items)
                    _state.update { it.copy(items = items, loading = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load cleanup candidates", e)
                _state.update { it.copy(loading = false, error = e.message ?: "Could not load cleanup list") }
            }
        }
    }

    fun registerSimilarGroupPhotos(group: SimilarGroupDto): String {
        val source = "similar:${group.groupKey}"
        collections.putList(source, group.assetIds.map { GridAsset(id = it) })
        return source
    }

    fun toggleKeepInGroup(groupKey: String, assetId: String) {
        _state.update { s ->
            val current = s.keepByGroup[groupKey].orEmpty()
            val next = if (assetId in current) current - assetId else current + assetId
            s.copy(keepByGroup = s.keepByGroup + (groupKey to next))
        }
    }

    fun keepAllInGroup(groupKey: String) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                insights.dismissSimilarGroup(groupKey)
                _state.update {
                    it.copy(
                        similarGroups = it.similarGroups.filterNot { g -> g.groupKey == groupKey },
                        keepByGroup = it.keepByGroup - groupKey,
                        busy = false,
                        message = "Kept all photos in group",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Dismiss similar group failed", e)
                _state.update { it.copy(busy = false, message = e.message ?: "Couldn't keep group") }
            }
        }
    }

    fun trashUnkeptInGroup(group: SimilarGroupDto) {
        if (_state.value.busy) return
        val kept = _state.value.keepByGroup[group.groupKey].orEmpty()
        val toTrash = group.assetIds.filterNot { it in kept }
        if (toTrash.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                assetActions.deleteRemote(toTrash)
                toTrash.forEach { id -> runCatching { insights.deleteRecord(id) } }
                runCatching { insights.resolveSimilarGroup(group.groupKey) }
                val count = toTrash.size
                _state.update {
                    it.copy(
                        similarGroups = it.similarGroups.filterNot { g -> g.groupKey == group.groupKey },
                        keepByGroup = it.keepByGroup - group.groupKey,
                        busy = false,
                        message = if (count ==
                            1
                        ) {
                            "Moved 1 photo to Immich trash"
                        } else {
                            "Moved $count photos to Immich trash"
                        },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trash unkept similar photos failed", e)
                _state.update { it.copy(busy = false, message = e.message ?: "Couldn't move to trash") }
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

    fun keep(assetId: String) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                insights.dismiss(assetId)
                removeItems(setOf(assetId), "Kept — won't show again")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Dismiss failed", e)
                _state.update { it.copy(busy = false, message = e.message ?: "Couldn't keep item") }
            }
        }
    }

    fun trash(assetIds: List<String>) {
        if (assetIds.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            try {
                assetActions.deleteRemote(assetIds)
                assetIds.forEach { id -> runCatching { insights.deleteRecord(id) } }
                val count = assetIds.size
                removeItems(
                    assetIds.toSet(),
                    if (count ==
                        1
                    ) {
                        "Moved to Immich trash"
                    } else {
                        "Moved $count to Immich trash"
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trash failed", e)
                _state.update { it.copy(busy = false, message = e.message ?: "Couldn't move to trash") }
            }
        }
    }

    fun trashSelected() = trash(_state.value.selectedIds.toList())

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun removeItems(ids: Set<String>, message: String) {
        val remaining = _state.value.items.filterNot { it.assetId in ids }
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

    private fun publishViewerList(items: List<CleanupCandidateDto>) {
        collections.putList(
            CLEANUP_VIEWER_SOURCE,
            items.map { GridAsset(id = it.assetId, isVideo = false, durationMs = null) },
        )
    }
}
