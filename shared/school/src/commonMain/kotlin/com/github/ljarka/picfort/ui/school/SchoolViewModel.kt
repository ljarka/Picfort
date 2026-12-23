package com.github.ljarka.picfort.ui.school

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.pollEvery
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.toLocalDateTime

private const val POLL_MILLIS = 60_000L
private const val MINUTE_MILLIS = 60_000L

/** The child chosen last, kept on the phone. */
interface SelectedChild {
    fun save(id: Long)

    /** Null until a child is chosen. */
    fun load(): Long?
}

data class SchoolUi(
    val configured: Boolean = true,
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val message: String? = null,
    val children: List<Child> = emptyList(),
    val selectedId: Long? = null,
    val day: DayOfWeek = DayOfWeek.MONDAY,
    val editing: Boolean = false,
    /** "14:32" (or "12 Nov 14:32") when showing the offline copy; editing is off then. */
    val offlineSince: String? = null,
    val today: DayOfWeek = DayOfWeek.MONDAY,
    val now: LocalTime = LocalTime(12, 0),
    /** A change is being saved: forms wait. */
    val saving: Boolean = false,
    /**
     * The family as shown everywhere (`allMembers`: Immich users and people added by hand, not the
     * hidden ones): the children's names and faces, and who can be added.
     */
    val family: List<FamilyMember> = emptyList(),
) {
    /** The family member [child] is, if any. */
    fun memberOf(child: Child): FamilyMember? = family.firstOrNull { it.id == child.memberId }

    /** The chosen child; the first one when it's gone. */
    val selected: Child? get() = children.firstOrNull { it.id == selectedId } ?: children.firstOrNull()
    val canEdit: Boolean get() = offlineSince == null && loadError == null
    val days: List<DayOfWeek> get() = visibleDays(selected, editing && canEdit)
}

/** Open for Android's `SchoolHiltViewModel`, which only passes the parameters in. */
open class SchoolViewModel(
    private val repository: SchoolRepository,
    private val server: PicfortServer,
    private val familyMembers: FamilyMemberProvider,
    private val selectedChild: SelectedChild,
) : ViewModel() {
    private val local = MutableStateFlow(
        SchoolUi(
            configured = server.isConfigured,
            isLoading = !repository.hasData,
            selectedId = selectedChild.load(),
        ).withClock().let { it.copy(day = it.today) },
    )
    private val _state = MutableStateFlow(local.value)
    val state: StateFlow<SchoolUi> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(local, repository.children, repository.offlineSince) { ui, children, offline ->
                // A child linked to a family member shows the member's current name and face.
                val named = children.map { child ->
                    ui.family.firstOrNull { it.id == child.memberId }
                        ?.let { child.copy(name = it.name, photoUrl = it.avatarUrl ?: child.photoUrl) }
                        ?: child
                }
                val withChildren = ui.copy(children = named, offlineSince = offline?.let(::savedAtText))
                withChildren.copy(day = shownDay(withChildren.day, withChildren.today, withChildren.days))
            }.collect { shown ->
                _state.value = shown
                // The chosen day's chip is gone (e.g. Saturday after editing): remember the day shown,
                // so the pager and the chosen day can't chase each other (T-069).
                local.update { if (it.day != shown.day && it.day !in shown.days) it.copy(day = shown.day) else it }
            }
        }
        viewModelScope.launch { familyMembers.allMembers.collect { all -> local.update { it.copy(family = all) } } }
    }

    /** Polls the server every minute while the tab is visible. */
    suspend fun keepFresh() {
        pollEvery(POLL_MILLIS) { refresh() }
    }

    /** Keeps "finishes at" and the current lesson right: the clock, every minute on the minute. */
    suspend fun tick() {
        while (true) {
            local.update { it.withClock() }
            delay(MINUTE_MILLIS - Clock.System.now().toEpochMilliseconds().mod(MINUTE_MILLIS))
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        // Names and faces for the children; not awaited (it can sync Immich users first, T-065).
        viewModelScope.launch { familyMembers.refresh() }
        if (!server.isConfigured) {
            local.update { it.copy(configured = false, isLoading = false, loadError = null) }
            return
        }
        local.update { it.copy(configured = true, isLoading = !repository.hasData) }
        val error = repository.refresh()
        val shown = repository.hasData
        local.update {
            it.copy(
                isLoading = false,
                // With something on screen (e.g. the offline copy) an error isn't a dead end.
                loadError = error?.message?.takeIf { !shown },
                editing = it.editing && error == null,
            )
        }
    }

    fun selectChild(id: Long) {
        selectedChild.save(id)
        local.update { it.copy(selectedId = id) }
    }

    fun selectDay(day: DayOfWeek) = local.update { it.copy(day = day) }

    fun toggleEditing() = local.update { it.copy(editing = !it.editing) }

    fun messageShown() = local.update { it.copy(message = null) }

    fun deleteChild(id: Long, done: () -> Unit) = save(done) { repository.deleteChild(id) }

    fun savePeriods(childId: Long, periods: List<Period>, done: () -> Unit) =
        save(done) { repository.setPeriods(childId, periods) }

    fun copyPeriods(childId: Long, fromChild: Long, done: () -> Unit) =
        save(done) { repository.copyPeriods(childId, fromChild) }

    /** [entryId] null adds a new entry. */
    fun saveEntry(childId: Long, entryId: Long?, draft: EntryDraft, done: () -> Unit) = save(done) {
        if (entryId == null) {
            repository.addEntry(childId, draft)
        } else {
            repository.updateEntry(childId, entryId, draft)
        }
    }

    fun deleteEntry(childId: Long, entryId: Long, done: () -> Unit) =
        save(done) { repository.deleteEntry(childId, entryId) }

    fun copyDay(childId: Long, from: DayOfWeek, to: List<DayOfWeek>, done: () -> Unit) =
        save(done) { repository.copyDay(childId, from, to) }

    private fun save(done: () -> Unit, change: suspend () -> Unit) {
        if (local.value.saving) return
        viewModelScope.launch {
            local.update { it.copy(saving = true) }
            try {
                change()
                done()
            } catch (e: PicfortServerException) {
                local.update { it.copy(message = "Couldn't save: ${e.message}") }
            } finally {
                local.update { it.copy(saving = false) }
            }
        }
    }

    private fun SchoolUi.withClock(): SchoolUi {
        val now = Clock.System.now().toLocalDateTime(TimeZoneContext.System.currentTimeZone())
        return copy(today = now.dayOfWeek, now = LocalTime(now.hour, now.minute))
    }
}
