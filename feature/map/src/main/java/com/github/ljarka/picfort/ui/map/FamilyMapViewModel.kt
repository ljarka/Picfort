package com.github.ljarka.picfort.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.CurrentLocation
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapNotes
import com.github.ljarka.picfort.core.model.MapPhoto
import com.github.ljarka.picfort.core.model.MapPhotos
import com.github.ljarka.picfort.core.model.NotificationPollTrigger
import com.github.ljarka.picfort.core.model.pollEvery
import com.github.ljarka.picfort.core.network.PicfortServerException
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val REFRESH_MS = 60_000L
private const val HERE_FAILED_MS = 6_000L

@HiltViewModel
internal class FamilyMapViewModel(
    private val backend: FamilyPositionsBackend,
    private val family: FamilyMemberProvider,
    private val reporter: LocationReporter,
    private val pollTrigger: NotificationPollTrigger,
    private val mapNotes: MapNotes,
    private val mapPhotos: MapPhotos,
    private val preferences: MapPreferences,
    private val phone: CurrentLocation,
    private val clock: Clock,
) : ViewModel() {
    @Inject
    constructor(
        backend: FamilyPositionsBackend,
        family: FamilyMemberProvider,
        reporter: LocationReporter,
        pollTrigger: NotificationPollTrigger,
        mapNotes: MapNotes,
        mapPhotos: MapPhotos,
        preferences: MapPreferences,
        phone: CurrentLocation,
    ) : this(backend, family, reporter, pollTrigger, mapNotes, mapPhotos, preferences, phone, Clock.systemUTC())

    /** The screen without the members' names and pictures. */
    private data class Loaded(
        val configured: Boolean,
        val notSharing: Boolean,
        val now: Instant,
        val positions: Map<String, Position>? = null,
        val selectedId: String? = null,
        val error: String? = null,
        val notes: List<MapNote>? = null,
        val notesFailed: Boolean = false,
        val showNotes: Boolean,
        val noteIds: List<Int> = emptyList(),
        val noteIndex: Int = 0,
        val showPhotos: Boolean,
        val photos: List<MapPhoto>? = null,
        val personPhotos: PersonPhotos? = null,
        val photosFailed: Boolean = false,
        /** A new number loads the photos again. */
        val photosTry: Int = 0,
        val focus: MapFocus = MapFocus(),
        val here: Position? = null,
        val locating: Boolean = false,
        val hereFailed: Boolean = false,
    ) {
        fun focusedOn(memberId: String? = null, noteId: Int? = null, here: Boolean = false) =
            copy(focus = MapFocus(memberId, noteId, here, focus.seq + 1))
    }

    /** The best photos an Immich person is in. */
    private data class PersonPhotos(val personId: String, val ids: Set<String>)

    private data class PhotoQuery(val show: Boolean, val personId: String?, val attempt: Int)

    private data class Family(
        val members: List<FamilyMember> = emptyList(),
        val everyone: List<FamilyMember> = emptyList(),
        val hidden: Set<String> = emptySet(),
        val personIds: Map<String, String> = emptyMap(),
    )

    private val loaded = MutableStateFlow(
        Loaded(
            backend.isConfigured,
            notSharing(),
            clock.instant(),
            showNotes = preferences.showNotes,
            showPhotos = preferences.showPhotos,
        ),
    )
    private val people = combine(
        family.members,
        family.allMembers,
        family.hiddenIds.onStart { emit(emptySet()) },
        family.myPersonIds,
        ::Family,
    )
    private var noteOpened = false
    private var locating: Job? = null

    val state: StateFlow<FamilyMapUi> =
        combine(loaded, people, ::ui)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ui(loaded.value, Family()))

    private fun ui(l: Loaded, people: Family) = FamilyMapUi(
        configured = l.configured,
        loaded = l.positions != null,
        // Someone added by hand has no phone here, but has photos.
        members = (if (l.showPhotos) people.everyone else people.members)
            .map { MapMember(it, l.positions?.get(it.id)) },
        selectedId = l.selectedId,
        notSharing = l.notSharing,
        error = l.error,
        now = l.now,
        // Like on the Wall: no posts from hidden test accounts.
        notes = l.notes?.filter { it.authorId !in people.hidden },
        notesFailed = l.notesFailed,
        showNotes = l.showNotes,
        noteIds = l.noteIds,
        noteIndex = l.noteIndex,
        showPhotos = l.showPhotos,
        photos = if (l.showPhotos) photosToShow(l, people.personIds) else null,
        photosFailed = l.showPhotos && l.photosFailed,
        linkedIds = people.personIds.keys,
        focus = l.focus,
        here = l.here,
        locating = l.locating,
        hereFailed = l.hereFailed,
    )

    private fun photosToShow(l: Loaded, personIds: Map<String, String>): List<MapPhoto>? {
        if (l.selectedId == null) return l.photos
        val personId = personIds[l.selectedId] ?: return emptyList()
        val with = l.personPhotos?.takeIf { it.personId == personId } ?: return null
        return l.photos?.filter { it.id in with.ids }
    }

    /** Runs while the map is on screen: positions every minute, and my own once, if I share it. */
    suspend fun keepFresh() = coroutineScope {
        recheck()
        if (!backend.isConfigured) return@coroutineScope
        launch { quietly { family.refresh() } }
        launch { keepPhotos() }
        launch {
            reporter.report() // may take half a minute, so the others don't wait for it
            refresh()
        }
        pollEvery(REFRESH_MS) {
            launch { refreshNotes() }
            launch { refreshHere() }
            refresh()
        }
    }

    private suspend fun refreshNotes() {
        try {
            val notes = mapNotes.all()
            loaded.update { it.copy(notes = notes, notesFailed = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loaded.update { it.copy(notesFailed = true) }
        }
    }

    /** Loads the photos once per visit, and those of a selected person. Nothing while the switch is off. */
    private suspend fun keepPhotos() {
        var fresh = false
        combine(loaded, family.myPersonIds) { l, personIds ->
            PhotoQuery(l.showPhotos, l.selectedId?.let { personIds[it] }, l.photosTry)
        }.distinctUntilChanged().collectLatest { query ->
            if (!query.show) return@collectLatest
            loaded.update { it.copy(photosFailed = false) }
            try {
                if (!fresh) {
                    val photos = mapPhotos.best()
                    fresh = true
                    loaded.update { it.copy(photos = photos) }
                }
                if (query.personId != null) {
                    val ids = mapPhotos.bestIdsOf(query.personId)
                    loaded.update { it.copy(personPhotos = PersonPhotos(query.personId, ids)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loaded.update { it.copy(photosFailed = true) }
            }
        }
    }

    private suspend fun refresh() {
        try {
            val positions = backend.all()
            loaded.update { it.copy(positions = positions, error = null, now = clock.instant()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = if (e is PicfortServerException) e.message else "Can't load the family's positions"
            loaded.update { it.copy(error = message, now = clock.instant()) }
        }
    }

    /** A tap on a person: shows them, or everyone when they were already chosen. */
    fun select(id: String?) = loaded.update { l ->
        val chosen = id.takeIf { it != l.selectedId }
        l.copy(selectedId = chosen, noteIds = emptyList()).focusedOn(memberId = chosen)
    }

    /** A tap on a note, or on several at the same place: its card. The map stays where it is. */
    fun selectNotes(ids: List<Int>) = loaded.update { it.copy(noteIds = ids, noteIndex = 0, selectedId = null) }

    /** The next note at the same place, after the last one the first. */
    fun nextNote() = loaded.update { l ->
        l.copy(noteIndex = if (l.noteIds.isEmpty()) 0 else (l.noteIndex + 1) % l.noteIds.size)
    }

    fun closeNote() = selectNotes(emptyList())

    /** The map was opened from a post's place on the Wall. Once: coming back to the map keeps what is there. */
    fun openAt(noteId: Int) {
        if (noteOpened) return
        noteOpened = true
        loaded.update { it.copy(noteIds = listOf(noteId), noteIndex = 0, selectedId = null).focusedOn(noteId = noteId) }
    }

    /** I just posted a note here. */
    fun onNotePosted(noteId: Int) {
        viewModelScope.launch {
            refreshNotes()
            loaded.update {
                it.copy(noteIds = listOf(noteId), noteIndex = 0, selectedId = null).focusedOn(noteId = noteId)
            }
        }
    }

    fun showNotes(show: Boolean) {
        preferences.showNotes = show
        loaded.update { it.copy(showNotes = show, noteIds = emptyList()) }
    }

    fun showPhotos(show: Boolean) {
        preferences.showPhotos = show
        // Someone added by hand is only in the row while photos are on.
        val leaves = !show && state.value.selected?.member?.isImmichUser == false
        loaded.update { it.copy(showPhotos = show, selectedId = it.selectedId.takeUnless { leaves }) }
    }

    fun retryPhotos() = loaded.update { it.copy(photosTry = it.photosTry + 1) }

    /** The full-screen viewer's source for the tapped photos. */
    fun viewerSource(ids: List<String>): String = mapPhotos.viewerSource(ids)

    /**
     * "My location": the map goes to where the phone is. Only on this phone, also when I don't share.
     * At once to the place known so far, then to the fresh one, unless something else was tapped meanwhile.
     */
    fun locate() {
        recheck()
        if (loaded.value.locating) return
        locating?.cancel() // may still be showing that it failed
        locating = viewModelScope.launch {
            loaded.update {
                val next = it.copy(locating = true, hereFailed = false)
                if (it.here != null) next.focusedOn(here = true) else next
            }
            val seq = loaded.value.focus.seq
            val fix = try {
                herePosition()
            } finally {
                loaded.update { it.copy(locating = false) }
            }
            loaded.update {
                val next = it.copy(here = fix, hereFailed = fix == null)
                val untouched = it.focus.seq == seq && it.noteIds.isEmpty()
                if (fix != null && untouched) next.focusedOn(here = true) else next
            }
            if (fix == null) {
                delay(HERE_FAILED_MS)
                loaded.update { it.copy(hereFailed = false) }
            }
        }
    }

    /** The dot follows the phone while the map is open; an old place would be wrong, so then it goes. */
    private suspend fun refreshHere() {
        if (loaded.value.here == null || loaded.value.locating) return
        val fix = herePosition()
        loaded.update { it.copy(here = fix) }
    }

    private suspend fun herePosition(): Position? =
        if (phone.isAllowed) phone.current()?.let { Position(it.lat, it.lon, it.accuracyM, clock.instant()) } else null

    fun turnSharingOn() {
        reporter.setSharing(true)
        onAccessChanged()
    }

    /** The switch or Android's permission changed: re-plan the job, send and show my position. */
    fun onAccessChanged() {
        recheck()
        pollTrigger.refresh()
        viewModelScope.launch {
            reporter.report()
            refresh()
        }
    }

    private fun recheck() = loaded.update { it.copy(configured = backend.isConfigured, notSharing = notSharing()) }

    private fun notSharing() = !reporter.isSharing || reporter.access == LocationAccess.None

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The members known so far stay.
        }
    }
}
