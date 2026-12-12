package ru.muz.ui

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.muz.lyrics.LrcParser
import ru.muz.settings.*
import ru.muz.yandex.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlayerCustomizationTest {
    @Test fun designerSurvivesSettingsTransfer() {
        val prefs = AppPreferences(RuntimeEnvironment.getApplication())
        val layout = AppSettings(controlsFirst = true, playHeight = 76, controlGap = 2,
            driftArtwork = true, nightPlayer = true, playerActions = listOf(PlayerAction.MOMENTS, PlayerAction.EXTRAS))
        prefs.save(layout)
        val saved = prefs.exportJson()
        prefs.save(AppSettings())
        assertTrue(prefs.importJson(saved))
        val restored = prefs.load()
        assertTrue(restored.controlsFirst && restored.driftArtwork && restored.nightPlayer)
        assertEquals(76, restored.playHeight)
        assertEquals(2, restored.controlGap)
        assertEquals(layout.playerActions, restored.playerActions)
    }

    @Test fun cueBoundariesDoNotLeakPreviousText() {
        val lyrics = LrcParser.parse("[00:01.00]First\n[00:02.00]Second")
        assertEquals("", lyrics.cueAt(999))
        assertEquals("First", lyrics.cueAt(1000))
        assertEquals("Second", lyrics.cueAt(2000))
        assertEquals("", lyrics.cueAt(7000))
    }

    @Test fun momentIdentityAndPlaybackMetadataSurviveStorage() {
        val track = YandexClient.Track("1", "2", "Title", "Artist", "Album", 90000L, null,
            false, true, loudness = -9f, ugc = true)
        val restored = requireNotNull(track.toJson().toTrack())
        assertTrue(restored.ugc)
        assertEquals(-9f, restored.loudness, 0.001f)
        assertEquals(Moment(track, 5000).key, Moment(restored, 5999).key)
        assertNotEquals(Moment(track, 5000).key, Moment(restored, 6000).key)
        assertNotEquals(Moment(track, 5000).key, Moment(track.copy(id = "2"), 5000).key)
    }
}
