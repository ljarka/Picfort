package com.github.ljarka.picfort.ui.wall

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The compose sheet's place and, for a note on the map, its sending. */
data class ComposeState(
    val place: PlaceState = PlaceState.None,
    val sending: Boolean = false,
    val error: String? = null,
    /** The id of the note just posted. */
    val postedId: Int? = null,
)

/** Behind the compose sheet (T-154), on the Wall and on the map. A new sheet always starts without a place. */
@HiltViewModel
class ComposePlaceViewModel @Inject constructor(
    private val finder: PlaceFinder,
    private val repository: WallRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ComposeState())
    val state: StateFlow<ComposeState> = _state.asStateFlow()
    private var finding: Job? = null

    val isAllowed: Boolean get() = finder.isAllowed

    /** Looks up where the phone is now; without the permission says so. */
    fun findPlace(exact: Boolean) {
        finding?.cancel()
        _state.update { it.copy(place = PlaceState.Finding) }
        finding = viewModelScope.launch {
            val found = finder.find(exact)
            _state.update { it.copy(place = found) }
        }
    }

    fun removePlace() {
        finding?.cancel()
        _state.update { it.copy(place = PlaceState.None) }
    }

    /** The sheet closed. */
    fun reset() {
        finding?.cancel()
        _state.value = ComposeState()
    }

    /** Posts a note from the map; never without a place. */
    fun sendNote(text: String, photo: Uri?) {
        val place = (_state.value.place as? PlaceState.Found)?.place ?: return
        if (_state.value.sending) return
        _state.update { it.copy(sending = true, error = null) }
        viewModelScope.launch {
            try {
                val post = repository.create(text, photo, place)
                _state.update { it.copy(sending = false, postedId = post.id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // e.g. an unreadable photo, not only server errors
                _state.update { it.copy(sending = false, error = "Couldn't post: ${e.message}") }
            }
        }
    }
}
