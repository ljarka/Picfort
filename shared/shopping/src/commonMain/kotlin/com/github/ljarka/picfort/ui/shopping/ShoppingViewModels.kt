package com.github.ljarka.picfort.ui.shopping

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.ljarka.picfort.core.model.FamilyMemberProvider
import com.github.ljarka.picfort.core.model.Receipt
import com.github.ljarka.picfort.core.model.ShoppingItem
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.model.pollEvery
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val LISTS_POLL_MILLIS = 60_000L
private const val LIST_POLL_MILLIS = 10_000L

/** Android extends it with the wishlist (T-042) and reminders. */
open class ShoppingListsViewModel(
    private val repository: ShoppingRepository,
    private val family: FamilyMemberProvider,
    private val server: PicfortServer,
    val archived: Boolean = false,
) : ViewModel() {
    private val extra = MutableStateFlow(ShoppingListsUi(isLoading = true))
    private val _state = MutableStateFlow(ShoppingListsUi(isLoading = true))
    val state: StateFlow<ShoppingListsUi> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(repository.lists, repository.offlineSince, extra) { _, since, ui ->
                ui.copy(
                    lists = if (archived) repository.archived() else repository.active(),
                    offlineSince = since?.asTime()?.takeIf { !archived },
                )
            }.collect { _state.value = it }
        }
        viewModelScope.launch { repository.messages.collect { msg -> extra.update { it.copy(message = msg) } } }
    }

    suspend fun keepFresh() {
        pollEvery(intervalMillis = LISTS_POLL_MILLIS) {
            refresh()
        }
    }

    fun refreshNow() {
        viewModelScope.launch { refresh() }
    }

    /** What a subclass loads together with the lists; it must not wait. */
    protected open fun refreshExtras() = Unit

    private suspend fun refresh() {
        if (!server.isConfigured) {
            extra.update { it.copy(configured = false, isLoading = false) }
            return
        }
        extra.update { it.copy(configured = true) }
        viewModelScope.launch { family.refresh() }
        refreshExtras()
        val error = repository.refresh(archived)
        val nothing = (if (archived) repository.archived() else repository.active()).isEmpty()
        extra.update {
            it.copy(
                isLoading = false,
                loadError = error?.message?.takeIf { nothing && repository.offlineSince.value == null },
            )
        }
    }

    suspend fun create(title: String): ShoppingList? = try {
        repository.create(title)
    } catch (e: PicfortServerException) {
        extra.update { it.copy(message = e.message) }
        null
    }

    fun messageShown() = extra.update { it.copy(message = null) }

    protected fun showMessage(message: String?) = extra.update { it.copy(message = message) }
}

/** One open list. Android extends it with the reminder. Without a [receiptReader] shop, date and total are typed. */
open class ShoppingListViewModel(
    private val repository: ShoppingRepository,
    private val family: FamilyMemberProvider,
    val listId: Long,
    private val receiptReader: ReceiptReader? = null,
) : ViewModel() {
    private val extra = MutableStateFlow(ShoppingListUi(myId = family.myId))
    private val _state = MutableStateFlow(ShoppingListUi(myId = family.myId))
    val state: StateFlow<ShoppingListUi> = _state.asStateFlow()

    /** Set after a delete, for the snackbar's Undo. */
    var undoable: ShoppingItem? = null
        private set

    private var pendingReceiptBytes: ByteArray? = null
    private val receiptBytesCache = mutableMapOf<Long, ByteArray>()

    init {
        viewModelScope.launch {
            val supported = receiptReader?.isSupported() == true
            extra.update { it.copy(aiSupported = supported) }
        }
        viewModelScope.launch {
            combine(
                repository.lists,
                repository.receipts,
                repository.offlineSince,
                family.members,
                extra,
            ) { lists, receiptsMap, since, members, ui ->
                val listReceipts = receiptsMap.values
                    .filter { it.listId == listId }
                    .sortedWith(compareByDescending<Receipt> { it.date }.thenByDescending { it.id })
                val activeLists = lists.values
                    .filter { !it.archived }
                    .sortedWith(compareByDescending<ShoppingList> { it.created }.thenByDescending { it.id })
                ui.copy(
                    list = lists[listId],
                    receipts = listReceipts,
                    activeLists = activeLists,
                    members = members,
                    offlineSince = since?.asTime(),
                )
            }.collect { _state.value = it }
        }
        viewModelScope.launch { repository.messages.collect { msg -> extra.update { it.copy(message = msg) } } }
        viewModelScope.launch { repository.refreshReceipts(listId) }
    }

    protected fun showMessage(message: String) = extra.update { it.copy(message = message) }

    suspend fun keepFresh() {
        // Polls start every LIST_POLL_MILLIS, request time included, so a change made on
        // another phone shows within that time (T-019), not that time plus the request.
        pollEvery(
            intervalMillis = LIST_POLL_MILLIS,
            minDelayMillis = 1_000L,
            includeRunTimeInInterval = true,
        ) {
            val error = repository.refreshList(listId)
            if (error is PicfortServerException.Gone) {
                extra.update { it.copy(loadError = "This list no longer exists") }
            } else if (error != null &&
                repository.lists.value[listId] == null
            ) {
                extra.update { it.copy(loadError = error.message) }
            }
        }
    }

    fun refreshNow() {
        viewModelScope.launch {
            repository.refreshList(listId)
            repository.refreshReceipts(listId)
        }
    }

    fun toggle(item: ShoppingItem) = repository.toggle(listId, item, family.myId)
    fun edit(item: ShoppingItem, text: String) = repository.edit(listId, item, text)
    fun add(text: String) = repository.addItem(listId, text)
    fun rename(title: String) = repository.rename(listId, title)
    fun archive(archived: Boolean) = repository.archive(listId, archived)
    fun uncheckAll() = repository.uncheckAll(listId)
    fun deleteChecked() = repository.deleteChecked(listId)
    fun deleteList() = repository.deleteList(listId)

    fun delete(item: ShoppingItem) {
        repository.delete(listId, item)
        undoable = item
        extra.update { it.copy(message = "Deleted \"${item.text}\"") }
    }

    fun undo() {
        undoable?.let { repository.restore(listId, it) }
        undoable = null
    }

    fun messageShown() {
        undoable = null
        pendingReceiptBytes = null
        extra.update { it.copy(message = null, canRetryReceiptUpload = false) }
    }

    /** [photo] makes the JPEG to send; what it throws is shown like a failed upload. */
    fun addReceipt(photo: suspend () -> ByteArray) {
        viewModelScope.launch {
            extra.update { it.copy(uploadingReceipt = true, canRetryReceiptUpload = false) }
            try {
                val bytes = photo()
                pendingReceiptBytes = bytes
                uploadBytes(bytes)
            } catch (e: PicfortServerException) {
                extra.update {
                    it.copy(
                        uploadingReceipt = false,
                        canRetryReceiptUpload = pendingReceiptBytes != null,
                        message = "Couldn't upload receipt: ${e.message}",
                    )
                }
            }
        }
    }

    fun retryReceiptUpload() {
        val bytes = pendingReceiptBytes ?: return
        viewModelScope.launch {
            extra.update { it.copy(uploadingReceipt = true, canRetryReceiptUpload = false) }
            try {
                uploadBytes(bytes)
            } catch (e: PicfortServerException) {
                extra.update {
                    it.copy(
                        uploadingReceipt = false,
                        canRetryReceiptUpload = true,
                        message = "Couldn't upload receipt: ${e.message}",
                    )
                }
            }
        }
    }

    private suspend fun uploadBytes(bytes: ByteArray) {
        val today = today().toString()
        val created = repository.uploadReceipt(bytes, date = today, listId = listId)
        pendingReceiptBytes = null
        receiptBytesCache[created.id] = bytes
        extra.update {
            it.copy(
                uploadingReceipt = false,
                canRetryReceiptUpload = false,
                openReceipt = created,
                receiptReadHint = null,
            )
        }
        if (extra.value.aiSupported) {
            readReceiptOnDevice(created, bytes)
        }
    }

    fun openReceipt(receipt: Receipt) = extra.update {
        it.copy(openReceipt = receipt, readingReceipt = false, receiptReadHint = null)
    }

    fun closeReceipt() = extra.update {
        it.copy(openReceipt = null, readingReceipt = false, receiptReadHint = null)
    }

    fun readReceiptAgain(receipt: Receipt) {
        if (!extra.value.aiSupported || extra.value.readingReceipt) return
        viewModelScope.launch {
            extra.update { it.copy(readingReceipt = true, receiptReadHint = null) }
            val bytes = receiptBytesCache[receipt.id] ?: runCatching {
                receipt.photoUrl?.let { receiptReader?.storedPhoto(it) }
            }.getOrNull()?.also { receiptBytesCache[receipt.id] = it }
            if (bytes == null) {
                extra.update {
                    it.copy(readingReceipt = false, receiptReadHint = "Couldn't read the receipt. Type the total.")
                }
                return@launch
            }
            readReceiptOnDevice(receipt, bytes)
        }
    }

    private suspend fun readReceiptOnDevice(receipt: Receipt, bytes: ByteArray) {
        extra.update { it.copy(readingReceipt = true, receiptReadHint = null) }
        val reading = receiptReader?.read(bytes)
        extra.update { ui ->
            val current = ui.openReceipt
            if (current?.id != receipt.id) return@update ui.copy(readingReceipt = false)
            val updated = if (reading != null) {
                current.copy(
                    shop = reading.shop ?: current.shop,
                    date = reading.date ?: current.date,
                    totalMinor = reading.totalMinor ?: current.totalMinor,
                )
            } else {
                current
            }
            val hint = if (reading?.totalMinor != null) {
                "Read on device. Check the total and save."
            } else {
                "Couldn't find the total. Type it."
            }
            ui.copy(openReceipt = updated, readingReceipt = false, receiptReadHint = hint)
        }
    }

    fun saveReceipt(
        receipt: Receipt,
        shop: String?,
        date: String,
        totalMinor: Long,
        payerId: String,
        targetListId: Long?,
    ) {
        viewModelScope.launch {
            extra.update { it.copy(savingReceipt = true) }
            try {
                repository.updateReceipt(receipt.id, shop, date, totalMinor, payerId, targetListId)
                repository.refreshReceipts(listId)
                extra.update { it.copy(savingReceipt = false, openReceipt = null) }
            } catch (e: PicfortServerException) {
                extra.update { it.copy(savingReceipt = false, message = "Couldn't save receipt: ${e.message}") }
            }
        }
    }

    fun deleteReceipt(receipt: Receipt) {
        viewModelScope.launch {
            extra.update { it.copy(savingReceipt = true) }
            try {
                repository.deleteReceipt(receipt.id)
                extra.update { it.copy(savingReceipt = false, openReceipt = null) }
            } catch (e: PicfortServerException) {
                extra.update { it.copy(savingReceipt = false, message = "Couldn't delete receipt: ${e.message}") }
            }
        }
    }
}
