package com.github.ljarka.picfort.collections.people

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.ljarka.picfort.collections.AssetGrid
import com.github.ljarka.picfort.collections.BrowseablePerson
import com.github.ljarka.picfort.collections.GridAsset
import com.github.ljarka.picfort.collections.LoadState
import com.github.ljarka.picfort.collections.LoadStateContent

@Composable
fun PeopleScreen(
    onBack: () -> Unit,
    onPersonClick: (personId: String, name: String) -> Unit,
) {
    val viewModel: PeopleViewModel = hiltViewModel()
    val people by viewModel.people.collectAsStateWithLifecycle()
    PeopleContent(
        people = people,
        thumbnail = viewModel::thumbnail,
        onBack = onBack,
        onRetry = viewModel::reload,
        onPersonClick = onPersonClick,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleContent(
    people: LoadState<List<BrowseablePerson>>,
    thumbnail: (personId: String) -> String,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    onPersonClick: (personId: String, name: String) -> Unit = { _, _ -> },
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Osoby") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LoadStateContent(
            state = people,
            onRetry = onRetry,
            modifier = Modifier.padding(padding),
            empty = { it.isEmpty() },
            emptyText = "Immich nie rozpoznał jeszcze żadnych twarzy",
        ) { list ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                items(list, key = { it.id }) { person ->
                    PersonCell(
                        person = person,
                        thumbnailUrl = thumbnail(person.id),
                        onClick = { onPersonClick(person.id, person.name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonCell(
    person: BrowseablePerson,
    thumbnailUrl: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .background(Color.LightGray.copy(alpha = 0.4f)),
        ) {
            if (thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = person.name.ifBlank { "Nieznana osoba" },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Text(
            text = person.name.ifBlank { "Nieznana osoba" },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (person.assetCount > 0) {
            Text(
                text = "${person.assetCount} zdjęć",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun PersonAssetsScreen(
    onBack: () -> Unit,
    onAssetClick: (asset: GridAsset, index: Int, source: String) -> Unit,
) {
    val viewModel: PersonAssetsViewModel = hiltViewModel()
    val assets by viewModel.assets.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    PersonAssetsContent(
        name = viewModel.personName,
        assets = assets,
        thumbnail = viewModel::thumbnail,
        message = message,
        onBack = onBack,
        onRetry = viewModel::reload,
        onAssetClick = { asset, index -> onAssetClick(asset, index, viewModel.source) },
        onLoadMore = viewModel::loadMore,
        onSendToFrame = viewModel::sendToFrame,
        onMessageShown = viewModel::messageShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonAssetsContent(
    name: String,
    assets: LoadState<List<GridAsset>>,
    thumbnail: (GridAsset) -> String,
    message: String? = null,
    onBack: () -> Unit = {},
    onRetry: () -> Unit = {},
    onAssetClick: (GridAsset, Int) -> Unit = { _, _ -> },
    onLoadMore: () -> Unit = {},
    onSendToFrame: () -> Unit = {},
    onMessageShown: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var menu by remember { mutableStateOf(false) }
    val displayName = name.ifBlank { "Nieznana osoba" }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Options")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Wyślij do ramki jako pokaz") },
                                onClick = {
                                    menu = false
                                    onSendToFrame()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        val gridState = rememberLazyGridState()
        val nearEnd by remember {
            derivedStateOf {
                val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                last >= gridState.layoutInfo.totalItemsCount - 12
            }
        }
        val count = (assets as? LoadState.Loaded)?.value?.size ?: 0
        LaunchedEffect(nearEnd, count) { if (nearEnd && count > 0) onLoadMore() }
        LoadStateContent(
            state = assets,
            onRetry = onRetry,
            modifier = Modifier.padding(padding),
            empty = { it.isEmpty() },
            emptyText = "Brak zdjęć dla tej osoby",
        ) { list ->
            AssetGrid(
                assets = list,
                thumbnailUrl = thumbnail,
                onClick = { index -> onAssetClick(list[index], index) },
                modifier = Modifier.padding(padding),
                state = gridState,
            )
        }
    }
}
