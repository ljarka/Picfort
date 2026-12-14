package com.github.ljarka.picfort.collections.people

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.collections.CollectionsRepository
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.collections.LoadState
import com.github.ljarka.picfort.collections.describeError
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.ui.timeline.PeopleRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class PersonAssetsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: CollectionsRepository,
    private val urlProvider: UrlProvider,
) : ViewModel() {

    private val route = savedStateHandle.toRoute<PeopleRoute>()
    val personId: String = route.personId
    val personName: String = route.name

    private val _assets = MutableStateFlow<LoadState<List<GridAsset>>>(LoadState.Loading)
    val assets: StateFlow<LoadState<List<GridAsset>>> = _assets.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private var nextPage: Int? = 1
    private var loading = false

    val source: String get() = "person:$personId"

    init {
        fetch(1)
    }

    fun reload() {
        nextPage = 1
        fetch(1)
    }

    fun loadMore() {
        val page = nextPage ?: return
        fetch(page)
    }

    fun sendToFrame() {
        viewModelScope.launch {
            val albumId = runCatching { repository.personDetail(personId).albumId }.getOrNull()
            if (albumId != null) {
                _message.value = "Funkcja niedostępna dla tej osoby"
            } else {
                _message.value = "Funkcja niedostępna dla tej osoby"
            }
        }
    }

    fun messageShown() {
        _message.value = null
    }

    fun thumbnail(asset: GridAsset): String = urlProvider.getThumbnail(asset.id, AssetType.REMOTE, asset.isVideo)

    private fun fetch(page: Int) {
        if (loading) return
        loading = true
        viewModelScope.launch {
            try {
                val result = repository.personAssets(personId, page)
                val before = (_assets.value as? LoadState.Loaded)?.value.takeIf { page > 1 }.orEmpty()
                val all = before + result.assets
                repository.putList(source, all)
                nextPage = result.nextPage
                _assets.value = LoadState.Loaded(all)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (page == 1) _assets.value = LoadState.Error(describeError(e))
            } finally {
                loading = false
            }
        }
    }
}
