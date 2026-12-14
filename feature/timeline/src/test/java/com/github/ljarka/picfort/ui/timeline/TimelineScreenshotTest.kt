package com.github.ljarka.picfort.ui.timeline

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.github.ljarka.picfort.assets.AssetInfo
import com.github.ljarka.picfort.assets.ExifInfo
import com.github.ljarka.picfort.assets.PersonInfo
import com.github.ljarka.picfort.assets.toDetails
import com.github.ljarka.picfort.cleanup.AlbumSuggestionDto
import com.github.ljarka.picfort.cleanup.CleanupCandidateDto
import com.github.ljarka.picfort.cleanup.CleanupContent
import com.github.ljarka.picfort.cleanup.CleanupFilter
import com.github.ljarka.picfort.cleanup.CleanupUi
import com.github.ljarka.picfort.cleanup.SimilarGroupDto
import com.github.ljarka.picfort.collections.AlbumContent
import com.github.ljarka.picfort.collections.AlbumDeleteUi
import com.github.ljarka.picfort.collections.AlbumDto
import com.github.ljarka.picfort.collections.AlbumShareSheetContent
import com.github.ljarka.picfort.collections.AlbumShareUi
import com.github.ljarka.picfort.collections.AlbumUserDto
import com.github.ljarka.picfort.collections.AlbumUserRef
import com.github.ljarka.picfort.collections.AlbumsContent
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.collections.LoadState
import com.github.ljarka.picfort.collections.MediaFilter
import com.github.ljarka.picfort.collections.PeoplePickerContent
import com.github.ljarka.picfort.collections.SearchContent
import com.github.ljarka.picfort.collections.SearchPerson
import com.github.ljarka.picfort.collections.SearchUi
import com.github.ljarka.picfort.core.database.AssetType
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.avatar.avatarColor
import com.github.ljarka.picfort.core.ui.theme.PicfortTheme
import com.github.ljarka.picfort.locked.LockedFolderContent
import com.github.ljarka.picfort.locked.LockedFolderMode
import com.github.ljarka.picfort.locked.LockedFolderPinDialog
import com.github.ljarka.picfort.locked.LockedFolderUi
import com.github.ljarka.picfort.trash.TrashContent
import com.github.ljarka.picfort.trash.TrashUi
import com.github.ljarka.picfort.ui.image.AssetDetailsList
import com.github.ljarka.picfort.ui.image.DetailsState
import com.github.ljarka.picfort.ui.people.PeopleFilterRow
import com.github.ljarka.picfort.ui.people.PeopleFilterUi
import com.github.ljarka.picfort.ui.people.PersonPhotosContent
import com.github.ljarka.picfort.ui.timeline.layout.TimelineLayout
import com.github.ljarka.picfort.ui.timeline.layout.Viewport
import com.github.ljarka.picfort.ui.timeline.layout.layoutTimeline
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test

/** Lives in the timeline package because TimeLineContent is internal. */
class TimelineScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 0.1)

    private class FakeGrid(selected: Set<String> = emptySet()) : TimelineGridModel {
        override val selectedAssets: StateFlow<Set<String>> = MutableStateFlow(selected)
        override fun selectAsset(asset: TimelineAsset, month: Long) = Unit
        override fun deselectAsset(assetId: String) = Unit
        override fun refresh() = Unit
        override fun setViewport(viewport: Viewport) = Unit
    }

    /** A month with a realistic mix of shapes: portrait, landscape, square, a panorama, videos, phone-only. */
    private fun month(key: Long, start: Int, seed: Int, count: Int): TimelineMonth {
        val ratios = listOf(4f / 3, 3f / 4, 3f / 4, 16f / 9, 1f, 3f / 4, 3f, 3f / 4, 4f / 3, 4f / 3, 9f / 16, 3f / 4)
        return TimelineMonth(
            key,
            start,
            List(count) { i ->
                val n = seed + i
                TimelineAsset(
                    id = "photo-$n",
                    type = if (n % 5 == 2) AssetType.LOCAL else AssetType.REMOTE,
                    dateTaken = key,
                    ratio = ratios[n % ratios.size],
                    isVideo = n % 6 == 4,
                    durationMs = if (n % 6 == 4) 8_000L + n * 3_000 else null,
                    isPartner = n % 5 == 3,
                )
            },
        )
    }

    /** Pixel 6: 1080 px wide at 2.625 px/dp, with the list's 4 dp margins and gaps. */
    private fun layoutOf(vararg months: TimelineMonth): TimelineLayout {
        val spacing = 4 * 2.625f
        return layoutTimeline(
            TimelineIndex(months.toList()),
            Viewport(width = 1080f - 2 * spacing, height = 2400f, spacing = spacing),
            titleOf = { mapOf(3L to "July, 2025", 2L to "June, 2025", 1L to "May, 2025")[it].orEmpty() },
            urlOf = { it.id },
            shortTitleOf = { mapOf(3L to "07, 2025", 2L to "06, 2025", 1L to "05, 2025")[it].orEmpty() },
        )
    }

    @OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
    private fun snapshot(
        state: TimelineState,
        syncLines: Int? = null,
        account: TimelineAccount? = null,
        header: (@Composable () -> Unit)? = null,
        overlay: @Composable BoxScope.() -> Unit = {},
        /** T-107: the blurred Best photo of the top month behind the timeline. */
        backdrop: Boolean = false,
    ) {
        val backdropUrl = if (backdrop) state.layout?.backdropUrlAt(0) else null
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                WithSamplePhotos {
                    SharedTransitionLayout {
                        AnimatedVisibility(visible = true) {
                            val hazeState = rememberHazeState()
                            Box(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxSize().hazeSource(state = hazeState)) {
                                    com.github.ljarka.picfort.core.ui.component.PhotoBackdrop(backdropUrl)
                                    Scaffold(
                                        containerColor = if (backdropUrl != null) {
                                            androidx.compose.ui.graphics.Color.Transparent
                                        } else {
                                            MaterialTheme.colorScheme.background
                                        },
                                        topBar = {
                                            TimelineAppBar(
                                                transparent = backdropUrl != null,
                                                scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(),
                                                onSettingsClick = {},
                                                onSearchClick = {},
                                                onAlbumsClick = {},
                                            )
                                        },
                                    ) { padding ->
                                        TimeLineContent(
                                            viewModel = FakeGrid(),
                                            state = state,
                                            listState = rememberLazyListState(),
                                            onImageClick = { _, _, _ -> },
                                            onExpandMenuRequest = {},
                                            onCollapseMenuRequest = {},
                                            sharedTransitionScope = this@SharedTransitionLayout,
                                            animatedVisibilityScope = this@AnimatedVisibility,
                                            modifier = Modifier.padding(padding),
                                            account = account,
                                            syncLines = syncLines,
                                            header = header,
                                        )
                                    }
                                }
                                FastScroll(state, withHeader = header != null, hazeState = hazeState)
                                overlay()
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun FastScroll(state: TimelineState, withHeader: Boolean = false, hazeState: HazeState? = null) {
        val months = state.layout?.months.orEmpty()
        if (months.isNotEmpty()) {
            FastScrollComponent(
                months = months,
                listState = rememberLazyListState(),
                firstRowIndex = if (withHeader) 1 else 0,
                extraTop = if (withHeader) 104.dp else 0.dp,
                hazeState = hazeState,
            )
        }
    }

    private fun snap(content: @Composable () -> Unit) {
        paparazzi.snapshot {
            PicfortTheme(dynamicColor = false) {
                WithSamplePhotos(content)
            }
        }
    }

    private val photos = (1..30).map { i ->
        GridAsset(id = "asset-$i", isVideo = i % 7 == 3, durationMs = if (i % 7 == 3) 15_000L * i else null)
    }

    @Test
    fun album() = snap {
        AlbumContent(name = "Summer in Kraków", assets = LoadState.Loaded(photos), thumbnail = { it.id })
    }

    @Test
    fun album_delete() = snap {
        AlbumContent(
            name = "Summer in Kraków",
            assets = LoadState.Loaded(photos),
            thumbnail = { it.id },
            canDelete = true,
            confirmingDelete = true,
            delete = AlbumDeleteUi(error = "Only the album's owner can delete it"),
        )
    }

    @Test
    fun album_delete_photos() = snap {
        AlbumContent(
            name = "Summer in Kraków",
            assets = LoadState.Loaded(photos),
            thumbnail = { it.id },
            selectedIds = setOf("asset-1", "asset-4"),
            confirmingPhotoDelete = true,
        )
    }

    @Test
    fun albums() = snap {
        val albums = listOf(
            "Summer in Kraków" to 214,
            "Family" to 1_032,
            "Hiking" to 87,
            "Frame favourites" to 46,
            "Winter 2024" to 158,
            "Garden" to 23,
        ).mapIndexed { i, (name, count) ->
            AlbumDto("album-$i", name, "cover-$i", count, shared = i == 1 || i == 3)
        }
        AlbumsContent(albums = LoadState.Loaded(albums), thumbnail = { it.albumThumbnailAssetId })
    }

    @Test
    fun album_share() = snap {
        AlbumShareSheetContent(
            albumName = "Summer in Kraków",
            share = AlbumShareUi(
                albumUsers = listOf(
                    AlbumUserDto(AlbumUserRef("u1", name = "Łukasz", email = "lukasz@example.com"), "owner"),
                    AlbumUserDto(AlbumUserRef("u2", name = "Anna", email = "anna@example.com"), "editor"),
                ),
                availableUsers = listOf(
                    com.github.ljarka.picfort.core.database.UserEntity(
                        id = "u3",
                        name = "Marek",
                        email = "marek@example.com",
                        avatarColor = null,
                        hasProfileImage = false,
                        profileChangedAt = null,
                    ),
                ),
                sharedLinks = listOf(
                    com.github.ljarka.picfort.collections.SharedLinkDto(
                        id = "link-1",
                        key = "AbCdEf123456",
                        allowDownload = true,
                        allowUpload = false,
                        showMetadata = true,
                        expiresAt = "2026-12-06T12:00:00Z",
                    ),
                ),
                canManage = true,
            ),
            onShareWith = { _, _ -> },
            onChangeUserRole = { _, _ -> },
            onRemoveUser = {},
        )
    }

    @Test
    fun suggested_album_preview() = snap {
        val suggestion = AlbumSuggestionDto(
            clusterKey = "2026-02-14..2026-02-16|zakopane",
            title = "Winter in Zakopane",
            subtitle = "18 photos · Feb 14–16",
            coverAssetId = "asset-1",
            assetIds = (1..18).map { "asset-$it" },
        )
        AlbumsContent(
            albums = LoadState.Loaded(emptyList()),
            thumbnail = { null },
            suggestions = listOf(suggestion),
            suggestionThumbnail = { it },
            initialPreviewKey = suggestion.clusterKey,
        )
    }

    @Test
    fun cleanup_similar() = snap {
        val g1 = SimilarGroupDto(
            groupKey = "g1",
            assetIds = listOf("asset-1", "asset-2", "asset-3"),
            bestAssetId = "asset-2",
            reason = "Sharpest focus, everyone smiling with eyes open",
            takenAt = "2026-05-01T10:00:09Z",
        )
        val g2 = SimilarGroupDto(
            groupKey = "g2",
            assetIds = listOf("asset-4", "asset-5"),
            bestAssetId = "asset-4",
            reason = "Better framing and brighter lighting",
            takenAt = "2026-04-28T16:12:04Z",
        )
        CleanupContent(
            state = CleanupUi(
                filter = CleanupFilter.Similar,
                similarGroups = listOf(g1, g2),
                keepByGroup = mapOf("g1" to setOf("asset-2"), "g2" to setOf("asset-4")),
                loading = false,
            ),
            thumbnail = { it },
            onBack = {},
            onFilter = {},
            onRefresh = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onKeep = {},
            onTrashOne = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    @Test
    fun cleanupSensitive() = snap {
        CleanupContent(
            state = CleanupUi(
                filter = CleanupFilter.Sensitive,
                items = listOf(
                    CleanupCandidateDto(
                        assetId = "asset-1",
                        scene = "ID card on a kitchen table",
                        category = "document",
                        quality = 4,
                        isSensitive = true,
                    ),
                    CleanupCandidateDto(
                        assetId = "asset-2",
                        scene = "Bank card, front",
                        category = "photo",
                        quality = 3,
                        isSensitive = true,
                    ),
                ),
                loading = false,
            ),
            thumbnail = { it },
            onBack = {},
            onFilter = {},
            onRefresh = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onKeep = {},
            onTrashOne = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    @Test
    fun cleanupLargeFiles() = snap {
        CleanupContent(
            state = CleanupUi(
                filter = CleanupFilter.LargeFiles,
                items = listOf(
                    CleanupCandidateDto(
                        assetId = "asset-1",
                        scene = "VID_20261114_153000.mp4",
                        category = "large_file",
                        quality = 0,
                        cleanupReason = "Large file · 248.5 MB",
                        fileSizeBytes = 260_571_136L,
                        isVideo = true,
                    ),
                    CleanupCandidateDto(
                        assetId = "asset-2",
                        scene = "PANO_20260718_112000.dng",
                        category = "large_file",
                        quality = 0,
                        cleanupReason = "Large file · 42.1 MB",
                        fileSizeBytes = 44_145_050L,
                    ),
                ),
                loading = false,
            ),
            thumbnail = { it },
            onBack = {},
            onFilter = {},
            onRefresh = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onKeep = {},
            onTrashOne = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    @Test
    fun cleanupCorrupted() = snap {
        CleanupContent(
            state = CleanupUi(
                filter = CleanupFilter.LowQuality,
                items = listOf(
                    CleanupCandidateDto(
                        assetId = "asset-1",
                        scene = "Corrupted video",
                        category = "corrupted",
                        quality = 0,
                        cleanupReason = "Corrupted or unreadable video",
                        isVideo = true,
                    ),
                    CleanupCandidateDto(
                        assetId = "asset-2",
                        scene = "Corrupted photo",
                        category = "corrupted",
                        quality = 0,
                        cleanupReason = "Corrupted or unreadable photo",
                    ),
                ),
                loading = false,
            ),
            thumbnail = { it },
            onBack = {},
            onFilter = {},
            onRefresh = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onKeep = {},
            onTrashOne = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    @Test
    fun lockedFolderSetupPin() = snap {
        LockedFolderContent(
            state = LockedFolderUi(mode = LockedFolderMode.SetupPin),
            thumbnail = { it.id },
            onBack = {},
            onUnlock = {},
            onLock = {},
            onRefresh = {},
            onLoadMore = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onUnlockSelected = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    @Test
    fun lockedFolderPinPrompt() = snap {
        LockedFolderContent(
            state = LockedFolderUi(mode = LockedFolderMode.EnterPin),
            thumbnail = { it.id },
            onBack = {},
            onUnlock = {},
            onLock = {},
            onRefresh = {},
            onLoadMore = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onUnlockSelected = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    @Test
    fun lockedFolderUnlocked() = snap {
        LockedFolderContent(
            state = LockedFolderUi(
                mode = LockedFolderMode.Unlocked,
                items = photos.take(6),
                loading = false,
            ),
            thumbnail = { it.id },
            onBack = {},
            onUnlock = {},
            onLock = {},
            onRefresh = {},
            onLoadMore = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onUnlockSelected = {},
            onTrashSelected = {},
            onMessageShown = {},
        )
    }

    /** T-144: the PIN prompt shared by the viewer's padlock and the timeline's "Lock" action. */
    @Test
    fun lockedFolderPinDialog() = snap {
        LockedFolderPinDialog(setupRequired = false, onConfirm = {}, onDismiss = {})
    }

    @Test
    fun timelineSelectionMenu() = snap {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            TimelineMenuContent(
                selectedCount = 2,
                isBusy = false,
                canSendToFrame = true,
                canLock = true,
                onShare = {},
                onDownload = {},
                onSendToFrame = {},
                onAddToAlbum = {},
                onLock = {},
                onDelete = {},
            )
        }
    }

    @Test
    fun trash() = snap {
        TrashContent(
            state = TrashUi(
                items = photos.take(12),
                selectedIds = setOf("asset-2", "asset-5"),
                loading = false,
            ),
            thumbnail = { it.id },
            onBack = {},
            onRefresh = {},
            onLoadMore = {},
            onOpenAsset = { _, _ -> },
            onToggleSelect = {},
            onClearSelection = {},
            onRestoreSelected = {},
            onDeleteSelected = {},
            onRestoreAll = {},
            onEmptyTrash = {},
            onMessageShown = {},
        )
    }

    @Test
    fun search() = snap {
        SearchContent(
            state = SearchUi(query = "sunset over the hills", results = photos.drop(4), searched = true),
            thumbnail = { it.id },
        )
    }

    @Test
    fun search_videos() = snap {
        SearchContent(
            state = SearchUi(results = photos.filter { it.isVideo }, searched = true, media = MediaFilter.Videos),
            thumbnail = { it.id },
        )
    }

    private val searchPeople = listOf(
        SearchPerson("p1", "Ola"),
        SearchPerson("p2", "Kuba"),
        SearchPerson("p3", "Monika"),
        SearchPerson("p4", "Łukasz"),
        SearchPerson("p5", "Babcia Ela"),
        SearchPerson("p6", "Dziadek"),
    ) + listOf(
        "Ania", "Bartek", "Celina", "Darek", "Ewa Nowak", "Franek", "Gosia", "Henryk", "Iza", "Janek",
        "Kasia z przedszkola", "Lena", "Marek", "Natalia", "Oskar", "Paweł", "Róża", "Staś", "Tomek", "Wiktoria",
    ).mapIndexed { i, name -> SearchPerson("q$i", name) }

    @Test
    fun search_all_people() = snap {
        androidx.compose.material3.Surface(
            color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            PeoplePickerContent(
                people = searchPeople,
                selected = setOf("p1", "p5"),
                personThumbnail = {
                    null
                },
                onToggle = {},
                onDone = {},
            )
        }
    }

    @Test
    fun search_people() = snap {
        SearchContent(state = SearchUi(people = searchPeople), thumbnail = { it.id })
    }

    @Test
    fun search_people_selected() = snap {
        SearchContent(
            state = SearchUi(
                results = photos,
                searched = true,
                people = searchPeople,
                selectedPeople = setOf("p1", "p2"),
            ),
            thumbnail = { it.id },
        )
    }

    @Test
    fun search_people_with_text() = snap {
        SearchContent(
            state = SearchUi(
                query = "beach",
                results = photos.drop(6),
                searched = true,
                people = searchPeople,
                selectedPeople = setOf("p1"),
            ),
            thumbnail = { it.id },
        )
    }

    @Test
    fun search_people_nothing() = snap {
        SearchContent(
            state = SearchUi(searched = true, people = searchPeople, selectedPeople = setOf("p1", "p5")),
            thumbnail = { it.id },
        )
    }

    @Test
    fun details() = snap {
        val details = AssetInfo(
            id = "x",
            originalFileName = "IMG_2041.HEIC",
            exifInfo = ExifInfo(
                make = "Apple", model = "iPhone 15 Pro", lensModel = "Main Camera — 24 mm",
                fNumber = 1.8, exposureTime = "1/250", focalLength = 6.86, iso = 64.0,
                exifImageWidth = 4032.0, exifImageHeight = 3024.0, fileSizeInByte = 2_870_000,
                dateTimeOriginal = "2025-07-14T18:42:00.000Z", timeZone = "Europe/Warsaw",
                city = "Kraków", state = "Lesser Poland", country = "Poland",
                latitude = 50.0614, longitude = 19.9366,
            ),
            people = listOf(PersonInfo("Ala"), PersonInfo("Tomek")),
            tags = listOf(
                com.github.ljarka.picfort.assets.AssetTagInfo("nature", "ai/type/nature"),
                com.github.ljarka.picfort.assets.AssetTagInfo("frame-worthy", "ai/best/frame-worthy"),
                com.github.ljarka.picfort.assets.AssetTagInfo("Wakacje", "Wakacje"),
            ),
        ).toDetails(ZoneId.of("Europe/Warsaw"))
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.padding(top = 24.dp)) { AssetDetailsList(DetailsState.Loaded(details)) }
        }
    }

    @Test
    fun timeline() {
        val layout = layoutOf(
            month(3L, start = 0, seed = 0, count = 11),
            month(2L, start = 11, seed = 20, count = 9),
            month(1L, start = 20, seed = 40, count = 8),
        )
        snapshot(TimelineState(LoadingState.LOADED, layout))
    }

    /** T-094: "Best" strip under the month header. */
    @Test
    fun timeline_best() {
        val layout = layoutOf(
            month(3L, start = 0, seed = 0, count = 11).copy(best = listOf(0, 1, 3, 5, 8)),
            month(2L, start = 11, seed = 20, count = 9),
        )
        snapshot(TimelineState(LoadingState.LOADED, layout))
    }

    /** T-107: the month's first Best photo, blurred, tints the timeline. */
    @Test
    fun timeline_best_backdrop() {
        val layout = layoutOf(
            month(3L, start = 0, seed = 0, count = 11).copy(best = listOf(0, 1, 3, 5, 8)),
            month(2L, start = 11, seed = 20, count = 9),
        )
        snapshot(TimelineState(LoadingState.LOADED, layout), backdrop = true)
    }

    // --- T-052: family carousel on Photos -------------------------------------------------

    private val family = listOf(
        FamilyMember("mama", "Mama", null, avatarColor("pink")),
        FamilyMember("tata", "Tata", null, avatarColor("blue")),
        FamilyMember("ola", "Ola", null, avatarColor("green")),
        FamilyMember("stas", "Staś", null, avatarColor("orange"), isImmichUser = false),
        FamilyMember("kuba", "Kuba", null, avatarColor("purple"), isImmichUser = false),
    )
    private val linked = mapOf("mama" to "p1", "tata" to "p2", "ola" to "p3", "stas" to "p4")

    private fun timelineLayout() = layoutOf(
        month(3L, start = 0, seed = 0, count = 11),
        month(2L, start = 11, seed = 20, count = 9),
        month(1L, start = 20, seed = 40, count = 8),
    )

    @Test
    fun timeline_people() {
        snapshot(
            TimelineState(LoadingState.LOADED, timelineLayout()),
            header = { PeopleFilterRow(PeopleFilterUi(family, linked), onSelect = {}, onOpenFamily = {}) },
        )
    }

    @Test
    fun timeline_people_not_linked() {
        snapshot(
            TimelineState(LoadingState.LOADED, timelineLayout()),
            header = { PeopleFilterRow(PeopleFilterUi(family, linked), onSelect = {}, onOpenFamily = {}) },
            overlay = {
                Snackbar(
                    action = {
                        TextButton(onClick = {}) { Text("Link", color = MaterialTheme.colorScheme.inversePrimary) }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                ) { Text("Kuba isn't linked to your Immich people") }
            },
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun person_photos() = snap {
        Scaffold(
            topBar = {
                TimelineAppBar(
                    scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(),
                    onSettingsClick = {},
                    onSearchClick = {},
                    onAlbumsClick = {},
                )
            },
        ) { padding ->
            PersonPhotosContent(
                people = PeopleFilterUi(family, linked, selectedId = "ola"),
                photos = LoadState.Loaded(photos.drop(3)),
                thumbnail = { it.id },
                modifier = Modifier.padding(padding),
            )
        }
    }

    @Test
    fun timeline_empty() {
        snapshot(
            TimelineState(LoadingState.LOADED, TimelineLayout.EMPTY),
            account = TimelineAccount("test@example.com", "https://photos.example.com"),
        )
    }

    @Test
    fun timeline_syncing() {
        snapshot(TimelineState(LoadingState.REFRESHING, TimelineLayout.EMPTY), syncLines = 1500)
    }

    // --- T-096: Memories ----------------------------------------------------------------------

    private fun memoryUi(id: String, title: String, subtitle: String, count: Int, saved: Boolean = false) =
        com.github.ljarka.picfort.memories.MemoryUi(
            id = id,
            title = title,
            subtitle = subtitle,
            date = java.time.LocalDate.parse("2026-11-28"),
            assets = photos.drop(count).take(count),
            isSaved = saved,
            isBirthday = false,
        )

    @Test
    fun memories() = snap {
        com.github.ljarka.picfort.memories.MemoriesContent(
            state = com.github.ljarka.picfort.memories.MemoriesUi(
                sections = listOf(
                    com.github.ljarka.picfort.memories.MemorySection(
                        "Today",
                        listOf(
                            memoryUi("m1", "1 year ago", "November 28, 2025 · 8 photos", 8),
                            memoryUi("m2", "4 years ago", "November 28, 2022 · 5 photos", 5, saved = true),
                        ),
                    ),
                ),
                loading = false,
            ),
            thumbnail = { id, _ -> id },
            preview = { id, _ -> id },
        )
    }

    @Test
    fun memories_empty() = snap {
        com.github.ljarka.picfort.memories.MemoriesContent(
            state = com.github.ljarka.picfort.memories.MemoriesUi(loading = false),
            thumbnail = { id, _ -> id },
            preview = { id, _ -> id },
        )
    }

    // --- T-104: photo AI for my own library ----------------------------------------------

    private fun settings(library: com.github.ljarka.picfort.cleanup.MyLibraryStatus) = snap {
        TimelineSettingsContent(
            hideNonPhotos = true,
            state = TimelineSettingsUi(
                tags = listOf(
                    com.github.ljarka.picfort.collections.TagDto("t1", "nature", "ai/type/nature"),
                    com.github.ljarka.picfort.collections.TagDto("t2", "Zoo", "Trips/Zoo"),
                ),
                loadingTags = false,
                myLibrary = library,
            ),
        )
    }

    @Test
    fun timeline_settings_my_library_off() =
        settings(com.github.ljarka.picfort.cleanup.MyLibraryStatus(aiEnabled = true))

    @Test
    fun timeline_settings_my_library_on() = settings(
        com.github.ljarka.picfort.cleanup.MyLibraryStatus(
            aiEnabled = true,
            enabled = true,
            analyzed = 1240,
            images = 30266,
        ),
    )

    @Test
    fun timeline_settings_my_library_key_lacks_permission() = settings(
        com.github.ljarka.picfort.cleanup.MyLibraryStatus(
            aiEnabled = true,
            enabled = true,
            analyzed = 1240,
            images = 30266,
            missingPermissions = listOf("person.read"),
        ),
    )

    @Test
    fun people_screen() = snap {
        com.github.ljarka.picfort.collections.people.PeopleContent(
            people = LoadState.Loaded(
                listOf(
                    com.github.ljarka.picfort.collections.BrowseablePerson("p1", "Anna", "", 42),
                    com.github.ljarka.picfort.collections.BrowseablePerson("p2", "Tomek", "", 17),
                    com.github.ljarka.picfort.collections.BrowseablePerson("p3", "", "", 5),
                    com.github.ljarka.picfort.collections.BrowseablePerson("p4", "Ola", "", 88),
                ),
            ),
            thumbnail = { "" },
        )
    }

    @Test
    fun people_screen_empty() = snap {
        com.github.ljarka.picfort.collections.people.PeopleContent(
            people = LoadState.Loaded(emptyList()),
            thumbnail = { "" },
        )
    }

    @Test
    fun person_assets_screen() = snap {
        com.github.ljarka.picfort.collections.people.PersonAssetsContent(
            name = "Anna",
            assets = LoadState.Loaded(photos),
            thumbnail = { it.id },
        )
    }
}
