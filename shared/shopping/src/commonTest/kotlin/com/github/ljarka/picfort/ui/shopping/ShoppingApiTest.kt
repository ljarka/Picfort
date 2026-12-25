package com.github.ljarka.picfort.ui.shopping

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

/** Remembers what was asked and always gives the same answer. */
private class RecordingServer(private val answer: String, private val code: Int = 200) : PicfortServer {
    val sent = mutableListOf<String>()
    var nothingThere = false

    override val isConfigured = true

    override fun resolve(path: String) = "http://home$path"

    override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
        val body = request.json ?: request.form?.let { "${it.fields} ${it.jpeg.decodeToString()}" }
        val known = request.ifNoneMatch?.let { " unless $it" }.orEmpty()
        sent += "${request.method} /${request.path.joinToString("/")} ${request.query} $body$known"
        if (nothingThere) throw notFound()
        return ServerReply(code, answer, etag = null)
    }
}

private const val MILK = """{"id":10,"text":"Milk","checked":true,"position":1.5,"checked_by":"tata"}"""
private const val LIST = """{"id":1,"title":"Biedronka","revision":4,"created_by":"mama","items":[$MILK],"new":1}"""
private const val RECEIPT = """{"id":5,"list_id":1,"photo_url":"/receipts/photo/a.jpg","date":"2026-11-15",
"total_minor":8410,"payer_id":"mama","status":"confirmed"}"""

/** What the server gets and how its answers are read. */
class ShoppingApiTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun listsHaveTheirMethodPathAndJson() = runTest {
        val server = RecordingServer(LIST)
        val api = ShoppingApi(server, json)
        val list = api.create("Biedronka")
        api.update(1, title = "Lidl")
        api.update(1, archived = true)
        api.uncheckAll(1)
        api.deleteChecked(1)
        api.delete(1)
        assertEquals(
            listOf(
                """POST /lists {} {"title":"Biedronka"}""",
                """PATCH /lists/1 {} {"title":"Lidl"}""",
                """PATCH /lists/1 {} {"archived":true}""",
                "POST /lists/1/uncheck-all {} {}",
                "POST /lists/1/delete-checked {} {}",
                "DELETE /lists/1 {} null",
            ),
            server.sent,
        )
        assertEquals("mama", list.createdBy)
        assertEquals("tata", list.checked.single().checkedBy)
    }

    @Test
    fun itemsHaveTheirMethodPathAndJson() = runTest {
        val server = RecordingServer(MILK)
        val api = ShoppingApi(server, json)
        api.addItem(1, "Milk", position = 1.5)
        api.addItem(1, "Milk", position = null)
        api.updateItem(1, 10, text = "Oat milk")
        api.updateItem(1, 10, checked = false)
        api.deleteItem(1, 10)
        assertEquals(
            listOf(
                """POST /lists/1/items {} {"text":"Milk","position":1.5}""",
                """POST /lists/1/items {} {"text":"Milk"}""",
                """PATCH /lists/1/items/10 {} {"text":"Oat milk"}""",
                """PATCH /lists/1/items/10 {} {"checked":false}""",
                "DELETE /lists/1/items/10 {} null",
            ),
            server.sent,
        )
    }

    @Test
    fun theOfflineCopyIsTheAnswerItself() = runTest {
        val server = RecordingServer("[$LIST]")
        val api = ShoppingApi(server, json)
        val (lists, raw) = api.lists()
        api.lists(archived = true)
        assertEquals(listOf("GET /lists {} null", "GET /lists {archived=1} null"), server.sent)
        assertEquals("[$LIST]", raw)
        assertEquals(lists, api.decodeLists(raw))
        assertEquals(lists, api.decodeLists(api.encodeLists(lists)))
    }

    @Test
    fun anOpenListIsAskedForOnlyWhenItChanged() = runTest {
        val changed = RecordingServer(LIST)
        assertEquals(4, ShoppingApi(changed, json).list(1).list?.revision)
        assertEquals(listOf("GET /lists/1 {} null"), changed.sent)
        val same = RecordingServer("", code = 304)
        assertNull(ShoppingApi(same, json).list(1, knownRevision = 4).list)
        assertEquals(listOf("GET /lists/1 {} null unless \"1-4\""), same.sent)
    }

    @Test
    fun receiptsHaveTheirMethodPathAndBody() = runTest {
        val server = RecordingServer(RECEIPT)
        val api = ShoppingApi(server, json)
        val receipt = api.uploadReceipt("JPEG".encodeToByteArray(), "2026-11-15", listId = 1)
        api.uploadReceipt("JPEG".encodeToByteArray(), "2026-11-15", payerId = "tata")
        api.updateReceipt(5, shop = "Lidl", date = "2026-11-16", totalMinor = 8410, payerId = "tata", listId = 2)
        api.updateReceipt(5, clearShop = true, clearList = true)
        api.deleteReceipt(5)
        assertEquals(
            listOf(
                "POST /receipts {} {date=2026-11-15, list_id=1} JPEG",
                "POST /receipts {} {date=2026-11-15, payer_id=tata} JPEG",
                """PATCH /receipts/5 {} {"shop":"Lidl","date":"2026-11-16","total_minor":8410,""" +
                    """"payer_id":"tata","list_id":2}""",
                """PATCH /receipts/5 {} {"shop":null,"list_id":null}""",
                "DELETE /receipts/5 {} null",
            ),
            server.sent,
        )
        assertEquals("http://home/receipts/photo/a.jpg", receipt.photoUrl)
        assertEquals(8410, receipt.totalMinor)
    }

    @Test
    fun receiptsAndSpendingAreAskedForByMonth() = runTest {
        val receipts = RecordingServer("[$RECEIPT]")
        ShoppingApi(receipts, json).receipts(listId = 1)
        ShoppingApi(receipts, json).receipts(month = "2026-11")
        assertEquals(listOf("GET /receipts {list_id=1} null", "GET /receipts {month=2026-11} null"), receipts.sent)
        val spending = RecordingServer(
            """{"currency":"PLN","months":[{"month":"2026-11","total_minor":8410,"receipt_count":1,
"by_shop":[{"shop":null,"total_minor":8410}],"by_payer":[{"payer_id":"mama","total_minor":8410}]}]}""",
        )
        val month = ShoppingApi(spending, json).spending("2026-06", "2026-11").months.single()
        assertEquals(listOf("GET /spending {from=2026-06, to=2026-11} null"), spending.sent)
        assertEquals(listOf(ShopSpending(null, 8410)), month.byShop)
        assertEquals(listOf(PayerSpending("mama", 8410)), month.byPayer)
    }

    @Test
    fun aMissingListIsGoneAndMissingListsMeanAnOldServer() = runTest {
        val api = ShoppingApi(RecordingServer(LIST).apply { nothingThere = true }, json)
        assertFailsWith<PicfortServerException.Outdated> { api.lists() }
        assertFailsWith<PicfortServerException.Outdated> { api.receipts() }
        assertFailsWith<PicfortServerException.Outdated> { api.spending("2026-06", "2026-11") }
        assertFailsWith<PicfortServerException.Gone> { api.list(1) }
        assertFailsWith<PicfortServerException.Gone> { api.deleteReceipt(5) }
    }
}
