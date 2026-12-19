package ru.muz.player

import kotlin.math.*

internal data class SoundReading(val bpm: Int, val key: Int, val spectrum: List<Float>) {
    val label: String get() = if (key < 0) "—" else
        listOf("C", "C♯", "D", "E♭", "E", "F", "F♯", "G", "A♭", "A", "B♭", "B")[key % 12] +
            if (key >= 12) "m" else ""
}

// Time is measured in decoded frames so network stalls and decoder bursts do not affect tempo.
internal class AudioAnalysis(private val rate: Int) {
    private val stride = (rate / 8000).coerceAtLeast(1)
    private val coeff = DoubleArray(36) { 2 * cos(2 * PI * 130.8128 * 2.0.pow(it / 12.0) * stride / rate) }
    private val a = DoubleArray(36)
    private val b = DoubleArray(36)
    private val chroma = DoubleArray(12)
    private val onsets = DoubleArray(800)
    private var steps = 0
    private var frames = 0
    private var energy = 0.0
    private var last = 0.0
    private var bpm = 0
    var reading: SoundReading? = null
        private set

    fun sample(value: Double) {
        energy += value * value
        if (frames++ % stride == 0) {
            for (i in coeff.indices) {
                val v = value + coeff[i] * a[i] - b[i]
                b[i] = a[i]
                a[i] = v
            }
        }
        if (frames < rate / 100) return
        val rms = sqrt(energy / frames)
        onsets[steps % onsets.size] = max(0.0, rms - last)
        steps++
        frames = 0
        energy = 0.0
        last = rms
        if (steps % 25 != 0) return
        if (steps >= 800 && steps % 200 == 0) bpm = tempo()
        val bands = DoubleArray(12)
        for (i in coeff.indices) {
            val p = a[i] * a[i] + b[i] * b[i] - coeff[i] * a[i] * b[i]
            bands[i % 12] += sqrt(max(0.0, p))
        }
        a.fill(0.0)
        b.fill(0.0)
        val peak = max(1.0, bands.maxOrNull() ?: 0.0)
        for (i in bands.indices) chroma[i] = 0.97 * chroma[i] + bands[i] / peak
        val key = if (steps < 400 || chroma.sum() < 1) -1 else (0..23).maxByOrNull { k ->
            val template = if (k < 12) major else minor
            chroma.indices.sumOf { chroma[it] * template[(it + 24 - k) % 12] }
        } ?: -1
        reading = SoundReading(bpm, key, bands.map { (it / peak).toFloat() })
    }

    private fun tempo(): Int {
        var best = 0.18
        var lag = 0
        for (delay in 33..100) {
            var dot = 0.0
            var left = 0.0
            var right = 0.0
            for (i in delay until onsets.size) {
                val x = onsets[(steps + i) % onsets.size]
                val y = onsets[(steps + i - delay) % onsets.size]
                dot += x * y
                left += x * x
                right += y * y
            }
            val score = dot / sqrt(left * right + 1e-10)
            if (score > best + 0.01) { best = score; lag = delay }
        }
        return if (lag == 0) 0 else (6000.0 / lag).roundToInt()
    }

    companion object {
        private val major = doubleArrayOf(2.9,-1.2,0.1,-1.1,0.9,0.6,-0.9,1.8,-1.1,0.2,-1.2,-0.6)
        private val minor = doubleArrayOf(2.7,-1.1,0.0,1.9,-1.0,0.1,-0.9,1.5,0.3,-1.0,-0.2,-0.6)
    }
}
