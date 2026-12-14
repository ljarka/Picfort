package com.github.ljarka.picfort.ui.shopping

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.model.WishlistItem
import com.github.ljarka.picfort.core.ui.R as CoreUiR
import com.github.ljarka.picfort.core.ui.component.ServerRequiredContent
import com.github.ljarka.picfort.core.ui.component.SettingsAction
import com.github.ljarka.picfort.core.ui.component.aboveFloatingTabBar
import com.github.ljarka.picfort.core.ui.theme.AccentTheme
import com.github.ljarka.picfort.core.ui.theme.BrandAccent

private const val PREVIEW_ITEMS = 6

// Lists (tab root and archived)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShoppingListsContent(
    state: ShoppingListsUi,
    archived: Boolean = false,
    onOpen: (ShoppingList) -> Unit = {},
    onCreate: (String) -> Unit = {},
    onArchivedClick: () -> Unit = {},
    onSpendingClick: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onBack: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onSetUpServer: () -> Unit = {},
    onMessageShown: () -> Unit = {},
    onAddWishlistClick: () -> Unit = {},
    onEditWishlistItem: (WishlistItem) -> Unit = {},
    onCloseWishlistSheet: () -> Unit = {},
    onPreviewWishlistUrl: (String) -> Unit = {},
    onSaveWishlistItem: (String, String, String?, Long?, Long?, String?, Uri?) -> Unit = { _, _, _, _, _, _, _ -> },
    onToggleWishlistBought: (WishlistItem) -> Unit = {},
    onToggleWishlistReserve: (WishlistItem) -> Unit = {},
    onDeleteWishlistItem: (WishlistItem) -> Unit = {},
) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }
    var creating by rememberSaveable { mutableStateOf(false) }
    if (creating) {
        NewListDialog(onDismiss = { creating = false }, onCreate = {
            creating = false
            onCreate(it)
        })
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (archived) "Archived lists" else "Shopping") },
                navigationIcon = {
                    if (archived) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                },
                actions = {
                    if (!archived && state.configured) {
                        IconButton(onClick = onSpendingClick) {
                            Icon(
                                ImageVector.vectorResource(CoreUiR.drawable.ic_bar_chart),
                                contentDescription = "Spending",
                            )
                        }
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Archived lists") }, onClick = {
                                menu = false
                                onArchivedClick()
                            })
                        }
                    }
                    if (!archived) SettingsAction(onSettingsClick)
                },
            )
        },
        floatingActionButton = {
            if (!archived && state.configured && state.offlineSince == null && state.loadError == null) {
                ExtendedFloatingActionButton(
                    onClick = { creating = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("List") },
                    modifier = Modifier.aboveFloatingTabBar(),
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                !state.configured -> ServerRequiredContent(
                    "Connect your Picfort server to use shopping lists.",
                    onSetUpServer,
                )

                state.isLoading && state.lists.isEmpty() -> Centered { CircularProgressIndicator() }

                state.loadError != null && state.lists.isEmpty() -> Centered {
                    Text(state.loadError, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onRefresh) { Text("Retry") }
                }

                else -> {
                    state.offlineSince?.let { OfflineBanner(it) }
                    PullToRefreshBox(isRefreshing = false, onRefresh = onRefresh, modifier = Modifier.weight(1f)) {
                        val showWishlist = !archived && (state.wishlist.isNotEmpty() || state.offlineSince == null)
                        if (state.lists.isEmpty() && !showWishlist) {
                            Centered {
                                Text(
                                    if (archived) "No archived lists" else "No shopping lists yet",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            val eventsById = remember(state.upcomingEvents) {
                                state.upcomingEvents.associateBy { it.id }
                            }
                            val membersById = remember(state.members) {
                                state.members.associateBy { it.id }
                            }
                            LazyVerticalStaggeredGrid(
                                columns = StaggeredGridCells.Fixed(2),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 88.dp),
                                verticalItemSpacing = 8.dp,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (showWishlist) {
                                    item(key = "wishlist", span = StaggeredGridItemSpan.FullLine) {
                                        WishlistCarouselSection(
                                            items = state.wishlist,
                                            eventsById = eventsById,
                                            membersById = membersById,
                                            myId = state.myId,
                                            editable = state.offlineSince == null,
                                            onAddClick = onAddWishlistClick,
                                            onOpenUrl = { url -> openExternalUrl(context, url) },
                                            onEventClick = onOpenEvent,
                                            onToggleBought = onToggleWishlistBought,
                                            onToggleReserve = onToggleWishlistReserve,
                                            onEdit = onEditWishlistItem,
                                            onDelete = onDeleteWishlistItem,
                                            modifier = Modifier.padding(bottom = 8.dp),
                                        )
                                    }
                                    if (state.lists.isNotEmpty()) {
                                        item(key = "lists-header", span = StaggeredGridItemSpan.FullLine) {
                                            Text(
                                                text = "Shopping lists",
                                                style = MaterialTheme.typography.titleMedium,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                if (state.lists.isEmpty()) {
                                    item(key = "empty-lists", span = StaggeredGridItemSpan.FullLine) {
                                        Text(
                                            if (archived) "No archived lists" else "No shopping lists yet",
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 24.dp),
                                        )
                                    }
                                } else {
                                    items(state.lists, key = { it.id }) { list -> ListCard(list) { onOpen(list) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (state.wishlistSheetOpen) {
        WishlistItemSheet(
            editing = state.editingWishlistItem,
            upcomingEvents = state.upcomingEvents,
            members = state.members,
            isPreviewLoading = state.wishlistPreviewLoading,
            preview = state.wishlistPreview,
            saving = state.savingWishlist,
            onPreviewUrl = onPreviewWishlistUrl,
            onSave = onSaveWishlistItem,
            onDismiss = onCloseWishlistSheet,
        )
    }
}

@Composable
private fun ListCard(list: ShoppingList, onClick: () -> Unit) = AccentTheme(BrandAccent.forKey(list.id)) {
    // Each list wears one aperture blade, like notes in Keep. With wallpaper colors the
    // accent is skipped and primaryContainer is the phone's.
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                list.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            val open = list.unchecked
            if (list.items.isNotEmpty() && open.isEmpty()) {
                Text("All done", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
            open.take(PREVIEW_ITEMS).forEach { item ->
                Text(
                    "☐  ${item.text}",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (open.size > PREVIEW_ITEMS) {
                Text("+${open.size - PREVIEW_ITEMS} more", style = MaterialTheme.typography.bodySmall)
            }
            if (list.items.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("${list.checkedCount}/${list.items.size} done", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun NewListDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New list") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(100) },
                singleLine = true,
                label = { Text("Title") },
                placeholder = { Text("Biedronka") },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (title.isNotBlank()) onCreate(title.trim()) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onCreate(title.trim()) }) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// Shared pieces

@Composable
internal fun OfflineBanner(since: String) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            "Offline. List from $since, read only.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
internal fun Centered(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}
