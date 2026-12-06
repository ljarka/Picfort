package com.github.ljarka.picfort.collections

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.cleanup.AlbumSuggestionDto
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.R as CoreUiR
import com.github.ljarka.picfort.core.ui.avatar.MemberCarousel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = actions,
            )
        },
    ) { padding -> content(Modifier.padding(padding)) }
}

@Composable
internal fun <T> LoadStateContent(
    state: LoadState<T>,
    onRetry: () -> Unit,
    modifier: Modifier,
    empty: (T) -> Boolean,
    emptyText: String,
    content: @Composable (T) -> Unit,
) {
    when (state) {
        LoadState.Loading -> Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        is LoadState.Error -> Message(state.message, modifier, onRetry)
        is LoadState.Loaded -> if (empty(state.value)) Message(emptyText, modifier) else content(state.value)
    }
}

@Composable
internal fun Message(text: String, modifier: Modifier, onRetry: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        onRetry?.let { Button(onClick = it) { Text("Retry") } }
    }
}

@Composable
fun AlbumsScreen(
    onBack: () -> Unit,
    onAlbumClick: (id: String, name: String, canDelete: Boolean) -> Unit,
    onAssetClick: (asset: GridAsset, index: Int, source: String) -> Unit = { _, _, _ -> },
    onLockedFolderClick: (() -> Unit)? = null,
) {
    val viewModel: AlbumsViewModel = hiltViewModel()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val busySuggestion by viewModel.busySuggestion.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    AlbumsContent(
        albums = albums,
        thumbnail = viewModel::thumbnail,
        onBack = onBack,
        onRetry = viewModel::reload,
        filter = filter,
        myId = viewModel.myId,
        onFilter = viewModel::setFilter,
        suggestions = suggestions,
        suggestionThumbnail = viewModel::assetThumbnail,
        busySuggestionKey = busySuggestion,
        message = message,
        onCreateSuggested = viewModel::createSuggestedAlbum,
        onDismissSuggested = viewModel::dismissSuggestion,
        onSuggestionAssetClick = { suggestion, asset, index ->
            val source = viewModel.registerSuggestionPhotos(suggestion)
            onAssetClick(asset, index, source)
        },
        onMessageShown = viewModel::messageShown,
        onLockedFolderClick = onLockedFolderClick,
    ) { album ->
        onAlbumClick(album.id, album.albumName, viewModel.canDelete(album))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumsContent(
    albums: LoadState<List<AlbumDto>>,
    thumbnail: (AlbumDto) -> String?,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    filter: AlbumsFilter = AlbumsFilter.All,
    myId: String = "",
    onFilter: (AlbumsFilter) -> Unit = {},
    suggestions: List<AlbumSuggestionDto> = emptyList(),
    suggestionThumbnail: (String) -> String? = { null },
    busySuggestionKey: String? = null,
    message: String? = null,
    onCreateSuggested: (AlbumSuggestionDto, String) -> Unit = { _, _ -> },
    onDismissSuggested: (String) -> Unit = {},
    onSuggestionAssetClick: (AlbumSuggestionDto, GridAsset, Int) -> Unit = { _, _, _ -> },
    onMessageShown: () -> Unit = {},
    /** Opens a suggested album's photo grid directly (screenshots). */
    initialPreviewKey: String? = null,
    onLockedFolderClick: (() -> Unit)? = null,
    onAlbumClick: (AlbumDto) -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var previewingKey by rememberSaveable { mutableStateOf(initialPreviewKey) }
    val previewing = suggestions.firstOrNull { it.clusterKey == previewingKey }
    var creating by remember { mutableStateOf<AlbumSuggestionDto?>(null) }
    creating?.let { suggestion ->
        var title by remember(suggestion.clusterKey) { mutableStateOf(suggestion.title) }
        AlertDialog(
            onDismissRequest = { creating = null },
            title = { Text("Create album") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(suggestion.subtitle, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        label = { Text("Album name") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        creating = null
                        onCreateSuggested(suggestion, title)
                    },
                    enabled = title.isNotBlank(),
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { creating = null }) { Text("Cancel") } },
        )
    }

    if (previewing != null) {
        BackHandler { previewingKey = null }
        SuggestedAlbumPreview(
            suggestion = previewing,
            thumbnail = { suggestionThumbnail(it.id) ?: "" },
            busy = busySuggestionKey != null,
            snackbar = snackbar,
            onBack = { previewingKey = null },
            onCreate = { creating = previewing },
            onDismiss = { onDismissSuggested(previewing.clusterKey) },
            onAssetClick = { asset, index -> onSuggestionAssetClick(previewing, asset, index) },
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Albums", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AlbumsFilter.entries.forEach { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { onFilter(option) },
                        label = { Text(option.label) },
                    )
                }
            }
            val emptyMessage = when (filter) {
                AlbumsFilter.Shared -> "No shared albums yet"
                AlbumsFilter.Mine -> "No albums yet"
                AlbumsFilter.All -> "No albums yet"
            }
            val visibleSuggestions = if (filter == AlbumsFilter.All) suggestions else emptyList()
            val showLockedFolder = onLockedFolderClick != null && filter != AlbumsFilter.Shared
            LoadStateContent(
                state = albums,
                onRetry = onRetry,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                empty = {
                    filterAlbums(it, filter, myId).isEmpty() && visibleSuggestions.isEmpty() && !showLockedFolder
                },
                emptyText = emptyMessage,
            ) { allAlbums ->
                val list = filterAlbums(allAlbums, filter, myId)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (visibleSuggestions.isNotEmpty()) {
                        item(key = "suggested-header", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                "Suggested albums",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        item(key = "suggested-row", span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(visibleSuggestions.size, key = { visibleSuggestions[it].clusterKey }) { idx ->
                                    val s = visibleSuggestions[idx]
                                    SuggestedAlbumCard(
                                        suggestion = s,
                                        coverUrl = suggestionThumbnail(s.coverAssetId),
                                        busy = busySuggestionKey != null,
                                        onOpen = { previewingKey = s.clusterKey },
                                        onCreate = { creating = s },
                                        onDismiss = { onDismissSuggested(s.clusterKey) },
                                    )
                                }
                            }
                        }
                    }
                    if (showLockedFolder) {
                        item(key = "locked-folder") {
                            Column(Modifier.clickable { onLockedFolderClick() }) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Locked folder",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(44.dp),
                                    )
                                }
                                Text(
                                    "Locked folder",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                Text(
                                    "PIN protected",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    items(list, key = { it.id }) { album ->
                        Column(Modifier.clickable { onAlbumClick(album) }) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.LightGray.copy(alpha = 0.3f)),
                            ) {
                                thumbnail(album)?.let {
                                    AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                }
                                if (album.isShared) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(8.dp)
                                            .size(24.dp)
                                            .background(Color.Black.copy(alpha = 0.4f), CircleShape),
                                    ) {
                                        Icon(
                                            painter = painterResource(CoreUiR.drawable.ic_status_partner),
                                            contentDescription = "Shared album",
                                            tint = Color.White.copy(alpha = 0.9f),
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                album.albumName.ifBlank { "Untitled" },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            val countText = "${album.assetCount} item${if (album.assetCount == 1) "" else "s"}"
                            Text(
                                if (album.isShared) "$countText · Shared" else countText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SuggestedAlbumPreview(
    suggestion: AlbumSuggestionDto,
    thumbnail: (GridAsset) -> String,
    busy: Boolean,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
    onAssetClick: (GridAsset, Int) -> Unit,
) {
    val assets = remember(suggestion.assetIds) { suggestion.assetIds.map { GridAsset(id = it) } }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(suggestion.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (suggestion.subtitle.isNotBlank()) {
                            Text(
                                suggestion.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("Dismiss") }
                    FilledTonalButton(onClick = onCreate, enabled = !busy) { Text("Create album") }
                }
            }
        },
    ) { padding ->
        if (assets.isEmpty()) {
            Message("No photos in this suggestion", Modifier.padding(padding))
        } else {
            AssetGrid(
                assets = assets,
                thumbnailUrl = thumbnail,
                onClick = { index -> onAssetClick(assets[index], index) },
                modifier = Modifier.padding(padding),
            )
        }
    }
}

@Composable
private fun SuggestedAlbumCard(
    suggestion: AlbumSuggestionDto,
    coverUrl: String?,
    busy: Boolean,
    onOpen: () -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        onClick = onOpen,
        modifier = Modifier.width(240.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(124.dp)
                    .background(Color.LightGray.copy(alpha = 0.3f)),
            ) {
                coverUrl?.let {
                    AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.padding(12.dp)) {
                Text(
                    suggestion.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    suggestion.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onCreate, enabled = !busy) { Text("Create") }
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("Dismiss") }
                }
            }
        }
    }
}

@Composable
fun AlbumScreen(onBack: () -> Unit, onAssetClick: (asset: GridAsset, index: Int, source: String) -> Unit) {
    val viewModel: AlbumViewModel = hiltViewModel()
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val delete by viewModel.delete.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedIds.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val share by viewModel.share.collectAsStateWithLifecycle()
    LaunchedEffect(delete.deleted) { if (delete.deleted) onBack() }
    AlbumContent(
        name = viewModel.name,
        assets = assets,
        thumbnail = viewModel::thumbnail,
        onBack = onBack,
        onRetry = viewModel::reload,
        onAssetClick = { asset, index -> onAssetClick(asset, index, viewModel.source) },
        canDelete = viewModel.canDelete,
        delete = delete,
        onDelete = viewModel::deleteAlbum,
        onDeleteDismissed = viewModel::deleteErrorShown,
        selectedIds = selectedIds,
        busy = busy,
        message = message,
        onToggleSelect = viewModel::toggleSelect,
        onClearSelection = viewModel::clearSelection,
        onRemoveSelectedFromAlbum = viewModel::removeSelectedFromAlbum,
        onTrashSelected = viewModel::trashSelected,
        onMessageShown = viewModel::messageShown,
        share = share,
        onOpenShare = viewModel::loadShareInfo,
        onShareWith = viewModel::shareWith,
        onChangeUserRole = viewModel::changeUserRole,
        onRemoveSharedUser = viewModel::removeSharedUser,
        sharedLinkUrl = viewModel::sharedLinkUrl,
        onCreateSharedLink = viewModel::createSharedLink,
        onDeleteSharedLink = viewModel::deleteSharedLink,
        onNotify = viewModel::notifyMessage,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumContent(
    name: String,
    assets: LoadState<List<GridAsset>>,
    thumbnail: (GridAsset) -> String,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    onAssetClick: (GridAsset, Int) -> Unit = { _, _ -> },
    /** The menu with "Delete album": only for the album's owner (T-070). */
    canDelete: Boolean = false,
    delete: AlbumDeleteUi = AlbumDeleteUi(),
    onDelete: () -> Unit = {},
    onDeleteDismissed: () -> Unit = {},
    /** Opens the album delete confirmation at once (screenshots). */
    confirmingDelete: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    busy: Boolean = false,
    message: String? = null,
    onToggleSelect: (String) -> Unit = {},
    onClearSelection: () -> Unit = {},
    onRemoveSelectedFromAlbum: () -> Unit = {},
    onTrashSelected: () -> Unit = {},
    onMessageShown: () -> Unit = {},
    /** Opens the remove-from-album vs move-to-trash choice dialog at once (screenshots). */
    confirmingPhotoDelete: Boolean = false,
    share: AlbumShareUi = AlbumShareUi(),
    onOpenShare: () -> Unit = {},
    onShareWith: (userIds: List<String>, role: String) -> Unit = { _, _ -> },
    onChangeUserRole: (userId: String, role: String) -> Unit = { _, _ -> },
    onRemoveSharedUser: (userId: String) -> Unit = {},
    sharedLinkUrl: (SharedLinkDto) -> String = { "https://immich.example/share/${it.key}" },
    onCreateSharedLink: (
        allowDownload: Boolean,
        allowUpload: Boolean,
        showMetadata: Boolean,
        expiry: ShareLinkExpiry,
        password: String,
    ) -> Unit = { _, _, _, _, _ -> },
    onDeleteSharedLink: (linkId: String) -> Unit = {},
    onNotify: (String) -> Unit = {},
    /** Opens the Share album sheet at once (screenshots). */
    showingShare: Boolean = false,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var menu by remember { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(confirmingDelete) }
    var confirmPhotoDelete by rememberSaveable { mutableStateOf(confirmingPhotoDelete) }
    var showShareSheet by rememberSaveable { mutableStateOf(showingShare) }
    val selecting = selectedIds.isNotEmpty()
    BackHandler(enabled = selecting) { onClearSelection() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${selectedIds.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = onClearSelection) {
                            Icon(Icons.Default.Close, contentDescription = "Clear selection")
                        }
                    },
                    actions = {
                        IconButton(onClick = { confirmPhotoDelete = true }, enabled = !busy) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete selected")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            onOpenShare()
                            showShareSheet = true
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share album")
                        }
                        if (canDelete) {
                            Box {
                                IconButton(onClick = { menu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Album options")
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Delete album") },
                                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                        onClick = {
                                            menu = false
                                            confirm = true
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        LoadStateContent(assets, onRetry, modifier, { it.isEmpty() }, "This album is empty") { list ->
            AssetGrid(
                assets = list,
                thumbnailUrl = thumbnail,
                onClick = { index ->
                    if (selecting) onToggleSelect(list[index].id) else onAssetClick(list[index], index)
                },
                onLongClick = { index -> onToggleSelect(list[index].id) },
                selectedIds = selectedIds,
                modifier = modifier,
            )
        }
    }
    if (confirm && !delete.deleted) {
        DeleteAlbumDialog(
            name = name,
            delete = delete,
            onConfirm = onDelete,
            onDismiss = {
                confirm = false
                onDeleteDismissed()
            },
        )
    }
    if (confirmPhotoDelete && selectedIds.isNotEmpty()) {
        RemoveOrTrashDialog(
            albumName = name,
            count = selectedIds.size,
            busy = busy,
            onRemoveFromAlbum = {
                confirmPhotoDelete = false
                onRemoveSelectedFromAlbum()
            },
            onMoveToTrash = {
                confirmPhotoDelete = false
                onTrashSelected()
            },
            onDismiss = { confirmPhotoDelete = false },
        )
    }
    if (showShareSheet) {
        ModalBottomSheet(
            onDismissRequest = { showShareSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            AlbumShareSheetContent(
                albumName = name,
                share = share,
                onShareWith = onShareWith,
                onChangeUserRole = onChangeUserRole,
                onRemoveUser = onRemoveSharedUser,
                sharedLinkUrl = sharedLinkUrl,
                onCreateSharedLink = onCreateSharedLink,
                onDeleteSharedLink = onDeleteSharedLink,
                onNotify = onNotify,
            )
        }
    }
}

@Composable
internal fun AlbumShareSheetContent(
    albumName: String,
    share: AlbumShareUi,
    onShareWith: (userIds: List<String>, role: String) -> Unit,
    onChangeUserRole: (userId: String, role: String) -> Unit,
    onRemoveUser: (userId: String) -> Unit,
    sharedLinkUrl: (SharedLinkDto) -> String = { "https://immich.example/share/${it.key}" },
    onCreateSharedLink: (
        allowDownload: Boolean,
        allowUpload: Boolean,
        showMetadata: Boolean,
        expiry: ShareLinkExpiry,
        password: String,
    ) -> Unit = { _, _, _, _, _ -> },
    onDeleteSharedLink: (linkId: String) -> Unit = {},
    onNotify: (String) -> Unit = {},
) {
    var pickedIds by remember(share.availableUsers) { mutableStateOf(emptySet<String>()) }
    var newRole by remember { mutableStateOf("editor") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Share “${albumName.ifBlank { "Untitled" }}”",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        share.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (share.loading) {
            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            if (share.canManage) {
                AlbumShareLinksSection(
                    albumName = albumName,
                    links = share.sharedLinks,
                    busy = share.busy,
                    sharedLinkUrl = sharedLinkUrl,
                    onCreateSharedLink = onCreateSharedLink,
                    onDeleteSharedLink = onDeleteSharedLink,
                    onNotify = onNotify,
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
            Text(
                "People with access",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            share.albumUsers.forEach { member ->
                val isOwner = member.role.equals("owner", ignoreCase = true)
                val displayName = member.user.name.ifBlank { member.user.email.ifBlank { member.user.id } }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (member.user.email.isNotBlank() && member.user.email != displayName) {
                            Text(
                                member.user.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (isOwner) {
                        Text(
                            "Owner",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (share.canManage) {
                        val isEditor = member.role.equals("editor", ignoreCase = true)
                        FilterChip(
                            selected = isEditor,
                            enabled = !share.busy,
                            onClick = { onChangeUserRole(member.user.id, if (isEditor) "viewer" else "editor") },
                            label = { Text(if (isEditor) "Editor" else "Viewer") },
                        )
                        IconButton(
                            onClick = { onRemoveUser(member.user.id) },
                            enabled = !share.busy,
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Remove $displayName")
                        }
                    } else {
                        Text(
                            member.role.replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (share.canManage) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Text(
                    "Add people",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (share.availableUsers.isEmpty()) {
                    Text(
                        "Everyone on this Immich server already has access.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("editor" to "Editor", "viewer" to "Viewer").forEach { (role, label) ->
                            FilterChip(
                                selected = newRole == role,
                                onClick = { newRole = role },
                                label = { Text(label) },
                            )
                        }
                    }
                    share.availableUsers.forEach { user ->
                        val checked = user.id in pickedIds
                        val displayName = user.name.ifBlank { user.email.ifBlank { user.id } }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !share.busy) {
                                    pickedIds = if (checked) pickedIds - user.id else pickedIds + user.id
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    pickedIds = if (checked) pickedIds - user.id else pickedIds + user.id
                                },
                                enabled = !share.busy,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (user.email.isNotBlank() && user.email != displayName) {
                                    Text(
                                        user.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { onShareWith(pickedIds.toList(), newRole) },
                        enabled = pickedIds.isNotEmpty() && !share.busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                    ) {
                        Text(
                            if (pickedIds.size <= 1) "Share" else "Share with ${pickedIds.size} people",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumShareLinksSection(
    albumName: String,
    links: List<SharedLinkDto>,
    busy: Boolean,
    sharedLinkUrl: (SharedLinkDto) -> String,
    onCreateSharedLink: (
        allowDownload: Boolean,
        allowUpload: Boolean,
        showMetadata: Boolean,
        expiry: ShareLinkExpiry,
        password: String,
    ) -> Unit,
    onDeleteSharedLink: (linkId: String) -> Unit,
    onNotify: (String) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showOptions by remember { mutableStateOf(false) }
    var allowDownload by remember { mutableStateOf(true) }
    var allowUpload by remember { mutableStateOf(false) }
    var showMetadata by remember { mutableStateOf(true) }
    var expiry by remember { mutableStateOf(ShareLinkExpiry.Never) }
    var password by remember { mutableStateOf("") }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "Share link",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextButton(
            onClick = { showOptions = !showOptions },
            enabled = !busy,
        ) {
            Text(if (showOptions) "Hide options" else "Link options")
        }
    }
    if (links.isEmpty()) {
        Text(
            "Anyone with a link can view this album without an Immich account.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        links.forEach { link ->
            val url = sharedLinkUrl(link)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatSharedLinkMeta(link),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    clipboard.setClipEntry(
                                        ClipEntry(ClipData.newPlainText(albumName.ifBlank { "Album link" }, url)),
                                    )
                                    onNotify("Link copied")
                                }
                            },
                            enabled = !busy,
                        ) { Text("Copy") }
                        TextButton(
                            onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, albumName.ifBlank { "Shared album" })
                                    putExtra(Intent.EXTRA_TEXT, url)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share album link"))
                            },
                            enabled = !busy,
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share")
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(
                            onClick = { onDeleteSharedLink(link.id) },
                            enabled = !busy,
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete share link")
                        }
                    }
                }
            }
        }
    }
    AnimatedVisibility(
        visible = showOptions,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = allowDownload,
                    enabled = !busy,
                    onClick = { allowDownload = !allowDownload },
                    label = { Text("Download") },
                )
                FilterChip(
                    selected = allowUpload,
                    enabled = !busy,
                    onClick = { allowUpload = !allowUpload },
                    label = { Text("Upload") },
                )
                FilterChip(
                    selected = showMetadata,
                    enabled = !busy,
                    onClick = { showMetadata = !showMetadata },
                    label = { Text("Metadata") },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Expires:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ShareLinkExpiry.entries.forEach { option ->
                    FilterChip(
                        selected = expiry == option,
                        enabled = !busy,
                        onClick = { expiry = option },
                        label = { Text(option.label) },
                    )
                }
            }
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                enabled = !busy,
                singleLine = true,
                placeholder = { Text("Password (optional)") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    FilledTonalButton(
        onClick = {
            onCreateSharedLink(allowDownload, allowUpload, showMetadata, expiry, password)
            password = ""
            showOptions = false
        },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(if (links.isEmpty()) "Create share link" else "Create another link")
    }
}

@Composable
private fun RemoveOrTrashDialog(
    albumName: String,
    count: Int,
    busy: Boolean,
    onRemoveFromAlbum: () -> Unit,
    onMoveToTrash: () -> Unit,
    onDismiss: () -> Unit,
) {
    val label = albumName.ifBlank { "Untitled" }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (count == 1) "Delete photo?" else "Delete $count photos?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Remove from “$label” only, or move to Immich trash?")
                FilledTonalButton(
                    onClick = onRemoveFromAlbum,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Remove from album") }
                Button(
                    onClick = onMoveToTrash,
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Move to trash") }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}

@Composable
private fun DeleteAlbumDialog(name: String, delete: AlbumDeleteUi, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!delete.deleting) onDismiss() },
        title = { Text("Delete album “${name.ifBlank { "Untitled" }}”?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Its photos and videos stay in Immich and on the timeline. " +
                        "A shared album goes for everyone it's shared with.",
                )
                delete.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !delete.deleting) {
                Text(
                    if (delete.deleting) "Deleting…" else "Delete",
                    color = if (delete.deleting) Color.Unspecified else MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !delete.deleting) { Text("Cancel") }
        },
    )
}

@Composable
fun SearchScreen(onBack: () -> Unit, onAssetClick: (asset: GridAsset, index: Int, source: String) -> Unit) {
    val viewModel: SearchViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    SearchContent(
        state = state,
        thumbnail = viewModel::thumbnail,
        onBack = onBack,
        onSearch = viewModel::search,
        onLoadMore = viewModel::loadMore,
        personThumbnail = viewModel::personThumbnail,
        onTogglePerson = viewModel::togglePerson,
        onMedia = viewModel::setMedia,
        onToggleTag = viewModel::toggleTag,
        onAssetClick = { asset, index -> onAssetClick(asset, index, viewModel.source) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchContent(
    state: SearchUi,
    thumbnail: (GridAsset) -> String,
    onBack: () -> Unit = {},
    onSearch: (String) -> Unit = {},
    onLoadMore: () -> Unit = {},
    onAssetClick: (GridAsset, Int) -> Unit = { _, _ -> },
    personThumbnail: (String) -> String? = { null },
    /** A person tapped above the results, with the text in the field. */
    onTogglePerson: (id: String, query: String) -> Unit = { _, _ -> },
    /** All / Photos / Videos picked, with the text in the field (T-071). */
    onMedia: (MediaFilter, query: String) -> Unit = { _, _ -> },
    /** An Immich tag chip tapped above the results (T-090). */
    onToggleTag: (id: String, query: String) -> Unit = { _, _ -> },
) {
    var query by rememberSaveable { mutableStateOf(state.query) }
    var showAllPeople by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val gridState = rememberLazyGridState()

    LaunchedEffect(Unit) { if (!state.searched) focus.requestFocus() }
    // Load the next page when the user gets close to the end.
    val nearEnd by remember {
        derivedStateOf {
            val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= gridState.layoutInfo.totalItemsCount - 12
        }
    }
    LaunchedEffect(nearEnd, state.results.size) { if (nearEnd && state.results.isNotEmpty()) onLoadMore() }

    BackScaffold("Search", onBack) { modifier ->
        Column(modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Try \"beach at sunset\" or \"dog\"") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    onSearch(query)
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .focusRequester(focus),
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
                MediaFilter.entries.forEachIndexed { i, media ->
                    SegmentedButton(
                        selected = state.media == media,
                        onClick = {
                            keyboard?.hide()
                            onMedia(media, query)
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, MediaFilter.entries.size),
                        label = { Text(media.label, maxLines = 1) },
                    )
                }
            }
            if (state.tags.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    items(state.tags.size, key = { state.tags[it].id }) { i ->
                        val tag = state.tags[i]
                        FilterChip(
                            selected = tag.id in state.selectedTags,
                            onClick = {
                                keyboard?.hide()
                                onToggleTag(tag.id, query)
                            },
                            label = { Text(tag.label) },
                        )
                    }
                }
            }
            if (state.people.isNotEmpty()) {
                val accent = MaterialTheme.colorScheme.primary
                // Many people in Immich: those in most photos, then the ones picked under "All people".
                val row = remember(state.people, state.addedToRow, accent) {
                    peopleRow(state.people, state.addedToRow)
                        .map { FamilyMember(it.id, it.name, personThumbnail(it.id), accent) }
                }
                // Someone picked under "All people" joins at the end: scroll there so they're seen.
                val rowState = rememberLazyListState()
                var addedSeen by rememberSaveable { mutableIntStateOf(state.addedToRow.size) }
                var peopleExpanded by rememberSaveable { mutableStateOf(true) }
                val arrowRotation by animateFloatAsState(
                    targetValue = if (peopleExpanded) 180f else 0f,
                    label = "peopleArrowRotation",
                )
                LaunchedEffect(state.addedToRow.size) {
                    if (state.addedToRow.size > addedSeen) {
                        peopleExpanded = true
                        rowState.animateScrollToItem(row.lastIndex)
                    }
                    addedSeen = state.addedToRow.size
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                keyboard?.hide()
                                peopleExpanded = !peopleExpanded
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                    ) {
                        val label = if (!peopleExpanded && state.selectedPeople.isNotEmpty()) {
                            "People (${state.selectedPeople.size})"
                        } else {
                            "People"
                        }
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            Icons.Default.KeyboardArrowDown,
                            contentDescription = if (peopleExpanded) "Collapse people" else "Expand people",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp).rotate(arrowRotation),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (state.people.size > row.size) {
                        TextButton(onClick = {
                            keyboard?.hide()
                            showAllPeople = true
                        }) {
                            Text("All people (${state.people.size})")
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                        }
                    }
                }
                AnimatedVisibility(
                    visible = peopleExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    MemberCarousel(
                        members = row,
                        selectedId = null,
                        selectedIds = state.selectedPeople,
                        onSelect = { id ->
                            keyboard?.hide()
                            if (id != null) onTogglePerson(id, query)
                        },
                        onEditMember = null,
                        state = rowState,
                    )
                }
            }
            if (showAllPeople) {
                ModalBottomSheet(
                    onDismissRequest = { showAllPeople = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    PeoplePickerContent(
                        people = state.people,
                        selected = state.selectedPeople,
                        personThumbnail = personThumbnail,
                        onToggle = { onTogglePerson(it, query) },
                        onDone = { showAllPeople = false },
                    )
                }
            }
            when {
                state.error != null && state.results.isEmpty() ->
                    Message(checkNotNull(state.error), Modifier) { onSearch(state.query) }

                state.isLoading && state.results.isEmpty() ->
                    Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }

                state.searched && state.results.isEmpty() ->
                    Message(state.nothingFound(), Modifier)

                !state.searched -> Message(
                    if (state.people.isEmpty()) {
                        "Search your Immich library by describing what's in the photo, or pick Photos or Videos."
                    } else {
                        "Describe what's in the photo, or pick people above."
                    },
                    Modifier,
                )

                else -> AssetGrid(
                    assets = state.results,
                    thumbnailUrl = thumbnail,
                    onClick = { index -> onAssetClick(state.results[index], index) },
                    state = gridState,
                )
            }
        }
    }
}
