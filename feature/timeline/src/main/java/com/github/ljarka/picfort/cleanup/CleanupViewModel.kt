package com.github.ljarka.picfort.cleanup

import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.assets.formatFileSize
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.database.LargeRemoteAsset
import com.github.ljarka.picfort.ui.timeline.TimelineRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "CleanupViewModel"
internal const val CLEANUP_VIEWER_SOURCE = "cleanup"

/** Files at or above this size (10 MB) are surfaced in the "Large files" filter. */
internal const val LARGE_FILE_MIN_BYTES = 10L * 1024 * 1024
private const val CLEANUP_PREFS = "cleanup_prefs"
private const val KEY_DISMISSED_LARGE_FILES = "dismissed_large_file_ids"

sealed interface CleanupEvent {
    data class ConfirmLocalDelete(val request: IntentSender) : CleanupEvent
}

data class CleanupUi(
    val filter: CleanupFilter = CleanupFilter.LowQuality,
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

private data class PendingLocalDelete(val remoteCount: Int, val localCount: Int)

internal fun LargeRemoteAsset.toCleanupCandidate(): CleanupCandidateDto = CleanupCandidateDto(
    assetId = id,
    scene = originalFileName?.takeIf { it.isNotBlank() } ?: if (isVideo) "Large video" else "Large photo",
    category = "large_file",
    quality = 0,
    cleanupReason = "Large file · ${formatFileSize(fileSizeInByte)}",
    fileSizeBytes = fileSizeInByte,
    isVideo = isVideo,
    durationMs = duration,
)

internal fun deleteResultMessage(remoteCount: Int, localCount: Int): String = when {
    remoteCount <= 0 && localCount <= 0 -> "Already deleted — removed from list"
    remoteCount <= 0 -> if (localCount == 1) "Deleted from phone" else "Deleted $localCount from phone"
    localCount <= 0 -> if (remoteCount == 1) "Moved to Immich trash" else "Moved $remoteCount to Immich trash"
    remoteCount == 1 && localCount == 1 -> "Moved to Immich trash and deleted from phone"
    else -> "Moved $remoteCount to Immich trash and deleted $localCount from phone"
}

@HiltViewModel
class CleanupViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val insights: PhotoInsightsClient,
    private val assetActions: AssetActions,
    private val collections: CollectionsRepository,
    private val timelineRepository: TimelineRepository,
    private val urlProvider: UrlProvider,
) : ViewModel() {
    private val prefs = context.getSharedPreferences(CLEANUP_PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(CleanupUi())
    val state: StateFlow<CleanupUi> = _state.asStateFlow()

    private val _events = Channel<CleanupEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var pendingLocalDelete: PendingLocalDelete? = null

    init {
        load(CleanupFilter.LowQuality)
        viewModelScope.launch { collections.trashedAssets.collect(::dropTrashedInViewer) }
    }

    /** Photos trashed from the full-screen viewer leave the list and their burst groups. */
    private fun dropTrashedInViewer(ids: Set<String>) {
        _state.update { s ->
            val groups = s.similarGroups
                .map { g -> g.copy(assetIds = g.assetIds.filterNot { it in ids }) }
                .filter { it.assetIds.size > 1 }
            s.copy(
                items = s.items.filterNot { it.assetId in ids },
                selectedIds = s.selectedIds - ids,
                similarGroups = groups,
                keepByGroup = s.keepByGroup.mapValues { (_, kept) -> kept - ids }
                    .filterKeys { key -> groups.any { it.groupKey == key } },
            )
        }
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
                when (filter) {
                    CleanupFilter.Similar -> {
                        val groups = insights.similarGroups()
                        val defaults = groups.associate { g ->
                            val best = g.bestAssetId.takeIf { it in g.assetIds } ?: g.assetIds.firstOrNull()
                            g.groupKey to setOfNotNull(best)
                        }
                        _state.update {
                            it.copy(similarGroups = groups, keepByGroup = defaults, loading = false)
                        }
                    }

                    CleanupFilter.LargeFiles -> {
                        val dismissed = dismissedLargeFiles()
                        val items = timelineRepository.largeRemoteAssets(minBytes = LARGE_FILE_MIN_BYTES)
                            .filterNot { it.id in dismissed }
                            .map { it.toCleanupCandidate() }
                        publishViewerList(items)
                        _state.update { it.copy(items = items, loading = false) }
                    }

                    CleanupFilter.LowQuality, CleanupFilter.Documents, CleanupFilter.Sensitive -> {
                        val items = insights.cleanup(filter)
                        publishViewerList(items)
                        _state.update { it.copy(items = items, loading = false) }
                    }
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
                val localCopies = findLocalCopiesQuietly(toTrash)
                val trashedCount = assetActions.deleteRemoteIgnoringGone(toTrash)
                forgetInsightsQuietly(toTrash)
                runCatching { insights.resolveSimilarGroup(group.groupKey) }
                val message = deleteLocalCopiesIfAny(trashedCount, localCopies)
                _state.update {
                    it.copy(
                        similarGroups = it.similarGroups.filterNot { g -> g.groupKey == group.groupKey },
                        keepByGroup = it.keepByGroup - group.groupKey,
                        busy = false,
                        message = message,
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
                if (_state.value.filter == CleanupFilter.LargeFiles) {
                    dismissLargeFile(assetId)
                } else {
                    insights.dismiss(assetId)
                }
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
                val localCopies = findLocalCopiesQuietly(assetIds)
                val trashedCount = assetActions.deleteRemoteIgnoringGone(assetIds)
                forgetInsightsQuietly(assetIds)
                val message = deleteLocalCopiesIfAny(trashedCount, localCopies)
                removeItems(assetIds.toSet(), message)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Trash failed", e)
                _state.update { it.copy(busy = false, message = e.message ?: "Couldn't move to trash") }
            }
        }
    }

    fun trashSelected() = trash(_state.value.selectedIds.toList())

    /** Result of the Android 11+ system delete dialog for local phone copies. */
    fun onLocalDeleteResult(confirmed: Boolean) {
        val pending = pendingLocalDelete ?: return
        pendingLocalDelete = null
        viewModelScope.launch {
            if (confirmed) refreshTimelineQuietly()
            val message = if (confirmed) {
                deleteResultMessage(pending.remoteCount, pending.localCount)
            } else {
                val remotePart = if (pending.remoteCount == 1) {
                    "Moved to Immich trash"
                } else {
                    "Moved ${pending.remoteCount} to Immich trash"
                }
                "$remotePart (kept on phone)"
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    /** Drops the trashed photos' insights on the server in one batch; they're in Immich's trash already. */
    private suspend fun forgetInsightsQuietly(assetIds: List<String>) {
        try {
            insights.deleteRecords(assetIds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not forget insights of trashed photos", e)
        }
    }

    private suspend fun findLocalCopiesQuietly(remoteIds: List<String>) = try {
        timelineRepository.localCopiesForRemote(remoteIds)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not look up local copies", e)
        emptyList()
    }

    /**
     * Deletes [localCopies] from device storage after their Immich counterparts were trashed.
     * Returns the snackbar message, or null when waiting for the Android 11+ system dialog.
     */
    private suspend fun deleteLocalCopiesIfAny(
        remoteCount: Int,
        localCopies: List<com.github.ljarka.picfort.local.ImageData>,
    ): String? {
        refreshTimelineQuietly()
        if (localCopies.isEmpty()) return deleteResultMessage(remoteCount, localCount = 0)
        val uris = localCopies.map { it.uri }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pendingLocalDelete = PendingLocalDelete(remoteCount = remoteCount, localCount = uris.size)
            _events.send(CleanupEvent.ConfirmLocalDelete(assetActions.localDeleteRequest(uris)))
            null
        } else {
            val deleted = assetActions.deleteLocalLegacy(uris)
            if (deleted > 0) refreshTimelineQuietly()
            deleteResultMessage(remoteCount, deleted)
        }
    }

    private suspend fun refreshTimelineQuietly() {
        try {
            timelineRepository.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Timeline refresh after cleanup failed", e)
        }
    }

    private fun dismissedLargeFiles(): Set<String> = prefs.getStringSet(KEY_DISMISSED_LARGE_FILES, emptySet()).orEmpty()

    private fun dismissLargeFile(assetId: String) {
        val next = dismissedLargeFiles() + assetId
        prefs.edit().putStringSet(KEY_DISMISSED_LARGE_FILES, next).apply()
    }

    private fun removeItems(ids: Set<String>, message: String?) {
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
            items.map { GridAsset(id = it.assetId, isVideo = it.isVideo, durationMs = it.durationMs) },
        )
    }
}
