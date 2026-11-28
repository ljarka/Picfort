package com.github.ljarka.picfort.collections

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.cleanup.AlbumSuggestionDto
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.ui.avatar.MemberCarousel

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
) {
    val viewModel: AlbumsViewModel = hiltViewModel()
    val albums by viewModel.albums.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val busySuggestion by viewModel.busySuggestion.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    AlbumsContent(
        albums = albums,
        thumbnail = viewModel::thumbnail,
        onBack = onBack,
        onRetry = viewModel::reload,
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
        val modifier = Modifier.padding(padding)
        LoadStateContent(albums, onRetry, modifier, {
            it.isEmpty() && suggestions.isEmpty()
        }, "No albums yet") { list ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp),
                modifier = modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (suggestions.isNotEmpty()) {
                    item(key = "suggested-header", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "Suggested albums",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    item(key = "suggested-row", span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(suggestions.size, key = { suggestions[it].clusterKey }) { idx ->
                                val s = suggestions[idx]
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
                        }
                        Text(
                            album.albumName.ifBlank { "Untitled" },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(
                            "${album.assetCount} item${if (album.assetCount == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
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
