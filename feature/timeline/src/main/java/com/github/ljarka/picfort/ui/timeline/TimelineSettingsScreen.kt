package com.github.ljarka.picfort.ui.timeline

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.ljarka.picfort.cleanup.MyLibraryStatus
import com.github.ljarka.picfort.collections.TagDto

/** Settings -> Timeline: photo filtering and Immich tag management (T-092). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineSettingsScreen(onBack: () -> Unit) {
    val viewModel: TimelineSettingsViewModel = hiltViewModel()
    val hideNonPhotos by viewModel.hideNonPhotos.collectAsStateWithLifecycle()
    val showBest by viewModel.showBest.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    TimelineSettingsContent(
        hideNonPhotos = hideNonPhotos,
        showBest = showBest,
        onShowBest = viewModel::setShowBest,
        onEnableMyLibrary = viewModel::enableMyLibrary,
        onDisableMyLibrary = viewModel::disableMyLibrary,
        onRenewMyLibraryKey = viewModel::renewMyLibraryKey,
        state = state,
        onBack = onBack,
        onHideNonPhotos = viewModel::setHideNonPhotos,
        onReloadTags = viewModel::loadTags,
        onDeleteTag = viewModel::deleteTag,
        onMessageShown = viewModel::messageShown,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimelineSettingsContent(
    hideNonPhotos: Boolean,
    state: TimelineSettingsUi,
    showBest: Boolean = true,
    onShowBest: (Boolean) -> Unit = {},
    onEnableMyLibrary: () -> Unit = {},
    onDisableMyLibrary: () -> Unit = {},
    onRenewMyLibraryKey: () -> Unit = {},
    onBack: () -> Unit = {},
    onHideNonPhotos: (Boolean) -> Unit = {},
    onReloadTags: () -> Unit = {},
    onDeleteTag: (TagDto) -> Unit = {},
    onMessageShown: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var confirmDelete by remember { mutableStateOf<TagDto?>(null) }
    confirmDelete?.let { tag ->
        val label = tag.value.ifBlank { tag.name }
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete tag \"$label\"?") },
            text = {
                Text(
                    if (label.startsWith("ai/")) {
                        "The tag is removed from all photos in Immich; your photos stay. " +
                            "The Picfort server creates it again for photos it analyses from now on."
                    } else {
                        "The tag is removed from Immich; your photos stay."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    onDeleteTag(tag)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Timeline") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item(key = "section-filter") {
                Text(
                    "Display",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
                ListItem(
                    modifier = Modifier.clickable { onHideNonPhotos(!hideNonPhotos) },
                    headlineContent = { Text("Hide screenshots & documents") },
                    supportingContent = {
                        Text("Skip screenshots, saved images and OCR-detected receipts on your timeline")
                    },
                    trailingContent = { Switch(checked = hideNonPhotos, onCheckedChange = onHideNonPhotos) },
                )
                ListItem(
                    modifier = Modifier.clickable { onShowBest(!showBest) },
                    headlineContent = { Text("Show best of the month") },
                    supportingContent = {
                        Text("A strip of AI-picked best photos at the top of each month")
                    },
                    trailingContent = { Switch(checked = showBest, onCheckedChange = onShowBest) },
                )
                state.myLibrary?.takeIf { it.aiEnabled }?.let { library ->
                    MyLibraryAi(
                        library,
                        state.myLibraryBusy,
                        onEnableMyLibrary,
                        onDisableMyLibrary,
                        onRenewMyLibraryKey,
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(
                    "Search tags",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
                )
                Text(
                    "Tags in your Immich library shown as chips in Search. Delete unwanted tags here without touching your photos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when {
                state.loadingTags -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                state.tagsError != null -> item(key = "error") {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(state.tagsError, style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = onReloadTags, modifier = Modifier.padding(top = 8.dp)) { Text("Retry") }
                    }
                }

                state.tags.isEmpty() -> item(key = "empty") {
                    Text(
                        "No tags in Immich yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }

                else -> items(state.tags, key = { it.id }) { tag ->
                    val label = tag.value.ifBlank { tag.name }
                    ListItem(
                        headlineContent = { Text(label) },
                        trailingContent = {
                            IconButton(
                                onClick = { confirmDelete = tag },
                                enabled = state.deletingTagId == null,
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete $label")
                            }
                        },
                    )
                }
            }
        }
    }
}

/** "Photo AI for my photos" (T-104): the user's own library analyzed and tagged in their Immich. */
@Composable
private fun MyLibraryAi(
    library: MyLibraryStatus,
    busy: Boolean,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onRenew: () -> Unit,
) {
    val progress = library.images?.takeIf { it > 0 }?.let { "${library.analyzed} of $it photos analyzed" }
        ?: "${library.analyzed} photos analyzed"
    val supporting = when {
        library.enabled -> listOfNotNull(progress, library.lastError?.let { "Last problem: $it" }).joinToString("\n")
        library.viaServer -> "On through the Picfort server's own key · $progress"
        else -> "Tag your own photos in your Immich (Best, Nature, Documents…) and get the Best strip"
    }
    ListItem(
        headlineContent = { Text("Photo AI for my photos") },
        supportingContent = {
            Column {
                Text(supporting)
                if (library.enabled) {
                    // T-141: a key made by an older app lacks newer permissions; a new key has them all.
                    if (library.missingPermissions.isNotEmpty()) {
                        Text(
                            "Your key lacks ${library.missingPermissions.joinToString()}: renew it",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    TextButton(onClick = onRenew, enabled = !busy) { Text("Renew key") }
                }
            }
        },
        trailingContent = {
            when {
                busy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                library.enabled -> TextButton(onClick = onDisable) { Text("Turn off") }
                library.viaServer -> Unit
                else -> Button(onClick = onEnable) { Text("Turn on") }
            }
        },
    )
}
