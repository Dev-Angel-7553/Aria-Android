package ru.muz.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.muz.settings.AppSettings
import ru.muz.settings.AppTab
import ru.muz.yandex.YandexClient

class AriaWaveTest {
    @Test fun smartMixRespectsArtistAndDuration() {
        val songs = listOf(track("1", "Дора"), track("2","B"), track("3","Дора")).map { it.copy(durationMs = 120000) }
        val mix = smartMix("«Дора» на 3 минуты", songs, emptySet(), emptySet(), emptyMap(), emptyMap())
        assertEquals(listOf("Дора"), mix.map { it.artist })
    }

    @Test fun energyExcludesUnknownAndSlowTracks() {
        val songs = listOf(track("1:3", "A"), track("2","B"), track("3","C"))
        val result = makeAriaWave(songs, emptySet(), emptySet(), emptySet(), null, false,
            AriaWaveMode.ENERGY, analysis = mapOf("1" to 12001, "2" to 9001))
        assertEquals(listOf("1:3"), result.map { it.id })
    }

    @Test
    fun betaTabIsOffByDefault() {
        assertFalse(AppTab.ARIA_WAVE in AppSettings().tabs)
    }

    @Test
    fun mixFiltersDuplicatesAndSeparatesArtists() {
        val result = makeAriaWave(
            tracks = listOf(track("1:1", "A"), track("1:2", "A"), track("2", "A"), track("3", "B"), track("4", "C")),
            recent = emptySet(), previous = emptySet(), saved = emptySet(), available = null,
            hideExplicit = false, mode = AriaWaveMode.MIX, random = Random(5),
        )
        assertEquals(4, result.size)
        assertEquals(4, result.map { it.id.substringBefore(':') }.toSet().size)
        assertTrue(result.zipWithNext().all { (first, second) -> first.artist != second.artist })
    }

    @Test
    fun modesRespectRecentHistoryAndOfflineAvailability() {
        val tracks = listOf(track("1", "A"), track("2", "B"), track("3", "C", explicit = true))
        val rediscover = makeAriaWave(
            tracks, recent = setOf("1:10"), previous = emptySet(), saved = setOf("1"),
            available = null, hideExplicit = true, mode = AriaWaveMode.REDISCOVER,
        )
        val offline = makeAriaWave(
            tracks, recent = emptySet(), previous = emptySet(), saved = setOf("1", "3"),
            available = setOf("1", "2", "3"), hideExplicit = true, mode = AriaWaveMode.OFFLINE,
        )
        assertEquals(listOf("2"), rediscover.map { it.id })
        assertEquals(listOf("1"), offline.map { it.id })
    }

    @Test fun newMixPrefersUnseenRecordingsEvenIfRecentlyPlayed() {
        val tracks = (1..60).map { track("$it:10", "Artist $it") }
        val mix = makeAriaWave(tracks, (31..60).map { "$it" }.toSet(),
            (1..30).map { "$it:99" }.toSet(), emptySet(), null, false, AriaWaveMode.MIX, Random(4))
        assertEquals(30, mix.size)
        assertTrue(mix.all { it.id.substringBefore(':').toInt() > 30 })
    }

    @Test fun alternatesTwoArtistsAndNormalizesDownloadIds() {
        val tracks = (1..12).map { track("$it", if (it % 2 == 0) "A" else "B") }
        val ids = tracks.map { "${it.id}:album" }.toSet()
        repeat(10) { seed ->
            val mix = makeAriaWave(tracks, emptySet(), emptySet(), ids, ids, false, AriaWaveMode.OFFLINE, Random(seed))
            assertEquals(12, mix.size)
            assertTrue(mix.zipWithNext().all { (a, b) -> a.artist != b.artist })
        }
    }

    @Test fun separatesGuestArtistsWhenAlternativesExist() {
        fun guest(name: String) = YandexClient.Artist(name, name, null, 0)
        val songs = listOf(track("1", "A").copy(artists = listOf(guest("A"), guest("B"))),
            track("2", "B"), track("3", "C"), track("4", "D"))
        val mix = makeAriaWave(songs, emptySet(), setOf("2","3","4"), emptySet(), null,
            false, AriaWaveMode.MIX, Random(2))
        assertEquals("1", mix.first().id)
        assertEquals("2", mix.last().id)
    }

    private fun track(id: String, artist: String, explicit: Boolean = false) = YandexClient.Track(
        id = id, albumId = "", title = "Track $id", artist = artist, album = "",
        durationMs = 200_000L, coverUrl = null, explicit = explicit, lyricsAvailable = false,
    )
}
