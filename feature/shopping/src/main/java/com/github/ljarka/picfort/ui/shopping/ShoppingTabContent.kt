package com.github.ljarka.picfort.ui.shopping

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.ljarka.picfort.core.model.FamilyEvent
import com.github.ljarka.picfort.core.model.FamilyMember
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.model.WishlistItem
import com.github.ljarka.picfort.core.model.WishlistPreview

/** The wishlist above the lists (T-042) and its add/edit sheet. */
data class WishlistUi(
    val items: List<WishlistItem> = emptyList(),
    val upcomingEvents: List<FamilyEvent> = emptyList(),
    val members: List<FamilyMember> = emptyList(),
    val myId: String = "",
    val sheetOpen: Boolean = false,
    val editing: WishlistItem? = null,
    val preview: WishlistPreview? = null,
    val previewLoading: Boolean = false,
    val saving: Boolean = false,
)

/** The Shopping tab on Android: the shared lists with the wishlist above them. */
@Composable
fun ShoppingTabContent(
    state: ShoppingListsUi,
    wishlist: WishlistUi = WishlistUi(),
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
    val online = state.offlineSince == null
    val carousel: @Composable () -> Unit = {
        WishlistCarouselSection(
            items = wishlist.items,
            eventsById = remember(wishlist.upcomingEvents) { wishlist.upcomingEvents.associateBy { it.id } },
            membersById = remember(wishlist.members) { wishlist.members.associateBy { it.id } },
            myId = wishlist.myId,
            editable = online,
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
    ShoppingListsContent(
        state = state,
        archived = archived,
        onOpen = onOpen,
        onCreate = onCreate,
        onArchivedClick = onArchivedClick,
        onSpendingClick = onSpendingClick,
        onBack = onBack,
        onSettingsClick = onSettingsClick,
        onRefresh = onRefresh,
        onSetUpServer = onSetUpServer,
        onMessageShown = onMessageShown,
        wishlist = carousel.takeIf { !archived && (wishlist.items.isNotEmpty() || online) },
    )
    if (wishlist.sheetOpen) {
        WishlistItemSheet(
            editing = wishlist.editing,
            upcomingEvents = wishlist.upcomingEvents,
            members = wishlist.members,
            isPreviewLoading = wishlist.previewLoading,
            preview = wishlist.preview,
            saving = wishlist.saving,
            onPreviewUrl = onPreviewWishlistUrl,
            onSave = onSaveWishlistItem,
            onDismiss = onCloseWishlistSheet,
        )
    }
}
