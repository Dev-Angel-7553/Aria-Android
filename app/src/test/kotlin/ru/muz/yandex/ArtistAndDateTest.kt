package ru.muz.yandex

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import ru.muz.player.ArtistMetadata

class ArtistAndDateTest {
    @Test
    fun preservesCollaboratorsWithoutSplittingPunctuationAndReadsPlaylistDates() = runBlocking {
        val client = YandexClient("token", OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(
                """{"result":{"tracks":[{"timestamp":"2026-10-31T12:00:00Z","track":{"id":"7","title":"Song","artists":[{"id":"1","name":"Tyler, The Creator"},{"id":"2","name":"A & B"},{"id":"1","name":"Tyler, The Creator"}]}}]}}""".toResponseBody()
            ).build()
        }.build())
        val playlist = YandexClient.Playlist("p", "1", "2", "", "List", "", null, 1, "")
        val track = client.playlistTracks(playlist).getOrThrow().single()
        assertEquals(listOf("1", "2"), track.artists.map { it.id })
        assertEquals("Tyler, The Creator, A & B", track.artist)
        assertEquals(1_793_448_000_000L, track.addedAtMs)
        val restored = ArtistMetadata.decode(ArtistMetadata.encode(track.artists))
        assertEquals(track.artists, restored)
        assertTrue(ArtistMetadata.decode("corrupted").isEmpty())
    }

    @Test fun artistPageMergesReleasesAndKeepsPopularOrder() = runBlocking {
        val client = YandexClient("test", OkHttpClient.Builder().addInterceptor { chain ->
            val json = when (chain.request().url.pathSegments.last()) {
                "brief-info" -> """{"artist":{"id":12,"name":"Duo","cover":{"uri":"images/%%"}},"popularTracks":[{"id":"7","title":"Hit"}],"albums":[{"id":1,"title":"LP"}],"similarArtists":[{"id":4,"name":"Other"}]}"""
                "direct-albums" -> """{"albums":[{"id":1,"title":"LP","year":2024},{"id":2,"title":"EP","type":"single"}]}"""
                else -> """{"tracks":[{"id":"8","title":"Second"},{"id":"7","title":"Hit"}]}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"result":$json}""".toResponseBody()).build()
        }.build())
        val page = client.artistPage(YandexClient.Artist("12","Duo", null, 0))
        assertEquals(listOf("7","8"), page.tracks.map { it.id })
        assertEquals(listOf("1","2"), page.releases.map { it.id })
        assertEquals("Other", page.similar.single().name)
        assertEquals("https://images/600x600", page.artist.coverUrl)
        assertEquals(2024, page.releases.first().year)
    }
}
