package com.github.ljarka.picfort.ui.image

import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.assets.AssetDetailsRepository
import com.github.ljarka.picfort.assets.SelectedAsset
import com.github.ljarka.picfort.assets.lockResultMessage
import com.github.ljarka.picfort.cleanup.PhotoInsightsClient
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.model.FrameResult
import com.github.ljarka.picfort.core.model.FrameSender
import com.github.ljarka.picfort.local.ImageData
import com.github.ljarka.picfort.locked.LOCKED_FOLDER_VIEWER_SOURCE
import com.github.ljarka.picfort.trash.TRASH_VIEWER_SOURCE
import com.github.ljarka.picfort.ui.timeline.AssetIndex
import com.github.ljarka.picfort.ui.timeline.ImageDetailsRoute
import com.github.ljarka.picfort.ui.timeline.TimelineRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import retrofit2.HttpException

private const val TAG = "ImageDetailsViewModel"

sealed interface FrameEvent {
    data class Message(val text: String) : FrameEvent
    data object OpenSettings : FrameEvent

    /** Android share chooser for the photo on screen (T-144). */
    data class Launch(val intent: Intent) : FrameEvent

    /** Android 11+ system dialog moving a phone-only photo to the phone's trash. */
    data class ConfirmLocalTrash(val request: IntentSender) : FrameEvent

    /** Android 11+ system dialog deleting phone copies of a photo just moved to the Locked Folder (T-144). */
    data class ConfirmLocalDelete(val request: IntentSender) : FrameEvent

    /** Immich requires the user's PIN (or initial PIN setup) before moving an asset into/out of the Locked Folder. */
    data class RequestPin(val asset: AssetIndex, val setupRequired: Boolean = false) : FrameEvent
}

@HiltViewModel
class ImageDetailsViewModel @Inject constructor(
    private val urlProvider: UrlProvider,
    private val repository: TimelineRepository,
    private val frameRepository: FrameSender,
    /** For video streaming: carries the Immich token and the cleartext policy. */
    val okHttpClient: OkHttpClient,
    private val detailsRepository: AssetDetailsRepository,
    private val collections: CollectionsRepository,
    private val assetActions: AssetActions,
    private val insights: PhotoInsightsClient,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    /** Album or search result to page through; null = the timeline. */
    private val source: String? = savedStateHandle.toRoute<ImageDetailsRoute>().source

    private val trashAllowedHere: Boolean = source != TRASH_VIEWER_SOURCE

    /** True when the viewer was opened from the Locked Folder: the lock icon is closed and unlocks back to timeline. */
    val isInLockedFolder: Boolean = source == LOCKED_FOLDER_VIEWER_SOURCE

    /** Not in the Trash screen's own viewer, and not a partner's photo: only its owner can trash it. */
    fun canTrash(asset: AssetIndex?): Boolean = trashAllowedHere && asset?.isPartner != true

    /** Own Immich (remote) assets outside Trash can be moved into or out of the Locked Folder (T-143). */
    fun canToggleLock(asset: AssetIndex?): Boolean =
        trashAllowedHere && asset != null && asset.assetType == AssetType.REMOTE && !asset.isPartner

    private val _revision = MutableStateFlow(0)

    /** Bumped after a photo left the list: pages re-read which asset they show. */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val _isTrashing = MutableStateFlow(false)
    val isTrashing: StateFlow<Boolean> = _isTrashing.asStateFlow()

    private val _isUpdatingLock = MutableStateFlow(false)
    val isUpdatingLock: StateFlow<Boolean> = _isUpdatingLock.asStateFlow()

    private val _isSharing = MutableStateFlow(false)
    val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()

    private var pendingLocalTrash: AssetIndex? = null

    /** Phone copies waiting for the system delete dialog after their Immich photo was locked (T-144). */
    private var pendingLocalDeleteCount: Int? = null

    private val _details = MutableStateFlow<DetailsState>(DetailsState.Loading)
    val details: StateFlow<DetailsState> = _details.asStateFlow()

    fun loadDetails(asset: AssetIndex) {
        _details.value = DetailsState.Loading
        viewModelScope.launch {
            _details.value = try {
                DetailsState.Loaded(detailsRepository.load(asset.assetId, asset.assetType, asset.isVideo))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DetailsState.Error(
                    if (e is java.io.IOException) "Can't reach the server" else "Couldn't load details",
                )
            }
        }
    }

    private val _frameEvents = Channel<FrameEvent>(Channel.BUFFERED)
    val frameEvents: Flow<FrameEvent> = _frameEvents.receiveAsFlow()

    private val _isSendingToFrame = MutableStateFlow(false)
    val isSendingToFrame: StateFlow<Boolean> = _isSendingToFrame.asStateFlow()

    fun getNumberOfPages(): Int = source?.let { collections.list(it).size } ?: repository.getAssetsCount()

    fun getAssetIndex(index: Int): Flow<AssetIndex> = flow {
        if (source != null) {
            val asset = collections.list(source).getOrNull(index)
            val id = asset?.id.orEmpty()
            val isPartner = id.isNotEmpty() && repository.isPartnerAsset(id)
            emit(AssetIndex(index, id, AssetType.REMOTE, asset?.isVideo ?: false, isPartner))
            return@flow
        }
        val asset = repository.getAsset(index)
        emit(
            AssetIndex(
                index = index,
                assetId = asset?.id ?: "",
                assetType = asset?.type ?: AssetType.LOCAL,
                isVideo = asset?.isVideo ?: false,
                isPartner = asset?.isPartner ?: false,
            ),
        )
    }

    fun getPreview(asset: AssetIndex): String = urlProvider.getPreview(asset.assetId, asset.assetType, asset.isVideo)

    fun getThumbnail(asset: AssetIndex): String =
        urlProvider.getThumbnail(asset.assetId, asset.assetType, asset.isVideo)

    fun getVideoUrl(asset: AssetIndex): String = urlProvider.getVideo(asset.assetId, asset.assetType)

    fun sendToImageFrame(assetId: String, assetType: AssetType) {
        if (_isSendingToFrame.value) return
        viewModelScope.launch {
            _isSendingToFrame.value = true
            val result = if (assetType == AssetType.LOCAL) {
                frameRepository.sendLocal(assetId)
            } else {
                frameRepository.send(assetId)
            }
            val event = when (result) {
                FrameResult.Sent -> FrameEvent.Message("Sent to frame")

                FrameResult.NotConfigured -> FrameEvent.OpenSettings

                FrameResult.Busy -> FrameEvent.Message("The frame is still refreshing, try again shortly")

                is FrameResult.TooSoon -> FrameEvent.Message(
                    result.retryAfterSeconds
                        ?.let { "Wait ${it}s before sending another photo" }
                        ?: "Too soon, wait a moment before sending another photo",
                )

                is FrameResult.Error -> FrameEvent.Message(result.message)
            }
            _isSendingToFrame.value = false
            _frameEvents.send(event)
        }
    }

    /** Share chooser for the photo on screen; Immich originals are downloaded to the cache first (T-144). */
    fun share(asset: AssetIndex) {
        if (_isSharing.value || asset.assetId.isEmpty()) return
        viewModelScope.launch {
            _isSharing.value = true
            try {
                val selected = SelectedAsset(asset.assetId, asset.assetType, bucket = 0, isVideo = asset.isVideo)
                _frameEvents.send(FrameEvent.Launch(assetActions.shareIntent(listOf(selected))))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Share failed", e)
                val message = if (e is java.io.IOException) "Can't reach the server" else "Couldn't share this photo"
                _frameEvents.send(FrameEvent.Message(message))
            } finally {
                _isSharing.value = false
            }
        }
    }

    /**
     * Immich photos go to Immich's trash (like the timeline's selection); phone-only photos go
     * through the system trash dialog. The viewer stays open on the next photo.
     */
    fun trash(asset: AssetIndex) {
        if (_isTrashing.value || asset.assetId.isEmpty() || !canTrash(asset)) return
        viewModelScope.launch {
            if (asset.assetType == AssetType.LOCAL) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pendingLocalTrash = asset
                    val request = assetActions.localTrashRequest(
                        listOf(SelectedAsset(asset.assetId, AssetType.LOCAL, bucket = 0, isVideo = asset.isVideo)),
                    )
                    _frameEvents.send(FrameEvent.ConfirmLocalTrash(request))
                } else {
                    _frameEvents.send(FrameEvent.Message("Deleting phone photos needs Android 11 or newer"))
                }
                return@launch
            }
            _isTrashing.value = true
            val message = try {
                assetActions.deleteRemoteIgnoringGone(listOf(asset.assetId))
                forgetInsightsQuietly(asset.assetId)
                afterTrashed(asset.assetId)
                "Moved to Immich trash"
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                Log.w(TAG, "Trash failed", e)
                if (e.code() == 400 ||
                    e.code() == 403
                ) {
                    "Only the owner can move this photo to the trash"
                } else {
                    "Couldn't move to trash"
                }
            } catch (e: Exception) {
                Log.w(TAG, "Trash failed", e)
                if (e is java.io.IOException) "Can't reach the server" else "Couldn't move to trash"
            } finally {
                _isTrashing.value = false
            }
            _frameEvents.send(FrameEvent.Message(message))
        }
    }

    /** Moves an Immich asset into the Locked Folder, or back to the timeline if already locked (T-143). */
    fun toggleLock(asset: AssetIndex) {
        if (_isUpdatingLock.value || asset.assetId.isEmpty() || !canToggleLock(asset)) return
        viewModelScope.launch {
            performToggleLock(asset, pinCode = null)
        }
    }

    /** Sets up a new PIN (if [setupPin] is true), unlocks the Immich session, and retries moving [asset]. */
    fun unlockAndToggleLock(asset: AssetIndex, pinCode: String, setupPin: Boolean = false) {
        if (_isUpdatingLock.value || asset.assetId.isEmpty() || pinCode.isBlank()) return
        viewModelScope.launch {
            performToggleLock(asset, pinCode = pinCode, setupPin = setupPin)
        }
    }

    private suspend fun performToggleLock(asset: AssetIndex, pinCode: String?, setupPin: Boolean = false) {
        _isUpdatingLock.value = true
        val targetVisibility = if (isInLockedFolder) "timeline" else "locked"
        // Phone copies of a photo about to be locked are deleted from the device (T-144, like Clean up).
        val localCopies = if (isInLockedFolder) emptyList() else findLocalCopiesQuietly(listOf(asset.assetId))
        val message = try {
            if (pinCode != null) {
                if (setupPin) assetActions.setupPinCode(pinCode)
                assetActions.unlockSession(pinCode)
            }
            assetActions.setRemoteVisibility(listOf(asset.assetId), targetVisibility)
            // A locked photo is out of the library: Clean up must not list it again on the next visit.
            if (!isInLockedFolder) forgetInsightsQuietly(asset.assetId)
            afterTrashed(asset.assetId)
            if (isInLockedFolder) "Moved back to timeline" else deleteLocalCopiesAfterLock(localCopies)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            Log.w(TAG, "Lock visibility update failed", e)
            when {
                pinCode == null && (e.code() == 400 || e.code() == 401 || e.code() == 403) -> {
                    val hasPin = runCatching { assetActions.authStatus().pinCode }.getOrDefault(true)
                    _frameEvents.send(FrameEvent.RequestPin(asset, setupRequired = !hasPin))
                    null
                }

                setupPin && e.code() == 400 -> "PIN must be 6 digits"

                pinCode != null && (e.code() == 400 || e.code() == 401) -> "Wrong PIN"

                else -> "Couldn't update locked folder"
            }
        } catch (e: Exception) {
            Log.w(TAG, "Lock visibility update failed", e)
            if (e is java.io.IOException) "Can't reach the server" else "Couldn't update locked folder"
        } finally {
            _isUpdatingLock.value = false
        }
        if (message != null) _frameEvents.send(FrameEvent.Message(message))
    }

    /** Result of the system trash dialog for a phone-only photo. */
    fun onLocalTrashResult(confirmed: Boolean) {
        val asset = pendingLocalTrash ?: return
        pendingLocalTrash = null
        if (!confirmed) return
        viewModelScope.launch {
            afterTrashed(asset.assetId)
            _frameEvents.send(FrameEvent.Message("Moved to the phone's trash"))
        }
    }

    /** Result of the system delete dialog for phone copies of a photo moved to the Locked Folder (T-144). */
    fun onLocalDeleteResult(confirmed: Boolean) {
        val count = pendingLocalDeleteCount ?: return
        pendingLocalDeleteCount = null
        viewModelScope.launch {
            if (confirmed) refreshQuietly()
            val message = if (confirmed) {
                lockResultMessage(remoteCount = 1, localCount = count)
            } else {
                lockResultMessage(remoteCount = 1, localCount = 0) + " (kept on phone)"
            }
            _frameEvents.send(FrameEvent.Message(message))
        }
    }

    /**
     * Deletes the locked photo's phone copies: the Android 11+ system dialog (message follows in
     * [onLocalDeleteResult]), or a best-effort delete on older releases. Null while the dialog is up.
     */
    private suspend fun deleteLocalCopiesAfterLock(localCopies: List<ImageData>): String? {
        if (localCopies.isEmpty()) return lockResultMessage(remoteCount = 1, localCount = 0)
        val uris = localCopies.map { it.uri }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            pendingLocalDeleteCount = uris.size
            _frameEvents.send(FrameEvent.ConfirmLocalDelete(assetActions.localDeleteRequest(uris)))
            null
        } else {
            val deleted = assetActions.deleteLocalLegacy(uris)
            if (deleted > 0) refreshQuietly()
            lockResultMessage(remoteCount = 1, localCount = deleted)
        }
    }

    private suspend fun findLocalCopiesQuietly(remoteIds: List<String>): List<ImageData> = try {
        repository.localCopiesForRemote(remoteIds)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Could not look up local copies", e)
        emptyList()
    }

    private suspend fun refreshQuietly() {
        try {
            repository.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Timeline refresh after local delete failed", e)
        }
    }

    private suspend fun afterTrashed(assetId: String) {
        collections.forgetTrashed(setOf(assetId))
        try {
            repository.refresh()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Timeline refresh after trash failed", e)
        }
        _revision.value++
    }

    /** The photo is in Immich's trash or Locked Folder: Clean up no longer needs its insight (best-effort). */
    private suspend fun forgetInsightsQuietly(assetId: String) {
        if (!insights.isConfigured) return
        try {
            insights.deleteRecords(listOf(assetId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not forget the insight of a trashed or locked photo", e)
        }
    }
}
