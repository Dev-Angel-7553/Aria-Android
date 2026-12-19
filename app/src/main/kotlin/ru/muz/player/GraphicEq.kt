package ru.muz.player

import kotlin.math.ln
import kotlin.math.roundToInt

// Sample a GraphicEQ curve in log frequency space at the five available controls.
internal fun graphicEqBands(text: String): List<Int>? {
    val line = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("GraphicEQ:", true) } ?: return null
    val space = Regex("\\s+")
    val points = line.substringAfter(':').split(';').filter { it.isNotBlank() }.map {
        val fields = it.trim().split(space)
        if (fields.size != 2) return null
        val hz = fields[0].toDoubleOrNull()?.takeIf { f -> f.isFinite() && f > 0 } ?: return null
        val db = fields[1].toDoubleOrNull()?.takeIf { g -> g.isFinite() && g in -100.0..100.0 } ?: return null
        ln(hz) to db
    }.distinctBy { it.first }.sortedBy { it.first }
    if (points.size < 2) return null
    return AudioEffects.FREQUENCIES.map { hz ->
        val x = ln(hz.toDouble())
        val upper = points.indexOfFirst { it.first >= x }
        val gain = when (upper) {
            -1 -> points.last().second
            0 -> points.first().second
            else -> {
                val (x1, y1) = points[upper - 1]
                val (x2, y2) = points[upper]
                y1 + (y2 - y1) * (x - x1) / (x2 - x1)
            }
        }
        gain.roundToInt().coerceIn(-12, 12)
    }
}
