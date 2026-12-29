package com.github.ljarka.picfort.ui.shopping

import com.github.ljarka.picfort.core.model.Receipt
import com.github.ljarka.picfort.core.model.ShoppingItem
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.network.PicfortServerException
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.yield

/** The active lists as last seen online, kept on the phone for the shop (T-019). */
interface OfflineCopy {
    fun save(raw: String)

    /** (saved at, epoch millis; raw JSON), or null when there is none for this server and user. */
    fun load(): Pair<Long, String>?
}

/**
 * The family's shopping lists (T-019). Every change is shown at once and then sent; requests
 * for one list go out one at a time, in order. A failed change is undone by loading the list
 * again (or, offline, by restoring it) and reported on [messages].
 */
class ShoppingRepository(
    private val backend: ShoppingBackend,
    private val offline: OfflineCopy,
    private val scope: CoroutineScope,
) {
    private val all = MutableStateFlow<Map<Long, ShoppingList>>(emptyMap())
    val lists: StateFlow<Map<Long, ShoppingList>> = all.asStateFlow()

    private val _receipts = MutableStateFlow<Map<Long, Receipt>>(emptyMap())
    val receipts: StateFlow<Map<Long, Receipt>> = _receipts.asStateFlow()

    private val _offlineSince = MutableStateFlow<Long?>(null)

    /** When the offline copy shown was saved; null while online. Editing is off then. */
    val offlineSince: StateFlow<Long?> = _offlineSince.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages

    private val locks = MutableStateFlow<Map<Long, Mutex>>(emptyMap())

    /** How many changes of a list are on their way. */
    private val inFlight = MutableStateFlow<Map<Long, Int>>(emptyMap())

    /** Temporary (negative) item id -> the server's id, once the item is saved. */
    private val savedIds = MutableStateFlow<Map<Long, Long>>(emptyMap())
    private val nextTempId = MutableStateFlow(-1L)

    fun active(): List<ShoppingList> = all.value.values.filter { !it.archived }.newestFirst()
    fun archived(): List<ShoppingList> = all.value.values.filter { it.archived }.newestFirst()

    /** Loads the lists; offline, falls back to the copy on the phone. Null on success. */
    suspend fun refresh(archived: Boolean = false): PicfortServerException? = try {
        val (fresh, raw) = backend.lists(archived)
        all.update { current ->
            current.filterValues { it.archived != archived || isBusy(it.id) } +
                fresh.filter { !isBusy(it.id) }.associateBy { it.id }
        }
        _offlineSince.value = null
        if (!archived) offline.save(raw)
        null
    } catch (e: PicfortServerException) {
        if (e is PicfortServerException.Unreachable && !archived) useOfflineCopy()
        e
    }

    /** Polls one open list: nothing happens when it's unchanged or while changes are being sent. */
    suspend fun refreshList(id: Long): PicfortServerException? {
        if (isBusy(id)) return null
        val known = all.value[id]?.revision
        return try {
            val fetched = backend.list(id, known).list
            _offlineSince.value = null
            if (fetched != null && !isBusy(id)) {
                all.update { it + (id to fetched) }
                keepOfflineCopy()
            }
            null
        } catch (e: PicfortServerException.Gone) {
            all.update { it - id }
            e
        } catch (e: PicfortServerException) {
            if (e is PicfortServerException.Unreachable && all.value.isEmpty()) {
                useOfflineCopy()
            } else if (e is PicfortServerException.Unreachable) {
                _offlineSince.value =
                    _offlineSince.value ?: offline.load()?.first
            }
            e
        }
    }

    suspend fun create(title: String): ShoppingList {
        val list = backend.create(title)
        all.update { it + (list.id to list) }
        return list
    }

    fun addItem(listId: Long, text: String, position: Double? = null): Job {
        val list = all.value[listId] ?: return Job()
        val temp = ShoppingItem(
            id = nextTempId.getAndUpdate { it - 1L },
            text = text,
            position = position ?: ((list.items.filter { !it.checked }.maxOfOrNull { it.position } ?: 0.0) + 1.0),
        )
        return change(listId, { it.copy(items = it.items + temp) }) {
            val saved = backend.addItem(listId, text, temp.position)
            savedIds.update { it + (temp.id to saved.id) }
            replaceItem(listId, temp.id, saved)
        }
    }

    fun toggle(listId: Long, item: ShoppingItem, me: String): Job {
        val checked = !item.checked
        return change(listId, { list ->
            list.withItem(item.id) {
                it.copy(
                    checked = checked,
                    checkedBy = me.takeIf {
                        checked
                    },
                    checkedAt = Clock.System.now().toString().takeIf { checked },
                )
            }
        }) {
            replaceItem(listId, item.id, backend.updateItem(listId, idOf(item.id), checked = checked))
        }
    }

    /** An emptied text deletes the item. */
    fun edit(listId: Long, item: ShoppingItem, text: String): Job {
        if (text.isBlank()) return delete(listId, item)
        return change(listId, { list -> list.withItem(item.id) { it.copy(text = text) } }) {
            replaceItem(listId, item.id, backend.updateItem(listId, idOf(item.id), text = text))
        }
    }

    fun delete(listId: Long, item: ShoppingItem): Job =
        change(listId, { list -> list.copy(items = list.items.filter { it.id != item.id }) }) {
            backend.deleteItem(listId, idOf(item.id))
        }

    /** Undo of [delete]: the same text at the same place. */
    fun restore(listId: Long, item: ShoppingItem): Job = addItem(listId, item.text, item.position)

    fun rename(listId: Long, title: String) = listChange(listId, {
        it.copy(title = title)
    }) { backend.update(listId, title = title) }

    fun archive(listId: Long, archived: Boolean) =
        listChange(listId, { it.copy(archived = archived) }) { backend.update(listId, archived = archived) }

    fun uncheckAll(listId: Long) = listChange(listId, { list ->
        list.copy(items = list.items.map { it.copy(checked = false, checkedBy = null, checkedAt = null) })
    }) { backend.uncheckAll(listId) }

    fun deleteChecked(listId: Long) = listChange(listId, { list ->
        list.copy(items = list.items.filter { !it.checked })
    }) { backend.deleteChecked(listId) }

    fun deleteList(listId: Long): Job = change(listId, { null }) { backend.delete(listId) }

    // Helpers

    private fun isBusy(listId: Long) = listId in inFlight.value

    private fun lockOf(listId: Long): Mutex =
        locks.updateAndGet { if (listId in it) it else it + (listId to Mutex()) }.getValue(listId)

    /**
     * Saves what the phone knows now, so a later offline start shows the open list as it was
     * last seen, not as the lists grid last loaded it. Items not yet saved are left out.
     */
    private fun keepOfflineCopy() {
        if (_offlineSince.value != null) return
        val known = active().map { list -> list.copy(items = list.items.filter { it.id > 0 }) }
        offline.save(backend.encodeLists(known))
    }

    private fun useOfflineCopy() {
        val (savedAt, raw) = offline.load() ?: return
        val copy = runCatching { backend.decodeLists(raw) }.getOrNull() ?: return
        all.value = copy.associateBy { it.id }
        _offlineSince.value = savedAt
    }

    /** A change to the whole list whose answer is the list: kept unless more changes are queued. */
    private fun listChange(listId: Long, local: (ShoppingList) -> ShoppingList, remote: suspend () -> ShoppingList) =
        change(listId, local) {
            val fresh = remote()
            if (inFlight.value[listId] == 1) all.update { it + (listId to fresh) }
        }

    /** [local] null removes the list. */
    private fun change(listId: Long, local: (ShoppingList) -> ShoppingList?, remote: suspend () -> Unit): Job {
        val before = all.value[listId] ?: return Job()
        all.update { lists ->
            val after = local(before)
            if (after == null) lists - listId else lists + (listId to after)
        }
        inFlight.update { it + (listId to (it[listId] ?: 0) + 1) }
        // Undispatched: the lock is queued for here and now, so changes to a list reach the server
        // in the order they were made (a toggle of a new item after its add). The work itself
        // continues on the scope's dispatcher after yield().
        return scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val lock = lockOf(listId)
                lock.lock()
                try {
                    yield()
                    remote()
                } finally {
                    lock.unlock()
                }
                keepOfflineCopy()
            } catch (e: PicfortServerException) {
                undo(listId, before, e)
            } finally {
                inFlight.update {
                    val left = (it[listId] ?: 0) - 1
                    if (left > 0) it + (listId to left) else it - listId
                }
            }
        }
    }

    private suspend fun undo(listId: Long, before: ShoppingList, error: PicfortServerException) {
        if (error is PicfortServerException.Gone) {
            // Someone else deleted the item or the list: show the server's version quietly.
            runCatching { backend.list(listId).list }.onSuccess { fresh ->
                if (fresh != null) {
                    all.update { it + (listId to fresh) }
                } else {
                    all.update { it - listId }
                }
            }.onFailure { all.update { it - listId } }
            return
        }
        val fresh = runCatching { backend.list(listId).list }.getOrNull()
        all.update { it + (listId to (fresh ?: before)) }
        _messages.tryEmit("Couldn't save the change: ${error.message}")
    }

    private fun idOf(id: Long): Long = if (id < 0) savedIds.value[id] ?: id else id

    private fun replaceItem(listId: Long, oldId: Long, saved: ShoppingItem) {
        all.update { lists ->
            val list = lists[listId] ?: return@update lists
            lists +
                (listId to list.copy(items = list.items.map { if (it.id == oldId || it.id == saved.id) saved else it }))
        }
    }

    private fun ShoppingList.withItem(id: Long, change: (ShoppingItem) -> ShoppingItem) =
        copy(items = items.map { if (it.id == id) change(it) else it })

    private fun Collection<ShoppingList>.newestFirst() =
        sortedWith(compareByDescending<ShoppingList> { it.created }.thenByDescending { it.id })

    // Receipts (T-021)

    suspend fun refreshReceipts(listId: Long): PicfortServerException? = try {
        val loaded = backend.receipts(listId = listId)
        _receipts.update { current ->
            current.filterValues { it.listId != listId } + loaded.associateBy { it.id }
        }
        null
    } catch (e: PicfortServerException) {
        e
    }

    suspend fun uploadReceipt(photo: ByteArray, date: String, listId: Long?, payerId: String? = null): Receipt {
        val created = backend.uploadReceipt(photo, date, listId, payerId)
        _receipts.update { it + (created.id to created) }
        return created
    }

    suspend fun updateReceipt(
        id: Long,
        shop: String?,
        date: String,
        totalMinor: Long,
        payerId: String,
        listId: Long?,
    ): Receipt {
        val trimmedShop = shop?.trim()?.takeIf { it.isNotEmpty() }
        val updated = backend.updateReceipt(
            id = id,
            shop = trimmedShop,
            date = date,
            totalMinor = totalMinor,
            payerId = payerId,
            listId = listId,
            clearShop = trimmedShop == null,
            clearList = listId == null,
        )
        _receipts.update { it + (updated.id to updated) }
        return updated
    }

    suspend fun deleteReceipt(id: Long) {
        backend.deleteReceipt(id)
        _receipts.update { it - id }
    }

    suspend fun spending(fromMonth: String, toMonth: String): SpendingSummary = backend.spending(fromMonth, toMonth)

    suspend fun receiptsForMonth(month: String): List<Receipt> {
        val loaded = backend.receipts(month = month)
        _receipts.update { current -> current + loaded.associateBy { it.id } }
        return loaded
    }
}
