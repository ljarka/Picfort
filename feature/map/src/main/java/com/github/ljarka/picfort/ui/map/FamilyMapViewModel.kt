package com.github.ljarka.picfort.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.MapNote
import com.github.ljarka.picfort.core.model.MapNotes
import com.github.ljarka.picfort.core.model.NotificationPollTrigger
import com.github.ljarka.picfort.core.model.pollEvery
import com.github.ljarka.picfort.core.network.PicfortServerException
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val REFRESH_MS = 60_000L

@HiltViewModel
internal class FamilyMapViewModel(
    private val backend: FamilyPositionsBackend,
    private val family: FamilyMemberProvider,
    private val reporter: LocationReporter,
    private val pollTrigger: NotificationPollTrigger,
    private val mapNotes: MapNotes,
    private val preferences: MapPreferences,
    private val clock: Clock,
) : ViewModel() {
    @Inject
    constructor(
        backend: FamilyPositionsBackend,
        family: FamilyMemberProvider,
        reporter: LocationReporter,
        pollTrigger: NotificationPollTrigger,
        mapNotes: MapNotes,
        preferences: MapPreferences,
    ) : this(backend, family, reporter, pollTrigger, mapNotes, preferences, Clock.systemUTC())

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
        val focus: MapFocus = MapFocus(),
    ) {
        fun focusedOn(memberId: String? = null, noteId: Int? = null) =
            copy(focus = MapFocus(memberId, noteId, focus.seq + 1))
    }

    private val loaded = MutableStateFlow(
        Loaded(backend.isConfigured, notSharing(), clock.instant(), showNotes = preferences.showNotes),
    )
    private var noteOpened = false

    val state: StateFlow<FamilyMapUi> =
        combine(loaded, family.members, family.hiddenIds.onStart { emit(emptySet()) }, ::ui)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ui(loaded.value, emptyList(), emptySet()))

    private fun ui(l: Loaded, members: List<FamilyMember>, hidden: Set<String>) = FamilyMapUi(
        configured = l.configured,
        loaded = l.positions != null,
        members = members.map { MapMember(it, l.positions?.get(it.id)) },
        selectedId = l.selectedId,
        notSharing = l.notSharing,
        error = l.error,
        now = l.now,
        // Like on the Wall: no posts from hidden test accounts.
        notes = l.notes?.filter { it.authorId !in hidden },
        notesFailed = l.notesFailed,
        showNotes = l.showNotes,
        noteIds = l.noteIds,
        noteIndex = l.noteIndex,
        focus = l.focus,
    )

    /** Runs while the map is on screen: positions every minute, and my own once, if I share it. */
    suspend fun keepFresh() = coroutineScope {
        recheck()
        if (!backend.isConfigured) return@coroutineScope
        launch { quietly { family.refresh() } }
        launch {
            reporter.report() // may take half a minute, so the others don't wait for it
            refresh()
        }
        pollEvery(REFRESH_MS) {
            launch { refreshNotes() }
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
