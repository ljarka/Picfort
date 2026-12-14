package com.github.ljarka.picfort.collections

import com.github.ljarka.picfort.ui.timeline.TimelineBucketsService
import com.github.ljarka.picfort.ui.timeline.parseImmichDuration
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import retrofit2.HttpException
import retrofit2.Retrofit

/** An Immich asset in an album or search result. */
data class GridAsset(val id: String, val isVideo: Boolean = false, val durationMs: Long? = null)

data class SearchPage(val assets: List<GridAsset>, val nextPage: Int?)

/** Up to 5000 face groups; a library with more has them named mostly in the first ones anyway. */
private const val MAX_PEOPLE_PAGES = 10

/** A named person (face group) in Immich, for searching by people. */
data class SearchPerson(val id: String, val name: String)

/** A person shown in the People browse screen (T-008): visible (not hidden), including unnamed. */
data class BrowseablePerson(val id: String, val name: String, val thumbnailPath: String, val assetCount: Int)

@Singleton
class CollectionsRepository @Inject constructor(
    private val service: Provider<CollectionsService>,
    private val buckets: Provider<TimelineBucketsService>,
) {
    /** Lists the viewer pages through, keyed by source ("album:<id>", "search:<query>"). */
    private val lists = ConcurrentHashMap<String, List<GridAsset>>()

    fun list(source: String): List<GridAsset> = lists[source].orEmpty()

    fun putList(source: String, assets: List<GridAsset>) {
        lists[source] = assets
    }

    private val _trashedAssets = MutableSharedFlow<Set<String>>(extraBufferCapacity = 8)

    /** Assets moved to the trash from the full-screen viewer; open lists (album, search, Clean up) drop them. */
    val trashedAssets: SharedFlow<Set<String>> = _trashedAssets.asSharedFlow()

    /** Removes [ids] from every viewer list and tells the screens behind the viewer. */
    fun forgetTrashed(ids: Set<String>) {
        if (ids.isEmpty()) return
        lists.replaceAll { _, assets -> assets.filterNot { it.id in ids } }
        _trashedAssets.tryEmit(ids)
    }

    private val _deletedAlbums = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** Ids of albums deleted in the app; the albums list drops them without a reload. */
    val deletedAlbums: SharedFlow<String> = _deletedAlbums.asSharedFlow()

    private val _updatedAlbums = MutableSharedFlow<AlbumDto>(extraBufferCapacity = 8)

    /** Albums whose sharing/metadata changed; the albums list updates them without a reload. */
    val updatedAlbums: SharedFlow<AlbumDto> = _updatedAlbums.asSharedFlow()

    suspend fun albums(): List<AlbumDto> = service.get().albums().sortedBy { it.albumName.lowercase() }

    suspend fun album(albumId: String): AlbumDto = service.get().album(albumId)

    /** Shares [albumId] with [users] (Immich user id + role) and notifies the albums list. */
    suspend fun shareAlbum(albumId: String, users: List<CreateAlbumUser>): AlbumDto {
        val updated = service.get().shareAlbum(albumId, ShareAlbumUsersRequest(users))
        _updatedAlbums.emit(updated)
        return updated
    }

    /** Changes a shared user's role ("editor" or "viewer") and returns the refreshed album. */
    suspend fun updateAlbumUserRole(albumId: String, userId: String, role: String): AlbumDto {
        val response = service.get().updateAlbumUser(albumId, userId, UpdateAlbumUserRequest(role))
        if (!response.isSuccessful) throw HttpException(response)
        val updated = service.get().album(albumId)
        _updatedAlbums.emit(updated)
        return updated
    }

    /** Removes a user from a shared album and returns the refreshed album. */
    suspend fun removeAlbumUser(albumId: String, userId: String): AlbumDto {
        val response = service.get().removeAlbumUser(albumId, userId)
        if (!response.isSuccessful) throw HttpException(response)
        val updated = service.get().album(albumId)
        _updatedAlbums.emit(updated)
        return updated
    }

    /** Public shared links attached to [albumId]. */
    suspend fun albumSharedLinks(albumId: String): List<SharedLinkDto> = service.get().sharedLinks(albumId)

    /** Creates a public shared link for [albumId] and notifies the albums list so its shared badge updates. */
    suspend fun createAlbumSharedLink(
        albumId: String,
        allowDownload: Boolean,
        allowUpload: Boolean,
        showMetadata: Boolean,
        expiresAt: String?,
        password: String?,
    ): SharedLinkDto {
        val created = service.get().createSharedLink(
            CreateSharedLinkRequest(
                type = "ALBUM",
                albumId = albumId,
                allowDownload = allowDownload,
                allowUpload = allowUpload,
                showMetadata = showMetadata,
                expiresAt = expiresAt,
                password = password?.takeIf { it.isNotEmpty() },
            ),
        )
        runCatching { service.get().album(albumId) }.getOrNull()?.let { _updatedAlbums.emit(it) }
        return created
    }

    /** Deletes (revokes) a public shared link and notifies the albums list. */
    suspend fun deleteSharedLink(albumId: String, linkId: String) {
        val response = service.get().deleteSharedLink(linkId)
        if (!response.isSuccessful) throw HttpException(response)
        runCatching { service.get().album(albumId) }.getOrNull()?.let { _updatedAlbums.emit(it) }
    }

    /**
     * Album contents, newest first. Uses the timeline bucket API with albumId,
     * which works on every Immich version (album responses stopped including
     * assets in v3).
     */
    suspend fun albumAssets(albumId: String): List<GridAsset> = coroutineScope {
        val api = buckets.get()
        val months = api.getTimeBuckets(albumId = albumId, visibility = null, withPartners = false)
        val limit = Semaphore(4)
        months.map { month ->
            async {
                limit.withPermit {
                    val b = api.getBucket(
                        timeBucket = month.timeBucket,
                        albumId = albumId,
                        visibility = null,
                        withPartners = false,
                    )
                    b.id.mapIndexed { i, id ->
                        GridAsset(
                            id = id,
                            isVideo = b.isImage.getOrNull(i) == false,
                            durationMs = parseSearchDuration(b.duration.getOrNull(i)),
                        )
                    }
                }
            }
        }.awaitAll().flatten()
    }

    /**
     * Search: by text (CLIP), with the [personIds] and [tagIds] in it (all of them), or only by
     * people/tags/[media] type, newest first. At least one of them must be given.
     */
    suspend fun search(
        query: String,
        page: Int,
        personIds: Set<String> = emptySet(),
        media: MediaFilter = MediaFilter.All,
        tagIds: Set<String> = emptySet(),
    ): SearchPage {
        val text = query.trim()
        val tags = tagIds.toList().ifEmpty { null }
        val response = if (text.isEmpty()) {
            service.get().metadataSearch(
                MetadataSearchRequest(
                    personIds.toList(),
                    page = page,
                    size = 100,
                    order = "desc",
                    type = media.immichType,
                    tagIds = tags,
                ),
            )
        } else {
            service.get().smartSearch(
                SmartSearchRequest(
                    text,
                    page,
                    personIds = personIds.toList().ifEmpty { null },
                    tagIds = tags,
                    type = media.immichType,
                ),
            )
        }.assets
        return SearchPage(
            assets = response.items.map { item ->
                GridAsset(item.id, isVideo = item.type == "VIDEO", durationMs = parseSearchDuration(item.duration))
            },
            nextPage = response.nextPage?.toIntOrNull(),
        )
    }

    /** A new Immich API key for the Picfort photo AI (T-104); `secret` is shown only now. */
    suspend fun createPhotoAiKey(): ApiKeyCreated =
        service.get().createApiKey(ApiKeyCreateRequest(PHOTO_AI_KEY_NAME, PHOTO_AI_KEY_PERMISSIONS))

    /** Deletes an Immich API key; a key already gone counts as deleted (T-104). */
    suspend fun deleteApiKey(id: String) {
        val response = service.get().deleteApiKey(id)
        if (!response.isSuccessful && response.code() != 404) throw HttpException(response)
    }

    /** Immich memories showing now (T-096). */
    suspend fun memories(): List<com.github.ljarka.picfort.memories.MemoryDto> = service.get().memories()

    /** Immich tags formatted for Search chips (curated `ai/` tags first, then user tags, T-090). */
    suspend fun tags(): List<SearchTag> = formatSearchTags(service.get().tags())

    /** Every Immich tag, sorted by value, for managing/deleting unwanted tags in Settings (T-092). */
    suspend fun allTags(): List<TagDto> = service.get().tags().sortedBy { it.value.lowercase() }

    /** Deletes a tag from Immich (photos stay); throws [HttpException] on error (T-092). */
    suspend fun deleteTag(tagId: String) {
        val response = service.get().deleteTag(tagId)
        if (!response.isSuccessful) throw HttpException(response)
    }

    /** All visible (non-hidden) people for the People browse screen (T-008). */
    suspend fun browseablePeople(): List<BrowseablePerson> {
        val all = ArrayList<PersonDto>()
        var page = 1
        do {
            val response = service.get().people(page)
            all += response.people
            page++
        } while (response.hasNextPage && page <= MAX_PEOPLE_PAGES)
        return all.filter { !it.isHidden }
            .map { BrowseablePerson(it.id, it.name.trim(), it.thumbnailPath, it.assetCount) }
    }

    /** Full detail for one person, including the auto-created albumId (T-008). */
    suspend fun personDetail(personId: String): PersonDetailDto = service.get().person(personId)

    /** Named, visible people in my Immich library, in Immich's order (most photos first). */
    suspend fun people(): List<SearchPerson> {
        val all = ArrayList<PersonDto>()
        var page = 1
        do {
            val response = service.get().people(page)
            all += response.people
            page++
        } while (response.hasNextPage && page <= MAX_PEOPLE_PAGES)
        return all.filter { !it.isHidden && it.name.isNotBlank() }.map { SearchPerson(it.id, it.name.trim()) }
    }

    /** Photos of one person in my Immich library, newest first (T-052). */
    suspend fun personAssets(personId: String, page: Int): SearchPage {
        val response = service.get()
            .metadataSearch(MetadataSearchRequest(listOf(personId), page = page, size = 100, order = "desc")).assets
        return SearchPage(
            assets = response.items.map { item ->
                GridAsset(item.id, isVideo = item.type == "VIDEO", durationMs = parseSearchDuration(item.duration))
            },
            nextPage = response.nextPage?.toIntOrNull(),
        )
    }

    suspend fun createAlbum(name: String, assetIds: List<String>): AlbumDto =
        service.get().createAlbum(CreateAlbumRequest(name.trim(), assetIds))

    /** Deletes the album (not its photos); throws [HttpException] when refused (403: not the owner). */
    suspend fun deleteAlbum(albumId: String) {
        val response = service.get().deleteAlbum(albumId)
        if (!response.isSuccessful) throw HttpException(response)
        lists.remove("album:$albumId")
        _deletedAlbums.emit(albumId)
    }

    /** Returns how many were added (already-present ones count as not added). */
    suspend fun addToAlbum(albumId: String, assetIds: List<String>): Int =
        service.get().addToAlbum(albumId, BulkIdsRequest(assetIds)).count { it.success }

    /** Removes [assetIds] from the album (photos stay in Immich). Returns how many were removed. */
    suspend fun removeFromAlbum(albumId: String, assetIds: List<String>): Int =
        service.get().removeFromAlbum(albumId, BulkIdsRequest(assetIds)).count { it.success }
}

/** Search and album buckets: "0:00:12.500000" (Immich < 3) or 12500 (milliseconds, Immich 3+). */
fun parseSearchDuration(value: JsonElement?): Long? = (value as? JsonPrimitive)?.let { p ->
    if (p.isString) parseImmichDuration(p.content) else p.longOrNull?.takeIf { it > 0 }
}

/** A tag chip shown in Search (T-090). */
data class SearchTag(val id: String, val label: String, val value: String)

internal val CURATED_AI_TAG_LABELS = linkedMapOf(
    "ai/best/frame-worthy" to "Best",
    "ai/type/nature" to "Nature",
    "ai/type/kids-art" to "Kids' art",
    "ai/type/receipt" to "Receipts",
    "ai/type/document" to "Documents",
    "ai/type/screenshot" to "Screenshots",
    "ai/type/meme" to "Memes",
    "ai/privacy/sensitive" to "Sensitive",
)

/** AI clean-up tags, shown by name on a photo's details (T-097); left out of Search chips. */
private val CLEANUP_TAG_LABELS = mapOf(
    "ai/cleanup/low-quality" to "Low quality",
    "ai/cleanup/blurry" to "Blurry",
    "ai/cleanup/accidental" to "Accidental",
    "ai/cleanup/closed-eyes" to "Closed eyes",
)

/** Name of the Immich API key the app creates for the photo AI (T-104); shown in Immich's settings. */
const val PHOTO_AI_KEY_NAME = "Picfort photo AI"

/**
 * Exactly what the server's AI workers use: search, previews and video playback, library size, tags,
 * whose key it is, filling empty video descriptions (video AI, T-122/T-123) and the people whose
 * faces are matched in videos (T-131, T-141). Keys made before a permission was added here are
 * renewed from Settings (T-141).
 */
val PHOTO_AI_KEY_PERMISSIONS = listOf(
    "asset.read",
    "asset.view",
    "asset.update",
    "asset.statistics",
    "tag.read",
    "tag.create",
    "tag.asset",
    "user.read",
    "person.read",
)

/** A tag on a photo's details (T-097): tapping it searches by [id] (T-100). */
data class DetailTag(val id: String, val label: String)

/** Friendly label of one tag value: Picfort's `ai/` names, else the value itself (T-097). */
fun tagLabel(value: String): String {
    val v = value.trim()
    val lower = v.lowercase()
    if (!lower.startsWith("ai/")) return v
    return CURATED_AI_TAG_LABELS[lower] ?: CLEANUP_TAG_LABELS[lower]
        ?: v.substringAfterLast('/').replace('-', ' ').replaceFirstChar { it.uppercase() }
}

/**
 * A photo's tags for its details (T-097): Picfort's `ai/` tags by their friendly names first, in
 * the Search order, then the rest by name (the full value for nested user tags); no duplicates.
 * [tags] are (id, value) pairs.
 */
fun detailTags(tags: List<Pair<String, String>>): List<DetailTag> {
    val curatedOrder = CURATED_AI_TAG_LABELS.keys.toList()
    val distinct = tags.map { (id, v) -> id to v.trim() }.filter { it.second.isNotEmpty() }
        .distinctBy { it.second.lowercase() }
    val (ai, user) = distinct.partition { it.second.lowercase().startsWith("ai/") }
    val aiSorted = ai.sortedBy { (_, v) ->
        curatedOrder.indexOf(v.lowercase()).let { if (it < 0) Int.MAX_VALUE else it }
    }
    return (aiSorted + user.sortedBy { it.second.lowercase() })
        .map { (id, v) -> DetailTag(id, tagLabel(v)) }
        .distinctBy { it.label }
}

/** Orders curated `ai/` tags first (skipping cleanup tags), followed by user tags. */
internal fun formatSearchTags(raw: List<TagDto>): List<SearchTag> {
    val byValue = raw.associateBy { it.value.lowercase() }
    val curated = CURATED_AI_TAG_LABELS.mapNotNull { (value, label) ->
        byValue[value]?.let { SearchTag(it.id, label, it.value) }
    }
    val userTags = raw
        .filter { !it.value.lowercase().startsWith("ai/") && it.value.lowercase() != "ai" }
        .filter { (it.name.ifBlank { it.value }).isNotBlank() }
        .sortedBy { it.name.ifBlank { it.value }.lowercase() }
        .map { SearchTag(it.id, it.name.ifBlank { it.value }.trim(), it.value) }
    return curated + userTags
}

@Module
@InstallIn(SingletonComponent::class)
class CollectionsModule {
    @Provides
    fun collectionsService(retrofit: Retrofit): CollectionsService = retrofit.create(CollectionsService::class.java)
}
