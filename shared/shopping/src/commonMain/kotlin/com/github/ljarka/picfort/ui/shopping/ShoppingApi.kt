package com.github.ljarka.picfort.ui.shopping

import com.github.ljarka.picfort.core.model.Receipt
import com.github.ljarka.picfort.core.model.ShoppingItem
import com.github.ljarka.picfort.core.model.ShoppingList
import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PhotoForm
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerMethod.DELETE
import com.github.ljarka.picfort.core.server.ServerMethod.GET
import com.github.ljarka.picfort.core.server.ServerMethod.PATCH
import com.github.ljarka.picfort.core.server.ServerMethod.POST
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class ShoppingItemDto(
    val id: Long,
    val text: String,
    val checked: Boolean = false,
    val position: Double = 0.0,
    @SerialName("checked_by") val checkedBy: String? = null,
    @SerialName("checked_at") val checkedAt: String? = null,
    @SerialName("created_by") val createdBy: String = "",
) {
    fun toItem() = ShoppingItem(id, text, checked, position, checkedBy, checkedAt, createdBy)
}

@Serializable
data class ShoppingListDto(
    val id: Long,
    val title: String,
    val archived: Boolean = false,
    val revision: Long = 1,
    @SerialName("created_by") val createdBy: String = "",
    val created: String = "",
    val items: List<ShoppingItemDto> = emptyList(),
) {
    fun toList() = ShoppingList(id, title, archived, revision, createdBy, created, items.map { it.toItem() })
}

private fun ShoppingItem.toDto() = ShoppingItemDto(id, text, checked, position, checkedBy, checkedAt, createdBy)

private fun ShoppingList.toDto() = ShoppingListDto(
    id,
    title,
    archived,
    revision,
    createdBy,
    created,
    items.map {
        it.toDto()
    },
)

@Serializable
data class ReceiptDto(
    val id: Long,
    @SerialName("list_id") val listId: Long? = null,
    @SerialName("photo_url") val photoUrl: String? = null,
    val shop: String? = null,
    val date: String,
    @SerialName("total_minor") val totalMinor: Long? = null,
    val currency: String = "PLN",
    @SerialName("payer_id") val payerId: String = "",
    val status: String = "manual",
    @SerialName("read_error") val readError: String? = null,
    @SerialName("created_by") val createdBy: String = "",
    val created: String = "",
    val updated: String = "",
) {
    fun toReceipt(resolve: (String) -> String?) = Receipt(
        id = id,
        listId = listId,
        photoUrl = photoUrl?.let(resolve),
        shop = shop,
        date = date,
        totalMinor = totalMinor,
        currency = currency,
        payerId = payerId,
        status = status,
        readError = readError,
        createdBy = createdBy,
        created = created,
        updated = updated,
    )
}

@Serializable
private data class ShopSpendingDto(val shop: String? = null, @SerialName("total_minor") val totalMinor: Long = 0L) {
    fun toDomain() = ShopSpending(shop = shop, totalMinor = totalMinor)
}

@Serializable
private data class PayerSpendingDto(
    @SerialName("payer_id") val payerId: String = "",
    @SerialName("total_minor") val totalMinor: Long = 0L,
) {
    fun toDomain() = PayerSpending(payerId = payerId, totalMinor = totalMinor)
}

@Serializable
private data class SpendingMonthDto(
    val month: String,
    @SerialName("total_minor") val totalMinor: Long = 0L,
    @SerialName("receipt_count") val receiptCount: Int = 0,
    @SerialName("unconfirmed_count") val unconfirmedCount: Int = 0,
    @SerialName("missing_total_count") val missingTotalCount: Int = 0,
    @SerialName("by_shop") val byShop: List<ShopSpendingDto> = emptyList(),
    @SerialName("by_payer") val byPayer: List<PayerSpendingDto> = emptyList(),
) {
    fun toDomain() = SpendingMonth(
        month = month,
        totalMinor = totalMinor,
        receiptCount = receiptCount,
        unconfirmedCount = unconfirmedCount,
        missingTotalCount = missingTotalCount,
        byShop = byShop.map { it.toDomain() },
        byPayer = byPayer.map { it.toDomain() },
    )
}

@Serializable
private data class SpendingDto(val currency: String = "PLN", val months: List<SpendingMonthDto> = emptyList()) {
    fun toDomain() = SpendingSummary(currency = currency, months = months.map { it.toDomain() })
}

/** A list fetched with If-None-Match: null when it hasn't changed (304). */
data class ListFetch(val list: ShoppingList?)

/** What [ShoppingRepository] needs from the server; faked in tests. */
interface ShoppingBackend {
    /** The lists and the raw JSON (kept as the offline copy). */
    suspend fun lists(archived: Boolean = false): Pair<List<ShoppingList>, String>
    suspend fun list(id: Long, knownRevision: Long? = null): ListFetch
    suspend fun create(title: String): ShoppingList
    suspend fun update(id: Long, title: String? = null, archived: Boolean? = null): ShoppingList
    suspend fun delete(id: Long)
    suspend fun uncheckAll(id: Long): ShoppingList
    suspend fun deleteChecked(id: Long): ShoppingList
    suspend fun addItem(listId: Long, text: String, position: Double?): ShoppingItem
    suspend fun updateItem(listId: Long, itemId: Long, text: String? = null, checked: Boolean? = null): ShoppingItem
    suspend fun deleteItem(listId: Long, itemId: Long)
    suspend fun receipts(listId: Long? = null, month: String? = null): List<Receipt>
    suspend fun uploadReceipt(photo: ByteArray, date: String, listId: Long? = null, payerId: String? = null): Receipt
    suspend fun updateReceipt(
        id: Long,
        shop: String? = null,
        date: String? = null,
        totalMinor: Long? = null,
        payerId: String? = null,
        listId: Long? = null,
        clearShop: Boolean = false,
        clearList: Boolean = false,
    ): Receipt
    suspend fun deleteReceipt(id: Long)
    suspend fun spending(fromMonth: String, toMonth: String): SpendingSummary
    fun decodeLists(raw: String): List<ShoppingList>
    fun encodeLists(lists: List<ShoppingList>): String
}

/** Shopping lists (T-018), receipts and spending (T-020) on the Picfort server. */
class ShoppingApi(private val server: PicfortServer, private val json: Json) : ShoppingBackend {

    override suspend fun lists(archived: Boolean): Pair<List<ShoppingList>, String> {
        val query = if (archived) mapOf("archived" to "1") else emptyMap()
        val raw = call(ServerRequest(GET, LISTS, query))
        return decodeLists(raw) to raw
    }

    override fun decodeLists(raw: String): List<ShoppingList> =
        json.decodeFromString<List<ShoppingListDto>>(raw).map { it.toList() }

    override fun encodeLists(lists: List<ShoppingList>): String = json.encodeToString(lists.map { it.toDto() })

    override suspend fun list(id: Long, knownRevision: Long?): ListFetch {
        val known = knownRevision?.let { "\"$id-$it\"" }
        val reply = server.call(ServerRequest(GET, list(id), ifNoneMatch = known), notFound(id))
        return ListFetch(if (reply.code == 304) null else json.decodeFromString<ShoppingListDto>(reply.body).toList())
    }

    override suspend fun create(title: String) =
        listCall(ServerRequest(POST, LISTS, json = "${buildJsonObject { put("title", title) }}"))

    override suspend fun update(id: Long, title: String?, archived: Boolean?): ShoppingList {
        val body = buildJsonObject {
            title?.let { put("title", it) }
            archived?.let { put("archived", it) }
        }
        return listCall(ServerRequest(PATCH, list(id), json = "$body"), id)
    }

    override suspend fun delete(id: Long) {
        call(ServerRequest(DELETE, list(id)), id)
    }

    override suspend fun uncheckAll(id: Long) =
        listCall(ServerRequest(POST, list(id) + "uncheck-all", json = NOTHING), id)

    override suspend fun deleteChecked(id: Long) =
        listCall(ServerRequest(POST, list(id) + "delete-checked", json = NOTHING), id)

    override suspend fun addItem(listId: Long, text: String, position: Double?): ShoppingItem {
        val body = buildJsonObject {
            put("text", text)
            position?.let { put("position", it) }
        }
        return itemCall(ServerRequest(POST, list(listId) + "items", json = "$body"), listId)
    }

    override suspend fun updateItem(listId: Long, itemId: Long, text: String?, checked: Boolean?): ShoppingItem {
        val body = buildJsonObject {
            text?.let { put("text", it) }
            checked?.let { put("checked", it) }
        }
        return itemCall(ServerRequest(PATCH, item(listId, itemId), json = "$body"), listId)
    }

    override suspend fun deleteItem(listId: Long, itemId: Long) {
        call(ServerRequest(DELETE, item(listId, itemId)), listId)
    }

    override suspend fun receipts(listId: Long?, month: String?): List<Receipt> {
        val query = buildMap {
            listId?.let { put("list_id", "$it") }
            month?.let { put("month", it) }
        }
        val raw = server.call(ServerRequest(GET, RECEIPTS, query), ::noReceipts).body
        return json.decodeFromString<List<ReceiptDto>>(raw).map { it.toReceipt(server::resolve) }
    }

    override suspend fun uploadReceipt(photo: ByteArray, date: String, listId: Long?, payerId: String?): Receipt {
        val fields = buildMap {
            put("date", date)
            listId?.let { put("list_id", "$it") }
            payerId?.let { put("payer_id", it) }
        }
        return receiptCall(ServerRequest(POST, RECEIPTS, form = PhotoForm(fields, photo)), ::noReceipts)
    }

    override suspend fun updateReceipt(
        id: Long,
        shop: String?,
        date: String?,
        totalMinor: Long?,
        payerId: String?,
        listId: Long?,
        clearShop: Boolean,
        clearList: Boolean,
    ): Receipt {
        val body = buildJsonObject {
            when {
                clearShop -> put("shop", JsonNull)
                shop != null -> put("shop", shop)
            }
            date?.let { put("date", it) }
            totalMinor?.let { put("total_minor", it) }
            payerId?.let { put("payer_id", it) }
            when {
                clearList -> put("list_id", JsonNull)
                listId != null -> put("list_id", listId)
            }
        }
        return receiptCall(ServerRequest(PATCH, RECEIPTS + "$id", json = "$body"), ::receiptGone)
    }

    override suspend fun deleteReceipt(id: Long) {
        server.call(ServerRequest(DELETE, RECEIPTS + "$id"), ::receiptGone)
    }

    override suspend fun spending(fromMonth: String, toMonth: String): SpendingSummary {
        val request = ServerRequest(GET, listOf("spending"), mapOf("from" to fromMonth, "to" to toMonth))
        val raw = server.call(request) { PicfortServerException.Outdated("spending") }.body
        return json.decodeFromString<SpendingDto>(raw).toDomain()
    }

    private fun list(id: Long) = LISTS + "$id"
    private fun item(listId: Long, itemId: Long) = list(listId) + "items" + "$itemId"

    private fun noReceipts() = PicfortServerException.Outdated("receipts")
    private fun receiptGone() = PicfortServerException.Gone("This receipt no longer exists")

    private fun notFound(listId: Long?) = {
        if (listId == null) {
            PicfortServerException.Outdated("shopping lists")
        } else {
            PicfortServerException.Gone("This list or item no longer exists")
        }
    }

    private suspend fun call(request: ServerRequest, listId: Long? = null) = server.call(request, notFound(listId)).body

    private suspend fun listCall(request: ServerRequest, listId: Long? = null) =
        json.decodeFromString<ShoppingListDto>(call(request, listId)).toList()

    private suspend fun itemCall(request: ServerRequest, listId: Long) =
        json.decodeFromString<ShoppingItemDto>(call(request, listId)).toItem()

    private suspend fun receiptCall(request: ServerRequest, notFound: () -> PicfortServerException) =
        json.decodeFromString<ReceiptDto>(server.call(request, notFound).body).toReceipt(server::resolve)

    private companion object {
        val LISTS = listOf("lists")
        val RECEIPTS = listOf("receipts")
        const val NOTHING = "{}"
    }
}
