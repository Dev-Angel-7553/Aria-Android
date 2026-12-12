package ru.muz.ui

import org.junit.Assert.*
import org.junit.Test
import ru.muz.lyrics.LyricLine
import ru.muz.lyrics.LyricWord

class WordMotionTest {
    @Test fun followsWordTimestampsAndClearsDuringPauses() {
        val lines = listOf(LyricLine(1000, 4000, "One two", listOf(
            LyricWord(1000, 1200, "One "), LyricWord(1200, 4000, "two")
        )))
        fun at(ms: Long) = lineFrame(QuoteMotion.WORDS, lines, ms)?.word
        assertNull(at(500))
        assertEquals(0 to (0..2), at(1050))
        assertEquals(0 to (4..6), at(1300))
        assertNull(at(4000))
        assertNull(lineFrame(QuoteMotion.WORDS, emptyList(), 100)?.word)
    }
}
