package com.github.ljarka.picfort.collections

import com.github.ljarka.picfort.core.model.MapPhoto
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MapPhotosTest {
    private var markerCalls = 0
    private val searches = mutableListOf<MetadataSearchRequest>()
    private var tags = listOf(TagDto("t1", value = "ai/type/nature"), TagDto("t2", value = "ai/best/frame-worthy"))

    private val service = object : FakeCollectionsService() {
        override suspend fun mapMarkers(withPartners: Boolean): List<MapMarkerDto> {
            assertFalse(withPartners)
            markerCalls++
            return listOf(MapMarkerDto("a", 1.0, 2.0), MapMarkerDto("b", 3.0, 4.0), MapMarkerDto("c", 5.0, 6.0))
        }

        override suspend fun tags() = tags

        override suspend fun metadataSearch(body: MetadataSearchRequest): SearchResponse {
            searches += body
            val page = if (body.page ==
                1
            ) {
                SearchAssetsPage(listOf(SearchAssetDto("a")), "2")
            } else {
                SearchAssetsPage(listOf(SearchAssetDto("z")))
            }
            return SearchResponse(page)
        }
    }
    private val collections = CollectionsRepository({ service }, { error("unused") })

    private fun photos(vararg best: String) =
        MapPhotosRepository({ service }, collections, { "thumb/$it" }, { best.toSet() })

    @Test
    fun `only best photos with a location, in Immich's order`() = runTest {
        assertEquals(
            listOf(MapPhoto("a", 1.0, 2.0, "thumb/a"), MapPhoto("c", 5.0, 6.0, "thumb/c")),
            photos("c", "a", "no-location").best(),
        )
    }

    @Test
    fun `no best photos, nothing asked`() = runTest {
        assertEquals(emptyList<MapPhoto>(), photos().best())
        assertEquals(0, markerCalls)
    }

    @Test
    fun `best photos of one person come from every page`() = runTest {
        assertEquals(setOf("a", "z"), photos().bestIdsOf("ola"))
        assertEquals(listOf(1, 2), searches.map { it.page })
        assertEquals(listOf("ola"), searches.first().personIds)
        assertEquals(listOf("t2"), searches.first().tagIds)
    }

    @Test
    fun `without the best tag a person has none, not all their photos`() = runTest {
        tags = tags.take(1)
        assertEquals(emptySet<String>(), photos().bestIdsOf("ola"))
        assertEquals(0, searches.size)
    }

    @Test
    fun `the viewer pages through the tapped photos`() {
        val source = photos().viewerSource(listOf("c", "a"))
        assertEquals(listOf("c", "a"), collections.list(source).map { it.id })
    }

    @Test
    fun `reads Immich's markers`() {
        val body = """[{"id":"a","lat":1.5,"lon":2.5,"city":null,"state":null,"country":"Poland"}]"""
        val json = Json { ignoreUnknownKeys = true }
        assertEquals(listOf(MapMarkerDto("a", 1.5, 2.5)), json.decodeFromString<List<MapMarkerDto>>(body))
    }
}
