package com.github.ljarka.picfort.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.cleanup.MyLibraryStatus
import com.github.ljarka.picfort.cleanup.PhotoInsightsClient
import com.github.ljarka.picfort.collections.ApiKeyCreated
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.TagDto
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TimelineSettingsUi(
    val tags: List<TagDto> = emptyList(),
    val loadingTags: Boolean = true,
    val tagsError: String? = null,
    val deletingTagId: String? = null,
    val cleanupCount: Int? = null,
    val message: String? = null,
    /** The user's own library on the photo AI (T-104); null: no server or no photo AI. */
    val myLibrary: MyLibraryStatus? = null,
    val myLibraryBusy: Boolean = false,
)

@HiltViewModel
class TimelineSettingsViewModel @Inject constructor(
    private val timelineRepository: TimelineRepository,
    private val collections: CollectionsRepository,
    private val photoInsights: PhotoInsightsClient,
) : ViewModel() {
    val hideNonPhotos: StateFlow<Boolean> = timelineRepository.hideNonPhotos
    val showBest: StateFlow<Boolean> = timelineRepository.showBest

    private val _state = MutableStateFlow(TimelineSettingsUi())
    val state: StateFlow<TimelineSettingsUi> = _state.asStateFlow()

    init {
        loadTags()
        loadCleanupStatus()
        loadMyLibrary()
    }

    fun loadMyLibrary() {
        if (!photoInsights.isConfigured) return
        viewModelScope.launch {
            _state.update { it.copy(myLibrary = photoInsights.myLibrary()) }
        }
    }

    /**
     * Turns the photo AI on for the user's own library (T-104): creates a narrow Immich API key
     * with the user's session and hands it to the Picfort server. If the server refuses it, the
     * key is deleted again so no stray key is left in Immich.
     */
    fun enableMyLibrary() {
        if (_state.value.myLibraryBusy) return
        _state.update { it.copy(myLibraryBusy = true) }
        viewModelScope.launch {
            var created: ApiKeyCreated? = null
            try {
                created = collections.createPhotoAiKey()
                val status = photoInsights.addMyLibrary(created.secret, created.apiKey.id)
                _state.update {
                    it.copy(myLibrary = status, myLibraryBusy = false, message = "Photo AI turned on for your photos")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                created?.let { key -> runCatching { collections.deleteApiKey(key.apiKey.id) } }
                _state.update {
                    it.copy(myLibraryBusy = false, message = e.message ?: "Couldn't turn the photo AI on")
                }
            }
        }
    }

    /**
     * Replaces the user's key with a new one holding today's [PHOTO_AI_KEY_PERMISSIONS] (T-141):
     * the server swaps it in first, then the old key is deleted in Immich. If the server refuses
     * the new key, it is deleted and the old one keeps working.
     */
    fun renewMyLibraryKey() {
        if (_state.value.myLibraryBusy) return
        val oldKeyId = _state.value.myLibrary?.keyId.orEmpty()
        _state.update { it.copy(myLibraryBusy = true) }
        viewModelScope.launch {
            var created: ApiKeyCreated? = null
            try {
                created = collections.createPhotoAiKey()
                val status = photoInsights.addMyLibrary(created.secret, created.apiKey.id)
                if (oldKeyId.isNotEmpty() && oldKeyId != created.apiKey.id) {
                    runCatching { collections.deleteApiKey(oldKeyId) }
                }
                _state.update { it.copy(myLibrary = status, myLibraryBusy = false, message = "Key renewed") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                created?.let { key -> runCatching { collections.deleteApiKey(key.apiKey.id) } }
                _state.update {
                    it.copy(myLibraryBusy = false, message = e.message ?: "Couldn't renew the key")
                }
            }
        }
    }

    /** Takes the user's key off the server and deletes it in Immich (T-104). */
    fun disableMyLibrary() {
        if (_state.value.myLibraryBusy) return
        _state.update { it.copy(myLibraryBusy = true) }
        viewModelScope.launch {
            try {
                val keyId = photoInsights.removeMyLibrary()
                if (keyId.isNotEmpty()) runCatching { collections.deleteApiKey(keyId) }
                _state.update {
                    it.copy(
                        myLibrary = photoInsights.myLibrary(),
                        myLibraryBusy = false,
                        message = "Photo AI turned off for your photos",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(myLibraryBusy = false, message = e.message ?: "Couldn't turn the photo AI off")
                }
            }
        }
    }

    fun loadCleanupStatus() {
        if (!photoInsights.isConfigured) return
        viewModelScope.launch {
            val status = photoInsights.status()
            _state.update { it.copy(cleanupCount = status?.cleanupCount) }
        }
    }

    fun setHideNonPhotos(enabled: Boolean) = timelineRepository.setHideNonPhotos(enabled)

    fun setShowBest(enabled: Boolean) = timelineRepository.setShowBest(enabled)

    fun loadTags() {
        _state.update { it.copy(loadingTags = true, tagsError = null) }
        viewModelScope.launch {
            try {
                val tags = collections.allTags()
                _state.update { it.copy(tags = tags, loadingTags = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loadingTags = false, tagsError = e.message ?: "Could not load tags") }
            }
        }
    }

    fun deleteTag(tag: TagDto) {
        if (_state.value.deletingTagId != null) return
        _state.update { it.copy(deletingTagId = tag.id) }
        viewModelScope.launch {
            try {
                collections.deleteTag(tag.id)
                _state.update { s ->
                    s.copy(
                        tags = s.tags.filterNot { it.id == tag.id },
                        deletingTagId = null,
                        message = "Deleted tag \"${tag.value.ifBlank { tag.name }}\"",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(deletingTagId = null, message = e.message ?: "Could not delete tag")
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}
