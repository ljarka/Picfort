package com.github.ljarka.picfort.collections

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.github.ljarka.picfort.UrlProvider
import com.github.ljarka.picfort.assets.AssetActions
import com.github.ljarka.picfort.cleanup.AlbumSuggestionDto
import com.github.ljarka.picfort.cleanup.PhotoInsightsClient
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.database.UserEntity
import com.github.ljarka.picfort.core.database.UsersDao
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.network.CleartextNotAllowedException
import com.github.ljarka.picfort.ui.timeline.AlbumRoute
import com.github.ljarka.picfort.ui.timeline.TimelineRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import retrofit2.HttpException

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Loaded<T>(val value: T) : LoadState<T>
    data class Error(val message: String) : LoadState<Nothing>
}

/**
 * What to show for a failed load. An unexpected error (e.g. a response the app can't read after a
 * server update, T-061) is logged and named, so a screenshot is enough to tell what broke.
 */
fun describeError(e: Exception): String = when (e) {
    is CleartextNotAllowedException -> e.message ?: "Use https://"

    is IOException -> "Can't reach the server"

    is HttpException -> "Server error (HTTP ${e.code()})"

    else -> {
        Log.w("Picfort", "Unexpected error", e)
        "Something went wrong (${e.javaClass.simpleName})"
    }
}

private suspend fun <T> load(block: suspend () -> T): LoadState<T> = try {
    LoadState.Loaded(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    LoadState.Error(describeError(e))
}

@HiltViewModel
class AlbumsViewModel @Inject constructor(
    private val repository: CollectionsRepository,
    private val urlProvider: UrlProvider,
    private val family: FamilyMemberProvider,
    private val photoInsights: PhotoInsightsClient,
) : ViewModel() {
    private val _albums = MutableStateFlow<LoadState<List<AlbumDto>>>(LoadState.Loading)
    val albums: StateFlow<LoadState<List<AlbumDto>>> = _albums.asStateFlow()

    private val _suggestions = MutableStateFlow<List<AlbumSuggestionDto>>(emptyList())
    val suggestions: StateFlow<List<AlbumSuggestionDto>> = _suggestions.asStateFlow()

    private val _busySuggestion = MutableStateFlow<String?>(null)
    val busySuggestion: StateFlow<String?> = _busySuggestion.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _filter = MutableStateFlow(AlbumsFilter.All)
    val filter: StateFlow<AlbumsFilter> = _filter.asStateFlow()

    val myId: String get() = family.myId

    init {
        reload()
        viewModelScope.launch {
            repository.deletedAlbums.collect { id ->
                _albums.update { state ->
                    if (state is LoadState.Loaded) LoadState.Loaded(state.value.filterNot { it.id == id }) else state
                }
            }
        }
        viewModelScope.launch {
            repository.updatedAlbums.collect { updated ->
                _albums.update { state ->
                    if (state is LoadState.Loaded) {
                        LoadState.Loaded(state.value.map { if (it.id == updated.id) updated else it })
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun setFilter(filter: AlbumsFilter) {
        _filter.value = filter
    }

    fun canDelete(album: AlbumDto): Boolean = album.canDelete(family.myId)

    fun reload() {
        _albums.value = LoadState.Loading
        viewModelScope.launch { _albums.value = load { repository.albums() } }
        viewModelScope.launch { _suggestions.value = photoInsights.albumSuggestions() }
    }

    fun createSuggestedAlbum(suggestion: AlbumSuggestionDto, title: String) {
        val clean = title.trim()
        if (clean.isEmpty() || _busySuggestion.value != null) return
        _busySuggestion.value = suggestion.clusterKey
        viewModelScope.launch {
            try {
                repository.createAlbum(clean, suggestion.assetIds)
                runCatching { photoInsights.markAlbumSuggestionCreated(suggestion.clusterKey) }
                _suggestions.update { it.filterNot { s -> s.clusterKey == suggestion.clusterKey } }
                _message.value = "Created \"$clean\""
                _albums.value = load { repository.albums() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = describeError(e)
            } finally {
                _busySuggestion.value = null
            }
        }
    }

    fun dismissSuggestion(clusterKey: String) {
        if (_busySuggestion.value != null) return
        _busySuggestion.value = clusterKey
        viewModelScope.launch {
            try {
                photoInsights.dismissAlbumSuggestion(clusterKey)
                _suggestions.update { it.filterNot { s -> s.clusterKey == clusterKey } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = describeError(e)
            } finally {
                _busySuggestion.value = null
            }
        }
    }

    fun messageShown() {
        _message.value = null
    }

    fun thumbnail(album: AlbumDto): String? =
        album.albumThumbnailAssetId?.let { urlProvider.getThumbnail(it, AssetType.REMOTE) }

    fun assetThumbnail(assetId: String): String = urlProvider.getThumbnail(assetId, AssetType.REMOTE)

    fun registerSuggestionPhotos(suggestion: AlbumSuggestionDto): String {
        val source = "suggestion:${suggestion.clusterKey}"
        repository.putList(source, suggestion.assetIds.map { GridAsset(id = it) })
        return source
    }
}

@HiltViewModel
class AlbumViewModel @Inject constructor(
    private val repository: CollectionsRepository,
    private val assetActions: AssetActions,
    private val timelineRepository: TimelineRepository,
    private val usersDao: UsersDao,
    private val family: FamilyMemberProvider,
    private val urlProvider: UrlProvider,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<AlbumRoute>()
    val name: String = route.name
    val source = "album:${route.id}"
    val canDelete: Boolean = route.canDelete

    private val _delete = MutableStateFlow(AlbumDeleteUi())
    val delete: StateFlow<AlbumDeleteUi> = _delete.asStateFlow()

    private val _assets = MutableStateFlow<LoadState<List<GridAsset>>>(LoadState.Loading)
    val assets: StateFlow<LoadState<List<GridAsset>>> = _assets.asStateFlow()

    private val _selectedIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedIds: StateFlow<Set<String>> = _selectedIds.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _share = MutableStateFlow(AlbumShareUi(canManage = route.canDelete))
    val share: StateFlow<AlbumShareUi> = _share.asStateFlow()

    init {
        reload()
        viewModelScope.launch { repository.trashedAssets.collect { dropAssets(it) } }
    }

    fun reload() {
        _assets.value = LoadState.Loading
        _selectedIds.value = emptySet()
        viewModelScope.launch {
            _assets.value = load { repository.albumAssets(route.id).also { repository.putList(source, it) } }
        }
    }

    fun thumbnail(asset: GridAsset) = urlProvider.getThumbnail(asset.id, AssetType.REMOTE, asset.isVideo)

    fun toggleSelect(assetId: String) {
        _selectedIds.update { current ->
            if (assetId in current) current - assetId else current + assetId
        }
    }

    fun clearSelection() {
        _selectedIds.value = emptySet()
    }

    fun removeSelectedFromAlbum() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty() || _busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                repository.removeFromAlbum(route.id, ids)
                dropAssets(ids.toSet())
                _message.value = if (ids.size == 1) {
                    "Removed from album"
                } else {
                    "Removed ${ids.size} photos from album"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = describeError(e)
            } finally {
                _busy.value = false
            }
        }
    }

    fun trashSelected() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty() || _busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                assetActions.deleteRemote(ids)
                dropAssets(ids.toSet())
                runCatching { timelineRepository.refresh() }
                _message.value = if (ids.size == 1) {
                    "Moved to Immich trash"
                } else {
                    "Moved ${ids.size} photos to Immich trash"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = describeError(e)
            } finally {
                _busy.value = false
            }
        }
    }

    fun messageShown() {
        _message.value = null
    }

    private fun dropAssets(ids: Set<String>) {
        val loaded = _assets.value as? LoadState.Loaded ?: return
        val remaining = loaded.value.filterNot { it.id in ids }
        repository.putList(source, remaining)
        _assets.value = LoadState.Loaded(remaining)
        _selectedIds.update { it - ids }
    }

    fun deleteAlbum() {
        if (_delete.value.deleting) return
        _delete.value = AlbumDeleteUi(deleting = true)
        viewModelScope.launch {
            _delete.value = try {
                repository.deleteAlbum(route.id)
                AlbumDeleteUi(deleted = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AlbumDeleteUi(error = deleteError(e))
            }
        }
    }

    fun deleteErrorShown() = _delete.update { it.copy(error = null) }

    fun loadShareInfo() {
        _share.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val album = repository.album(route.id)
                val allUsers = usersDao.all().first()
                val links = if (album.canDelete(family.myId)) {
                    runCatching { repository.albumSharedLinks(route.id) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                _share.value = buildShareUi(album, allUsers, family.myId, links)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _share.update { it.copy(loading = false, error = describeError(e)) }
            }
        }
    }

    fun sharedLinkUrl(link: SharedLinkDto): String = urlProvider.sharedLinkUrl(link.key, link.slug)

    fun notifyMessage(text: String) {
        _message.value = text
    }

    fun createSharedLink(
        allowDownload: Boolean,
        allowUpload: Boolean,
        showMetadata: Boolean,
        expiry: ShareLinkExpiry,
        password: String,
    ) {
        if (_share.value.busy) return
        _share.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val created = repository.createAlbumSharedLink(
                    albumId = route.id,
                    allowDownload = allowDownload,
                    allowUpload = allowUpload,
                    showMetadata = showMetadata,
                    expiresAt = expiryIsoTimestamp(expiry.days),
                    password = password.trim().takeIf { it.isNotEmpty() },
                )
                _share.update { current ->
                    current.copy(
                        busy = false,
                        sharedLinks = listOf(created) + current.sharedLinks.filterNot { it.id == created.id },
                    )
                }
                _message.value = "Share link created"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _share.update { it.copy(busy = false, error = describeError(e)) }
            }
        }
    }

    fun deleteSharedLink(linkId: String) {
        if (_share.value.busy) return
        _share.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                repository.deleteSharedLink(route.id, linkId)
                _share.update { current ->
                    current.copy(
                        busy = false,
                        sharedLinks = current.sharedLinks.filterNot { it.id == linkId },
                    )
                }
                _message.value = "Share link deleted"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _share.update { it.copy(busy = false, error = describeError(e)) }
            }
        }
    }

    fun shareWith(userIds: List<String>, role: String) {
        if (userIds.isEmpty() || _share.value.busy) return
        _share.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = repository.shareAlbum(route.id, userIds.map { CreateAlbumUser(it, role) })
                val allUsers = usersDao.all().first()
                _share.value = buildShareUi(updated, allUsers, family.myId, _share.value.sharedLinks)
                _message.value = if (userIds.size == 1) "Shared album" else "Shared with ${userIds.size} people"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _share.update { it.copy(busy = false, error = describeError(e)) }
            }
        }
    }

    fun changeUserRole(userId: String, role: String) {
        if (_share.value.busy) return
        _share.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = repository.updateAlbumUserRole(route.id, userId, role)
                val allUsers = usersDao.all().first()
                _share.value = buildShareUi(updated, allUsers, family.myId, _share.value.sharedLinks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _share.update { it.copy(busy = false, error = describeError(e)) }
            }
        }
    }

    fun removeSharedUser(userId: String) {
        if (_share.value.busy) return
        _share.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val updated = repository.removeAlbumUser(route.id, userId)
                val allUsers = usersDao.all().first()
                _share.value = buildShareUi(updated, allUsers, family.myId, _share.value.sharedLinks)
                _message.value = "Removed from album"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _share.update { it.copy(busy = false, error = describeError(e)) }
            }
        }
    }
}

enum class ShareLinkExpiry(val label: String, val days: Long?) {
    Never("Never", null),
    OneDay("1 day", 1),
    SevenDays("7 days", 7),
    ThirtyDays("30 days", 30),
}

internal fun expiryIsoTimestamp(days: Long?, now: Instant = Instant.now()): String? =
    days?.let { now.plus(it, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString() }

/** Compact summary for one shared link card (e.g. "Download · Password · Expires 2026-12-06"). */
internal fun formatSharedLinkMeta(link: SharedLinkDto): String = buildList {
    if (link.allowDownload) add("Download")
    if (link.allowUpload) add("Upload")
    if (link.showMetadata) add("Metadata")
    if (link.hasPassword) add("Password")
    link.expiresAt?.takeIf { it.length >= 10 }?.let { add("Expires ${it.substring(0, 10)}") }
}.ifEmpty { listOf("View only") }.joinToString(" · ")

data class AlbumShareUi(
    val loading: Boolean = false,
    val busy: Boolean = false,
    val albumUsers: List<AlbumUserDto> = emptyList(),
    val availableUsers: List<UserEntity> = emptyList(),
    val sharedLinks: List<SharedLinkDto> = emptyList(),
    val canManage: Boolean = false,
    val error: String? = null,
)

internal fun buildShareUi(
    album: AlbumDto,
    allUsers: List<UserEntity>,
    myId: String,
    sharedLinks: List<SharedLinkDto> = emptyList(),
): AlbumShareUi {
    val existingIds = album.albumUsers.mapTo(HashSet()) { it.user.id }
    val sortedMembers = album.albumUsers.sortedWith(
        compareBy<AlbumUserDto> { !it.role.equals("owner", ignoreCase = true) }
            .thenBy { (it.user.name.ifBlank { it.user.email }).lowercase() },
    )
    val available = allUsers.filter { it.id !in existingIds && it.id != myId }
    return AlbumShareUi(
        loading = false,
        busy = false,
        albumUsers = sortedMembers,
        availableUsers = available,
        sharedLinks = sharedLinks,
        canManage = album.canDelete(myId),
    )
}

/** Deleting an album: in progress, refused (shown in the dialog) or done (the screen closes). */
data class AlbumDeleteUi(val deleting: Boolean = false, val error: String? = null, val deleted: Boolean = false)

fun deleteError(e: Exception): String = when {
    e is HttpException && e.code() == 403 -> "Only the album's owner can delete it"
    e is HttpException && e.code() == 404 -> "The album is already gone"
    else -> describeError(e)
}

data class SearchUi(
    val query: String = "",
    val results: List<GridAsset> = emptyList(),
    val isLoading: Boolean = false,
    val nextPage: Int? = null,
    val error: String? = null,
    val searched: Boolean = false,
    /** Named people in Immich, shown above the results; empty while loading or if it failed. */
    val people: List<SearchPerson> = emptyList(),
    /** Photos must have all of them; alone or with [query]. */
    val selectedPeople: Set<String> = emptySet(),
    /** Picked under "All people": at the end of the row, kept there while the screen is open. */
    val addedToRow: List<String> = emptyList(),
    /** Only photos or only videos; alone it lists them all, newest first (T-071). */
    val media: MediaFilter = MediaFilter.All,
    /** Immich tags available as quick filter chips (curated `ai/` + user tags, T-090). */
    val tags: List<SearchTag> = emptyList(),
    /** Photos must have all selected tags; alone or combined with query/people/media. */
    val selectedTags: Set<String> = emptySet(),
)

/** "Ola", "Ola and Kuba", "Ola, Kuba and Staś" (the people picked, in Immich's order). */
fun SearchUi.selectedNames(): String {
    val names = people.filter { it.id in selectedPeople }.map { it.name }
    return if (names.size <= 1) names.joinToString() else names.dropLast(1).joinToString() + " and " + names.last()
}

/** Shown when nothing matched: what was searched for, in words. */
fun SearchUi.nothingFound(): String {
    val noun = if (media == MediaFilter.Videos) "videos" else "photos"
    val among = when (media) {
        MediaFilter.All -> ""
        MediaFilter.Photos -> " in photos"
        MediaFilter.Videos -> " in videos"
    }
    return when {
        query.isEmpty() && selectedPeople.isEmpty() -> "No $noun"
        selectedPeople.isEmpty() -> "Nothing found for \"$query\"$among"
        query.isEmpty() && selectedPeople.size == 1 -> "No $noun of ${selectedNames()}"
        query.isEmpty() -> "No $noun of ${selectedNames()} together"
        else -> "Nothing found for \"$query\" with ${selectedNames()}$among"
    }
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: CollectionsRepository,
    private val urlProvider: UrlProvider,
    savedStateHandle: androidx.lifecycle.SavedStateHandle,
) : ViewModel() {
    /** Opened from a tag in a photo's Details (T-100): `Screen.Search(tagId, tagLabel)` in `:app`. */
    private val startTag: SearchTag? = savedStateHandle.get<String>("tagId")?.takeIf { it.isNotBlank() }?.let { id ->
        val label = savedStateHandle.get<String>("tagLabel").orEmpty().ifBlank { "Tag" }
        SearchTag(id, label, label)
    }

    private val _state = MutableStateFlow(SearchUi())
    val state: StateFlow<SearchUi> = _state.asStateFlow()
    private var job: Job? = null

    val source: String get() = _state.value.let {
        val people = it.selectedPeople.sorted().joinToString(",")
        val tags = it.selectedTags.sorted().joinToString(",")
        "search:${it.query}:$people:$tags:${it.media}"
    }

    init {
        viewModelScope.launch {
            // Without people the row is just not shown; text search still works.
            val people = try {
                repository.people()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            _state.update { it.copy(people = people) }
        }
        viewModelScope.launch {
            val tags = try {
                repository.tags()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            // A tag Search doesn't list as a chip (e.g. "Blurry") still shows, so it can be dropped.
            val all = if (startTag != null && tags.none { it.id == startTag.id }) listOf(startTag) + tags else tags
            _state.update { it.copy(tags = all) }
        }
    }

    init {
        startTag?.let { toggleTag(it.id, "") }
        viewModelScope.launch {
            repository.trashedAssets.collect { ids ->
                _state.update { s -> s.copy(results = s.results.filterNot { it.id in ids }) }
            }
        }
    }

    fun search(query: String) {
        val s = _state.value
        job?.cancel()
        if (query.isBlank() && s.selectedPeople.isEmpty() && s.selectedTags.isEmpty() && s.media == MediaFilter.All) {
            _state.value = SearchUi(people = s.people, addedToRow = s.addedToRow, tags = s.tags)
            return
        }
        _state.value = SearchUi(
            query = query.trim(),
            isLoading = true,
            searched = true,
            people = s.people,
            selectedPeople = s.selectedPeople,
            addedToRow = s.addedToRow,
            media = s.media,
            tags = s.tags,
            selectedTags = s.selectedTags,
        )
        fetch(page = 1)
    }

    /** All, photos or videos; searches again with the text in the field. */
    fun setMedia(media: MediaFilter, query: String) {
        if (media == _state.value.media) return
        _state.update { it.copy(media = media) }
        search(query)
    }

    /** Picks or drops a person and searches again with the text in the field. */
    fun togglePerson(id: String, query: String) {
        _state.update { s ->
            if (id in s.selectedPeople) {
                s.copy(selectedPeople = s.selectedPeople - id)
            } else {
                s.copy(selectedPeople = s.selectedPeople + id, addedToRow = addedToRow(s.people, s.addedToRow, id))
            }
        }
        search(query)
    }

    /** Picks or drops a tag chip and searches again with the text in the field (T-090). */
    fun toggleTag(id: String, query: String) {
        _state.update { s ->
            val next = if (id in s.selectedTags) s.selectedTags - id else s.selectedTags + id
            s.copy(selectedTags = next)
        }
        search(query)
    }

    /** Called when the user scrolls near the end. */
    fun loadMore() {
        val s = _state.value
        if (s.isLoading || s.nextPage == null) return
        _state.update { it.copy(isLoading = true) }
        fetch(page = s.nextPage)
    }

    private fun fetch(page: Int) {
        val query = _state.value.query
        val people = _state.value.selectedPeople
        val media = _state.value.media
        val tags = _state.value.selectedTags
        val source = source
        job = viewModelScope.launch {
            try {
                val result = repository.search(query, page, people, media, tags)
                _state.update {
                    val all = (if (page == 1) emptyList() else it.results) + result.assets
                    repository.putList(source, all)
                    it.copy(results = all, nextPage = result.nextPage, isLoading = false, error = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(isLoading = false, error = describeError(e)) }
            }
        }
    }

    fun personThumbnail(id: String) = urlProvider.personThumbnail(id)

    fun thumbnail(asset: GridAsset) = urlProvider.getThumbnail(asset.id, AssetType.REMOTE, asset.isVideo)
}
