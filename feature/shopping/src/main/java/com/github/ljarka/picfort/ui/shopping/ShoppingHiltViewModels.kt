package com.github.ljarka.picfort.ui.shopping

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyEventsProvider
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.WishlistItem
import com.github.ljarka.picfort.core.network.PicfortServerClient
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.network.compressImageUri
import com.github.ljarka.picfort.ui.shopping.reminders.ShoppingReminderSync
import com.github.ljarka.picfort.ui.shopping.reminders.ShoppingReminders
import com.github.ljarka.picfort.ui.shopping.reminders.clockNow
import com.github.ljarka.picfort.ui.shopping.reminders.reminderLabel
import com.github.ljarka.picfort.ui.shopping.reminders.toEpochMillis
import com.github.ljarka.picfort.ui.shopping.reminders.toLocalDateTime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime

/** Longest edge of a wishlist photo from the phone (T-083): sharp on a card, small to upload. */
private const val WISHLIST_PHOTO_EDGE = 1600

/** The shared lists plus what only Android has: the wishlist (T-042). */
@HiltViewModel
class ShoppingListsHiltViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    repository: ShoppingRepository,
    private val wishlistRepository: WishlistRepository,
    private val events: FamilyEventsProvider,
    private val family: FamilyMemberProvider,
    server: PicfortServerClient,
    reminderSync: ShoppingReminderSync,
    savedState: SavedStateHandle,
) : ShoppingListsViewModel(repository, family, server, archived = savedState.get<Boolean>("archived") ?: false) {
    private val wishlistState = MutableStateFlow(WishlistUi(myId = family.myId))
    private val _wishlist = MutableStateFlow(WishlistUi(myId = family.myId))
    val wishlist: StateFlow<WishlistUi> = _wishlist.asStateFlow()

    init {
        reminderSync.start()
        viewModelScope.launch {
            combine(
                wishlistRepository.items,
                events.upcoming,
                family.allMembers,
                wishlistState,
            ) { items, upcoming, members, ui ->
                ui.copy(items = items, upcomingEvents = upcoming, members = members, myId = family.myId)
            }.collect { _wishlist.value = it }
        }
    }

    override fun refreshExtras() {
        if (archived) return
        viewModelScope.launch { events.refreshUpcoming() }
        viewModelScope.launch { wishlistRepository.refresh() }
    }

    fun openNewWishlistItem() = wishlistState.update {
        it.copy(
            sheetOpen = true,
            editing = null,
            preview = null,
            previewLoading = false,
        )
    }

    fun editWishlistItem(item: WishlistItem) = wishlistState.update {
        it.copy(
            sheetOpen = true,
            editing = item,
            preview = null,
            previewLoading = false,
        )
    }

    fun closeWishlistSheet() = wishlistState.update {
        it.copy(
            sheetOpen = false,
            editing = null,
            preview = null,
            previewLoading = false,
        )
    }

    fun previewWishlistUrl(url: String) {
        viewModelScope.launch {
            wishlistState.update { it.copy(previewLoading = true) }
            val preview = runCatching { wishlistRepository.preview(url) }.getOrNull()
            wishlistState.update { it.copy(previewLoading = false, preview = preview) }
        }
    }

    fun saveWishlistItem(
        url: String,
        title: String,
        imageUrl: String?,
        priceMinor: Long?,
        eventId: Long?,
        targetMemberId: String?,
        /** A photo taken or chosen on the phone (T-083); uploaded after the item is saved. */
        photo: Uri? = null,
    ) {
        viewModelScope.launch {
            wishlistState.update { it.copy(saving = true) }
            try {
                val editing = wishlistState.value.editing
                val normalizedImageUrl = imageUrl?.trim()?.takeIf { it.isNotEmpty() }
                val saved = if (editing == null) {
                    wishlistRepository.create(
                        url = url,
                        title = title.ifBlank { null },
                        imageUrl = normalizedImageUrl,
                        priceMinor = priceMinor,
                        eventId = eventId,
                        targetMemberId = targetMemberId,
                    )
                } else {
                    wishlistRepository.update(
                        id = editing.id,
                        title = title,
                        imageUrl = normalizedImageUrl,
                        priceMinor = priceMinor,
                        eventId = eventId,
                        targetMemberId = targetMemberId,
                        keepImage = photo != null || normalizedImageUrl == editing.imageUrl,
                    )
                }
                if (photo != null) {
                    val jpeg = compressImageUri(context, photo, maxEdge = WISHLIST_PHOTO_EDGE, jpegQuality = 85)
                    wishlistRepository.uploadPhoto(saved.id, jpeg)
                }
                wishlistState.update {
                    it.copy(
                        saving = false,
                        sheetOpen = false,
                        editing = null,
                        preview = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // server errors and unreadable photos
                wishlistState.update { it.copy(saving = false) }
                showMessage(e.message ?: "Couldn't save")
            }
        }
    }

    fun toggleWishlistBought(item: WishlistItem) {
        viewModelScope.launch {
            try {
                wishlistRepository.setBought(item.id, !item.bought)
            } catch (e: PicfortServerException) {
                showMessage(e.message)
            }
        }
    }

    fun toggleWishlistReserve(item: WishlistItem) {
        viewModelScope.launch {
            try {
                val next = if (item.reservedBy == null) family.myId else null
                wishlistRepository.setReservedBy(item.id, next)
            } catch (e: PicfortServerException) {
                showMessage(e.message)
            }
        }
    }

    fun deleteWishlistItem(item: WishlistItem) {
        viewModelScope.launch {
            try {
                wishlistRepository.delete(item.id)
            } catch (e: PicfortServerException) {
                showMessage(e.message)
            }
        }
    }
}

/** One shared list plus this phone's reminder for it (T-040). */
@HiltViewModel
class ShoppingListHiltViewModel @Inject constructor(
    private val repository: ShoppingRepository,
    family: FamilyMemberProvider,
    receiptReader: ReceiptReader,
    private val reminders: ShoppingReminders,
    reminderSync: ShoppingReminderSync,
    savedState: SavedStateHandle,
) : ShoppingListViewModel(repository, family, savedState.get<Long>("id") ?: 0L, receiptReader) {
    private val _reminderAt = MutableStateFlow<LocalDateTime?>(null)
    val reminderAt: StateFlow<LocalDateTime?> = _reminderAt.asStateFlow()

    init {
        reminderSync.start()
        viewModelScope.launch {
            reminders.reminders.collect { all -> _reminderAt.value = all[listId]?.at?.toLocalDateTime() }
        }
    }

    /** False when notifications are off on this phone: the reminder is kept but won't show. */
    fun canNotify(): Boolean = reminders.canPostNotifications()

    fun setReminder(at: LocalDateTime) {
        val title = repository.lists.value[listId]?.title ?: return
        reminders.dismiss(listId)
        reminders.set(listId, title, at.toEpochMillis())
        val label = reminderLabel(at, clockNow().date).replaceFirstChar { it.lowercase() }
        showMessage("You'll be reminded $label")
    }

    fun removeReminder() {
        reminders.cancel(listId)
        showMessage("Reminder removed")
    }

    fun notificationsOff() {
        showMessage("Notifications are off for Picfort: the reminder won't show")
    }
}

@HiltViewModel
class SpendingHiltViewModel @Inject constructor(
    repository: ShoppingRepository,
    family: FamilyMemberProvider,
    receiptReader: ReceiptReader,
) : SpendingViewModel(repository, family, receiptReader)
