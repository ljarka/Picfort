package com.github.ljarka.picfort.ui.shopping

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.network.compressImageUri
import com.github.ljarka.picfort.ui.shopping.reminders.ReminderSlots
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
fun ShoppingListsScreen(
    onOpen: (ShoppingList, Boolean) -> Unit,
    onArchivedClick: () -> Unit = {},
    onSpendingClick: () -> Unit = {},
    onOpenEvent: (Long) -> Unit = {},
    onBack: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onSetUpServer: () -> Unit = onSettingsClick,
) {
    val viewModel = hiltViewModel<ShoppingListsHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() } }
    var creating by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(creating) {
        creating?.let { title ->
            viewModel.create(title)?.let { onOpen(it, true) }
            creating = null
        }
    }
    val wishlist by viewModel.wishlist.collectAsStateWithLifecycle()
    ShoppingTabContent(
        state = state,
        wishlist = wishlist,
        archived = viewModel.archived,
        onOpen = { onOpen(it, false) },
        onCreate = { creating = it },
        onArchivedClick = onArchivedClick,
        onSpendingClick = onSpendingClick,
        onOpenEvent = onOpenEvent,
        onBack = onBack,
        onSettingsClick = onSettingsClick,
        onRefresh = viewModel::refreshNow,
        onSetUpServer = onSetUpServer,
        onMessageShown = viewModel::messageShown,
        onAddWishlistClick = viewModel::openNewWishlistItem,
        onEditWishlistItem = viewModel::editWishlistItem,
        onCloseWishlistSheet = viewModel::closeWishlistSheet,
        onPreviewWishlistUrl = viewModel::previewWishlistUrl,
        onSaveWishlistItem = viewModel::saveWishlistItem,
        onToggleWishlistBought = viewModel::toggleWishlistBought,
        onToggleWishlistReserve = viewModel::toggleWishlistReserve,
        onDeleteWishlistItem = viewModel::deleteWishlistItem,
    )
}

@Composable
fun ShoppingListScreen(onBack: () -> Unit, focusAdd: Boolean) {
    val viewModel = hiltViewModel<ShoppingListHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.keepFresh() } }
    val receiptPhoto = rememberReceiptPhoto(viewModel::addReceipt)
    ResizeForKeyboard()
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!it) viewModel.notificationsOff()
    }
    val reminderAt by viewModel.reminderAt.collectAsStateWithLifecycle()
    ReminderSlots(
        list = state.list,
        reminderAt = reminderAt,
        onSet = { at ->
            viewModel.setReminder(at)
            if (!viewModel.canNotify()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.notificationsOff()
                }
            }
        },
        onRemove = viewModel::removeReminder,
        is24Hour = DateFormat.is24HourFormat(LocalContext.current),
    ) { bell, row ->
        ShoppingListContent(
            state = state,
            onBack = onBack,
            onToggle = { viewModel.toggle(it) },
            onEdit = { item, text -> viewModel.edit(item, text) },
            onAdd = { viewModel.add(it) },
            onDelete = viewModel::delete,
            onUndo = viewModel::undo,
            canUndo = { viewModel.undoable != null },
            onRename = { viewModel.rename(it) },
            onUncheckAll = { viewModel.uncheckAll() },
            onDeleteChecked = { viewModel.deleteChecked() },
            onArchive = { viewModel.archive(it) },
            onDeleteList = {
                viewModel.deleteList()
                onBack()
            },
            onRefresh = viewModel::refreshNow,
            onMessageShown = viewModel::messageShown,
            onTakeReceiptPhoto = receiptPhoto.take,
            onChooseReceiptPhoto = receiptPhoto.choose,
            onRetryReceiptUpload = viewModel::retryReceiptUpload,
            onOpenReceipt = viewModel::openReceipt,
            onCloseReceipt = viewModel::closeReceipt,
            onSaveReceipt = viewModel::saveReceipt,
            onDeleteReceipt = viewModel::deleteReceipt,
            onReadReceiptAgain = viewModel::readReceiptAgain,
            focusAdd = focusAdd,
            reminderBell = bell,
            reminderRow = row,
        )
    }
}

@Composable
fun SpendingScreen(onBack: () -> Unit) {
    val viewModel = hiltViewModel<SpendingHiltViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val receiptPhoto = rememberReceiptPhoto(viewModel::addReceipt)
    SpendingContent(
        state = state,
        onBack = onBack,
        onPreviousMonth = viewModel::previousMonth,
        onNextMonth = viewModel::nextMonth,
        onSelectMonth = viewModel::selectMonth,
        onRefresh = viewModel::refresh,
        onTakeReceiptPhoto = receiptPhoto.take,
        onChooseReceiptPhoto = receiptPhoto.choose,
        onRetryReceiptUpload = viewModel::retryReceiptUpload,
        onMessageShown = viewModel::messageShown,
        onOpenReceipt = viewModel::openReceipt,
        onCloseReceipt = viewModel::closeReceipt,
        onSaveReceipt = viewModel::saveReceipt,
        onDeleteReceipt = viewModel::deleteReceipt,
        onReadReceiptAgain = viewModel::readReceiptAgain,
    )
}

/** The two ways to a receipt's photo. */
private class ReceiptPhoto(val take: () -> Unit, val choose: () -> Unit)

/** The camera and the photo picker; [onPhoto] gets what makes the JPEG. */
@Composable
private fun rememberReceiptPhoto(onPhoto: (suspend () -> ByteArray) -> Unit): ReceiptPhoto {
    val context = LocalContext.current
    val add = { uri: Uri -> onPhoto { compressImageUri(context, uri, maxEdge = 2400, jpegQuality = 90) } }
    var pendingCamera by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) add(uri)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) pendingCamera?.let(add)
    }
    return ReceiptPhoto(
        take = {
            val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
            val file = File(dir, "${UUID.randomUUID()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            pendingCamera = uri
            camera.launch(uri)
        },
        choose = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    )
}

/**
 * The window pans by default, which pushed the top bar off screen while typing items. While
 * this screen is shown the window resizes instead, and the list makes room with imePadding.
 */
@Composable
private fun ResizeForKeyboard() {
    val window = LocalContext.current.findActivity()?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.softInputMode
        @Suppress("DEPRECATION")
        window.setSoftInputMode(
            (before and WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE) or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        )
        onDispose { window.setSoftInputMode(before) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
