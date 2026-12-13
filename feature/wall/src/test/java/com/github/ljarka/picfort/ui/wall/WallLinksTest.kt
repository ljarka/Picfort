package com.github.ljarka.picfort.ui.wall

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Links, reels and GIFs on wall posts (T-147). */
class WallLinksTest {

    @Test
    fun `finds urls like the server, without sentence punctuation`() {
        val text = "Zobacz (https://example.com/a?b=1). I http://x.pl!"
        assertEquals(listOf("https://example.com/a?b=1", "http://x.pl"), urlsIn(text).map { text.substring(it) })
        assertEquals("https://example.com/a?b=1", firstUrl(text))
        assertNull(firstUrl("bez linku"))
        assertNull(firstUrl(null))
    }

    @Test
    fun `domain without www and removing the link being written`() {
        assertEquals("instagram.com", linkDomain("https://www.instagram.com/reel/Cx1/"))
        assertEquals("wikipedia.org", linkDomain("https://m.wikipedia.org/wiki/Tatry"))
        assertEquals("Patrz tutaj", withoutUrl("Patrz https://x.pl/a tutaj", "https://x.pl/a"))
        assertEquals("", withoutUrl("https://x.pl", "https://x.pl"))
    }

    @Test
    fun `youtube videos are wide, shorts and reels are tall`() {
        assertTrue(isWideVideoUrl("https://youtu.be/abc?si=x"))
        assertTrue(isWideVideoUrl("https://www.youtube.com/watch?v=abc"))
        assertTrue(isWideVideoUrl("https://m.youtube.com/watch?v=abc"))
        assertFalse(isWideVideoUrl("https://www.youtube.com/shorts/abc"))
        assertFalse(isWideVideoUrl("https://www.instagram.com/reel/Cx1/"))
        assertFalse(isWideVideoUrl("https://www.tiktok.com/@a/video/1"))
        assertFalse(isWideVideoUrl("not a url"))
    }

    @Test
    fun `gif files are recognised by their header`() {
        assertTrue(isGif("GIF89a...".toByteArray()))
        assertTrue(isGif("GIF87a".toByteArray()))
        assertFalse(isGif(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertFalse(isGif(ByteArray(2)))
        assertEquals(3, "abcdef".byteInputStream().readUpTo(3).size)
    }

    @Test
    fun `parses the link preview, reels are videos, the image is resolved on the server`() {
        val json = Json { ignoreUnknownKeys = true }
        fun post(link: String) = json.decodeFromString<WallPostDto>(
            """{"id":1,"author_id":"mama","author":"Mama","text":"x","created":"2026-12-09T12:00:00Z","link":$link}""",
        ).toPost("http://server:5000".toHttpUrl())

        val reel = post(
            """{"url":"https://www.instagram.com/reel/Cx1/","title":"Reel on Instagram","site":"Instagram",
               "kind":"video","image_url":"/wall/photo/abc.jpg"}""",
        ).link!!
        assertTrue(reel.isVideo)
        assertEquals("http://server:5000/wall/photo/abc.jpg", reel.imageUrl)
        assertEquals("Instagram", reel.site)

        val plain = post("""{"url":"https://kuchnia.example.com/p","title":null,"site":null,"kind":"page"}""").link!!
        assertFalse(plain.isVideo)
        assertEquals("kuchnia.example.com", plain.site)
        assertNull(plain.title)
        assertNull(plain.imageUrl)

        assertNull(post("null").link)
    }
}
