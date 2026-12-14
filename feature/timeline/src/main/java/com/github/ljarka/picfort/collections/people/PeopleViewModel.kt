package com.github.ljarka.picfort.collections.people

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.collections.BrowseablePerson
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.LoadState
import com.github.ljarka.picfort.collections.describeError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class PeopleViewModel @Inject constructor(
    private val repository: CollectionsRepository,
    private val urlProvider: UrlProvider,
) : ViewModel() {

    private val _people = MutableStateFlow<LoadState<List<BrowseablePerson>>>(LoadState.Loading)
    val people: StateFlow<LoadState<List<BrowseablePerson>>> = _people.asStateFlow()

    init {
        load()
    }

    fun reload() {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _people.value = LoadState.Loading
            _people.value = try {
                LoadState.Loaded(repository.browseablePeople())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LoadState.Error(describeError(e))
            }
        }
    }

    fun thumbnail(personId: String): String = urlProvider.personThumbnail(personId)
}
