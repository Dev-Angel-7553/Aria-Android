package ru.muz.player

import org.junit.Assert.*
import org.junit.Test

class GraphicEqTest {
    @Test fun importAndClamp() {
        assertEquals(listOf(0, 3, -5, 12, 12), graphicEqBands("GraphicEQ: 60 0; 230 3; 910 -5; 3600 17"))
        assertNull(graphicEqBands("GraphicEQ: 50 0; 240 NaN"))
    }
}
