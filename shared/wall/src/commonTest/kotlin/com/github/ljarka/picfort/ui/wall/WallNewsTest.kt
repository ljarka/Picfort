package com.github.ljarka.picfort.ui.wall

import com.github.ljarka.picfort.core.network.PicfortServerException
import com.github.ljarka.picfort.core.server.PicfortServer
import com.github.ljarka.picfort.core.server.ServerReply
import com.github.ljarka.picfort.core.server.ServerRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

private const val REACTIONS = """{"items":[
    {"post_id":7,"text":"Las","at":"2026-12-27T10:00:00Z","by":"Tata","emoji":"🎉"}]}"""
private const val COMMENTS = """{"items":[
    {"id":1,"post_id":7,"post_text":"Las","by":"Tata","text":"Super","at":"2026-12-27T10:01:00Z"},
    {"id":2,"post_id":7,"post_text":"Las","by":"Ola","text":"Ładnie","at":"2026-12-27T10:02:00Z"},
    {"id":3,"post_id":8,"has_photo":true,"by":"Ola","text":"Gdzie to?","at":"2026-12-27T10:03:00Z"}]}"""

/** News of my posts: who gets a notification, and from when the next check asks. */
class WallNewsTest {
    /** Null answers like a server without connection. */
    private val answers = mutableMapOf<String, String?>("first-reactions" to REACTIONS, "new-comments" to COMMENTS)
    private val saved = mutableMapOf<String, String>()
    private val shown = mutableListOf<String>()

    private val server = object : PicfortServer {
        override val isConfigured = true

        override fun resolve(path: String) = path

        override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply =
            ServerReply(200, answers[request.path.last()] ?: throw notFound(), etag = null)
    }
    private val cursor = object : WallNewsCursor {
        override fun since(userId: String) = saved[userId]

        override fun save(userId: String, since: String) {
            saved[userId] = since
        }
    }
    private val alerts = object : WallNewsAlerts {
        override fun showReaction(item: ReactionNotification) {
            shown += "${item.postId} ${item.title}"
        }

        override fun showComments(item: ReactionNotification) {
            shown += "${item.postId} ${item.title}"
        }
    }
    private val news = WallNews(WallApi(server, Json { ignoreUnknownKeys = true }), cursor, alerts, "mama")
    private val now = Instant.parse("2026-12-27T09:00:00.5Z")

    @Test
    fun `the first run is silent and starts now`() = runTest {
        news.check(now = now)
        assertEquals(emptyList(), shown)
        assertEquals(mapOf("mama" to "2026-12-27T09:00:00Z", "comments:mama" to "2026-12-27T09:00:00Z"), saved)
    }

    @Test
    fun `one notification per post and the next check goes on from the newest`() = runTest {
        news.check(now = now)
        news.check(now = now)
        assertEquals(
            listOf("7 Tata reacted 🎉", "7 2 new comments on „Las”", "8 Ola commented on your photo"),
            shown,
        )
        assertEquals(mapOf("mama" to "2026-12-27T10:00:00Z", "comments:mama" to "2026-12-27T10:03:00Z"), saved)
    }

    @Test
    fun `a failed check keeps its cursor and doesn't stop the other one`() = runTest {
        news.check(now = now)
        answers["first-reactions"] = null
        news.check(now = now)
        assertEquals(2, shown.size)
        assertEquals("2026-12-27T09:00:00Z", saved["mama"])
        assertEquals("2026-12-27T10:03:00Z", saved["comments:mama"])
    }

    @Test
    fun `a post on the screen brings no notification then or later`() = runTest {
        news.check(now = now)
        news.check(onScreen = setOf(7), now = now)
        assertEquals(listOf("8 Ola commented on your photo"), shown)
        assertEquals("2026-12-27T10:03:00Z", saved["comments:mama"])
    }

    @Test
    fun `overlapping checks wait for each other and never notify twice`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val gatedServer = object : PicfortServer {
            override val isConfigured = true
            override fun resolve(path: String) = path
            override suspend fun call(request: ServerRequest, notFound: () -> PicfortServerException): ServerReply {
                gate.await()
                val since = request.query["since"].orEmpty()
                val body = when (request.path.last()) {
                    "first-reactions" -> if (since >= "2026-12-27T10:00:00Z") """{"items":[]}""" else REACTIONS
                    "new-comments" -> if (since >= "2026-12-27T10:03:00Z") """{"items":[]}""" else COMMENTS
                    else -> throw notFound()
                }
                return ServerReply(200, body, etag = null)
            }
        }
        val gatedNews = WallNews(WallApi(gatedServer, Json { ignoreUnknownKeys = true }), cursor, alerts, "mama")
        gatedNews.check(now = now)
        val first = async { gatedNews.check(onScreen = setOf(7), now = now) }
        val second = async { gatedNews.check(now = now) }
        gate.complete(Unit)
        awaitAll(first, second)
        assertEquals(listOf("8 Ola commented on your photo"), shown)
    }
}
