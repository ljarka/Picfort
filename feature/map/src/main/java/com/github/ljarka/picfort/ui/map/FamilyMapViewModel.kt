package com.github.ljarka.picfort.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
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
    private val clock: Clock,
) : ViewModel() {
    @Inject
    constructor(
        backend: FamilyPositionsBackend,
        family: FamilyMemberProvider,
        reporter: LocationReporter,
        pollTrigger: NotificationPollTrigger,
    ) : this(backend, family, reporter, pollTrigger, Clock.systemUTC())

    /** The screen without the members' names and pictures. */
    private data class Loaded(
        val configured: Boolean,
        val notSharing: Boolean,
        val now: Instant,
        val positions: Map<String, Position>? = null,
        val selectedId: String? = null,
        val error: String? = null,
    )

    private val loaded = MutableStateFlow(Loaded(backend.isConfigured, notSharing(), clock.instant()))

    val state: StateFlow<FamilyMapUi> = combine(loaded, family.members, ::ui)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ui(loaded.value, emptyList()))

    private fun ui(l: Loaded, members: List<FamilyMember>) = FamilyMapUi(
        configured = l.configured,
        loaded = l.positions != null,
        members = members.map { MapMember(it, l.positions?.get(it.id)) },
        selectedId = l.selectedId,
        notSharing = l.notSharing,
        error = l.error,
        now = l.now,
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
        pollEvery(REFRESH_MS) { refresh() }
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
    fun select(id: String?) = loaded.update { l -> l.copy(selectedId = id.takeIf { it != l.selectedId }) }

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
