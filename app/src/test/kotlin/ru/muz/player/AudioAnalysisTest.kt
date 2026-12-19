package ru.muz.player

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioAnalysisTest {
    @Test fun detectClicksAndIgnoreSilence() {
        val audio = AudioAnalysis(8000)
        repeat(64000) { audio.sample(if (it % 4000 < 80) 0.6 else 0.0) }
        assertEquals(120, audio.reading?.bpm)
        repeat(64000) { audio.sample(0.0) }
        assertEquals(0, audio.reading?.bpm)
    }
}
