package com.github.ljarka.picfort.ui.events

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.EventAlbum
import com.github.ljarka.picfort.core.model.EventAlbumsProvider
import com.github.ljarka.picfort.core.model.EventRepeat
import com.github.ljarka.picfort.core.model.EventsSegment
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.pollEvery
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

private const val EVENTS_POLL_MILLIS = 60_000L

open class EventsListViewModel(
    private val repository: EventsRepository,
    private val family: FamilyMemberProvider,
    /** Null on a phone without albums (iOS). */
    private val eventAlbums: EventAlbumsProvider?,
    private val server: PicfortServer,
) : ViewModel() {

    private data class Extra(
        val configured: Boolean = true,
        val isLoading: Boolean = true,
        val loadError: String? = null,
        val message: String? = null,
        val memberNames: Map<String, String> = emptyMap(),
        val members: List<FamilyMember> = emptyList(),
        val selectedMemberId: String? = null,
        val albumsById: Map<String, EventAlbum> = emptyMap(),
    )

    private val extra = MutableStateFlow(Extra(configured = server.isConfigured, isLoading = true))
    private val _state = MutableStateFlow(EventsListUi(configured = server.isConfigured, isLoading = true))
    val state: StateFlow<EventsListUi> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                repository.segment,
                repository.today,
                repository.upcoming,
                repository.past,
                combine(repository.hasMorePast, repository.isLoadingMorePast, extra, ::Triple),
            ) { segment, today, upcoming, past, (hasMore, loadingMore, ext) ->
                val activeEmpty = if (segment == EventsSegment.UPCOMING) upcoming.isEmpty() else past.isEmpty()
                EventsListUi(
                    configured = ext.configured,
                    segment = segment,
                    today = today,
                    upcomingEvents = upcoming,
                    pastEvents = past,
                    isLoading = ext.isLoading,
                    isLoadingMorePast = loadingMore,
                    hasMorePast = hasMore,
                    loadError = ext.loadError?.takeIf { activeEmpty },
                    message = ext.message,
                    memberNames = ext.memberNames,
                    members = ext.members,
                    selectedMemberId = ext.selectedMemberId?.takeIf { id -> ext.members.any { it.id == id } },
                    albumsById = ext.albumsById,
                )
            }.collect { _state.value = it }
        }
        viewModelScope.launch {
            family.allMembers.collect { members ->
                extra.update { it.copy(memberNames = members.associate { m -> m.id to m.name }, members = members) }
            }
        }
        viewModelScope.launch {
            repository.messages.collect { msg ->
                extra.update { it.copy(message = msg) }
            }
        }
    }

    suspend fun keepFresh() {
        pollEvery(intervalMillis = EVENTS_POLL_MILLIS) {
            refresh()
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
    }

    fun selectSegment(segment: EventsSegment) {
        if (repository.segment.value == segment) return
        repository.setSegment(segment)
        viewModelScope.launch { refresh() }
    }

    /** Filters the list to [memberId]'s events; null shows everyone's. */
    fun selectMember(memberId: String?) {
        extra.update { it.copy(selectedMemberId = memberId) }
    }

    fun loadMorePast() {
        viewModelScope.launch { repository.loadMorePast() }
    }

    fun messageShown() {
        extra.update { it.copy(message = null) }
    }

    private suspend fun refresh() {
        if (!server.isConfigured) {
            extra.update { it.copy(configured = false, isLoading = false, loadError = null) }
            return
        }
        val activeEmptyBefore = if (repository.segment.value == EventsSegment.UPCOMING) {
            repository.upcoming.value.isEmpty()
        } else {
            repository.past.value.isEmpty()
        }
        extra.update { it.copy(configured = true, isLoading = activeEmptyBefore, loadError = null) }
        viewModelScope.launch { family.refresh() }
        viewModelScope.launch {
            val map = runCatching { eventAlbums?.albums()?.associateBy { it.id } }.getOrNull()
            if (map != null) extra.update { it.copy(albumsById = map) }
        }
        val error = repository.refreshActive()
        extra.update {
            it.copy(
                isLoading = false,
                loadError = error?.message,
            )
        }
    }
}

open class EventDetailViewModel(
    private val repository: EventsRepository,
    private val family: FamilyMemberProvider,
    /** Null on a phone without albums (iOS). */
    private val eventAlbums: EventAlbumsProvider?,
    val eventId: Long,
) : ViewModel() {

    private val _state = MutableStateFlow(
        EventDetailUi(
            event = repository.cachedEvent(eventId),
            today = repository.today.value,
            myId = family.myId,
            isLoading = repository.cachedEvent(eventId) == null,
        ),
    )
    val state: StateFlow<EventDetailUi> = _state.asStateFlow()

    var onGone: (() -> Unit)? = null

    private var knownUsers: Map<String, String> = emptyMap()

    private fun authorName(event: FamilyEvent?): String = event?.let { knownUsers[it.createdBy] } ?: "Former member"

    private fun canDelete(event: FamilyEvent?): Boolean =
        event != null && !event.isBirthday && event.createdBy.isNotEmpty() && event.createdBy == family.myId

    init {
        viewModelScope.launch {
            combine(
                repository.upcoming,
                repository.past,
                repository.today,
                family.allMembers,
            ) { _, _, today, users ->
                // Hidden members still have a name; only ids no longer in Immich are "Former member".
                knownUsers = users.associate { it.id to it.name }
                val ev = repository.cachedEvent(eventId) ?: _state.value.event
                _state.value.copy(
                    event = ev,
                    today = today,
                    authorName = authorName(ev),
                    canDelete = canDelete(ev),
                    memberNames = knownUsers,
                    members = users,
                    myId = family.myId,
                )
            }.collect { _state.value = it }
        }
    }

    protected fun showMessage(message: String?) {
        _state.update { it.copy(message = message) }
    }

    open fun load() {
        viewModelScope.launch {
            family.refresh()
            _state.update { it.copy(isLoading = it.event == null, loadError = null) }
            try {
                val fresh = repository.fetchEvent(eventId)
                val album = fresh.albumId?.let { id -> runCatching { eventAlbums?.album(id) }.getOrNull() }
                _state.update {
                    it.copy(
                        event = fresh,
                        today = repository.rollOverMidnight(),
                        authorName = authorName(fresh),
                        canDelete = canDelete(fresh),
                        album = album,
                        albumUnavailable = eventAlbums != null && fresh.albumId != null && album == null,
                        isLoading = false,
                        loadError = null,
                    )
                }
            } catch (e: PicfortServerException.Gone) {
                repository.removeFromCache(eventId)
                repository.postMessage("This event no longer exists")
                onGone?.invoke()
            } catch (e: PicfortServerException) {
                _state.update {
                    if (it.event == null) {
                        it.copy(isLoading = false, loadError = e.message)
                    } else {
                        it.copy(isLoading = false, message = e.message)
                    }
                }
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            try {
                repository.delete(eventId)
                onDeleted()
            } catch (e: PicfortServerException.Gone) {
                repository.postMessage("This event no longer exists")
                onDeleted()
            } catch (e: PicfortServerException) {
                _state.update { it.copy(message = e.message) }
            }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }
}

open class EventFormViewModel(
    private val repository: EventsRepository,
    private val family: FamilyMemberProvider,
    /** Null on a phone without albums (iOS). */
    private val eventAlbums: EventAlbumsProvider?,
    /** Null for a new event. */
    private val editEventId: Long?,
) : ViewModel() {

    private var originalEvent: FamilyEvent? = editEventId?.let(repository::cachedEvent)

    private val _state = MutableStateFlow(
        initialUi(originalEvent, repository.rollOverMidnight(), editEventId != null)
            .copy(albumsAvailable = eventAlbums != null),
    )
    val state: StateFlow<EventFormUi> = _state.asStateFlow()

    init {
        if (editEventId != null && originalEvent == null) {
            viewModelScope.launch {
                try {
                    val fetched = repository.fetchEvent(editEventId)
                    originalEvent = fetched
                    _state.value = initialUi(fetched, repository.rollOverMidnight(), isEditing = true)
                        .copy(members = _state.value.members, albumsAvailable = eventAlbums != null)
                } catch (e: PicfortServerException) {
                    _state.update { it.copy(message = e.message) }
                }
            }
        }
    }

    fun onTitleChange(title: String) {
        updateDraft { copy(title = title.take(100)) }
    }

    fun onStartDateChange(date: LocalDate) {
        updateDraft {
            val clearedEnd = endDate?.takeIf { it > date }
            copy(startDate = date, endDate = clearedEnd)
        }
    }

    fun onEndDateChange(date: LocalDate?) {
        updateDraft {
            val validEnd = if (date != null && startDate != null && date <= startDate) null else date
            copy(endDate = validEnd)
        }
    }

    fun onStartTimeChange(time: LocalTime?) {
        updateDraft { copy(startTime = time) }
    }

    fun onLocationChange(location: String) {
        updateDraft { copy(location = location.take(200)) }
    }

    fun onNoteChange(note: String) {
        updateDraft { copy(note = note.take(2000)) }
    }

    fun onRepeatChange(repeat: EventRepeat?) {
        updateDraft { copy(repeat = repeat, repeatUntil = repeatUntil.takeIf { repeat != null }) }
    }

    fun onRepeatUntilChange(date: LocalDate?) {
        updateDraft {
            copy(repeatUntil = date?.takeIf { repeat != null && (startDate == null || it >= startDate) })
        }
    }

    init {
        loadAlbums()
        viewModelScope.launch {
            family.allMembers.collect { members ->
                _state.update { it.copy(members = members, myId = family.myId) }
            }
        }
        viewModelScope.launch {
            family.members.collect { immichUsers ->
                _state.update { it.copy(immichUsers = immichUsers) }
            }
        }
    }

    fun loadAlbums() {
        if (eventAlbums == null) return
        viewModelScope.launch {
            _state.update { it.copy(albumsLoading = true, albumsError = null) }
            try {
                val list = eventAlbums.albums()
                _state.update { it.copy(albums = list, albumsLoading = false, albumsError = null) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(albumsLoading = false, albumsError = e.message ?: "Could not load albums")
                }
            }
        }
    }

    fun onSelectNoAlbum() = updateDraft { copy(albumId = null, createNewAlbum = false) }

    fun onSelectCreateAlbum() = updateDraft { copy(albumId = null, createNewAlbum = true) }

    fun onSelectAlbum(album: EventAlbum) = updateDraft {
        copy(albumId = album.id, createNewAlbum = false, shareWithFamily = true)
    }

    fun onShareWithFamilyChange(share: Boolean) {
        _state.update { it.copy(shareWithFamily = share) }
    }

    /** "Who is it for": adds or removes a member, keeping the order they were chosen in (T-053). */
    fun onToggleMember(id: String) {
        updateDraft { copy(memberIds = if (id in memberIds) memberIds - id else memberIds + id) }
    }

    fun save(onSaved: (Long) -> Unit, onGone: () -> Unit) {
        val current = _state.value
        val start = current.startDate ?: return
        if (!current.canSave) return
        _state.update { it.copy(isSaving = true, message = null) }
        viewModelScope.launch {
            var resolvedAlbumId = current.albumId
            if (eventAlbums != null && current.createNewAlbum) {
                val familyIds = familyUserIds(current.immichUsers, family.myId)
                val createdAlbum = try {
                    eventAlbums.createAlbum(current.title.trim(), familyIds)
                } catch (e: Exception) {
                    _state.update {
                        it.copy(isSaving = false, message = e.message ?: "Could not create album")
                    }
                    return@launch
                }
                resolvedAlbumId = createdAlbum.id
                // Keep the created album id in the form so retrying Save after an event error
                // never creates a duplicate album.
                _state.update {
                    it.copy(
                        albumId = createdAlbum.id,
                        createNewAlbum = false,
                        albums = listOf(createdAlbum) + it.albums.filterNot { a -> a.id == createdAlbum.id },
                    )
                }
            }
            val draft = EventDraft(
                title = current.title,
                startDate = start,
                endDate = current.endDate,
                startTime = current.startTime,
                location = current.location,
                note = current.note,
                albumId = resolvedAlbumId,
                repeat = current.repeat,
                repeatUntil = current.repeatUntil,
                memberIds = current.memberIds,
            )
            try {
                val saved = if (editEventId != null) {
                    val base = originalEvent ?: repository.fetchEvent(editEventId)
                    repository.update(base, draft)
                } else {
                    repository.create(draft)
                }
                val selected = current.selectedAlbum
                if (eventAlbums != null && !current.createNewAlbum && selected != null && current.shareWithFamily) {
                    val missing = missingFamilyMembers(selected, familyUserIds(current.immichUsers, family.myId))
                    val isOwner = family.myId.isNotBlank() &&
                        (selected.ownerId == null || selected.ownerId == family.myId)
                    if (isOwner && missing.isNotEmpty()) {
                        runCatching { eventAlbums.shareAlbum(selected.id, missing) }
                            .onFailure { repository.postMessage("Saved, but the album couldn't be shared") }
                    }
                }
                _state.update { it.copy(isSaving = false, hasUnsavedChanges = false) }
                onSaved(saved.id)
            } catch (e: PicfortServerException.Gone) {
                editEventId?.let(repository::removeFromCache)
                repository.postMessage("This event no longer exists")
                _state.update { it.copy(isSaving = false) }
                onGone()
            } catch (e: PicfortServerException) {
                _state.update { it.copy(isSaving = false, message = e.message) }
            }
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    private fun updateDraft(block: EventFormUi.() -> EventFormUi) {
        _state.update { current ->
            val next = current.block()
            next.copy(hasUnsavedChanges = hasChanges(next, originalEvent))
        }
    }

    private companion object {
        fun initialUi(event: FamilyEvent?, today: LocalDate, isEditing: Boolean): EventFormUi = if (event != null) {
            EventFormUi(
                isEditing = true,
                title = event.title,
                // The form edits the series, so it starts from the first occurrence.
                startDate = event.seriesStartDate,
                endDate = event.seriesEndDate,
                startTime = event.startTime,
                location = event.location.orEmpty(),
                note = event.note.orEmpty(),
                repeat = event.repeat,
                repeatUntil = event.repeatUntil,
                editsSeries = event.repeats,
                memberIds = event.memberIds,
                albumId = event.albumId,
                today = today,
                hasUnsavedChanges = false,
            )
        } else {
            EventFormUi(
                isEditing = isEditing,
                startDate = today,
                today = today,
                hasUnsavedChanges = false,
            )
        }

        fun hasChanges(ui: EventFormUi, original: FamilyEvent?): Boolean {
            if (original == null) {
                return ui.title.isNotBlank() ||
                    ui.repeat != null ||
                    ui.endDate != null ||
                    ui.startTime != null ||
                    ui.location.isNotBlank() ||
                    ui.note.isNotBlank() ||
                    ui.memberIds.isNotEmpty()
            }
            return ui.title.trim() != original.title ||
                ui.startDate != original.seriesStartDate ||
                ui.endDate != original.seriesEndDate ||
                ui.repeat != original.repeat ||
                ui.repeatUntil != original.repeatUntil ||
                ui.startTime != original.startTime ||
                ui.location.trim().ifEmpty { null } != original.location ||
                ui.note.trim().ifEmpty { null } != original.note ||
                ui.memberIds != original.memberIds ||
                ui.createNewAlbum ||
                ui.albumId != original.albumId
        }
    }
}
