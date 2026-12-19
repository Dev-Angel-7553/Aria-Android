package ru.muz.ui

import ru.muz.yandex.YandexClient.Track

internal enum class QueryMode { CATALOG, LYRICS, MIX }

// Interpret a limited set of local criteria. Do not send these queries to the catalog.
internal fun smartMix(query: String, songs: List<Track>, recent: Set<String>, saved: Set<String>,
    weights: Map<String, Int>, analysis: Map<String, Int>): List<Track> {
    val text = query.lowercase().replace('ё', 'е')
    val minutes = Regex("""(\d{1,3})\s*(мин|час|hour|min)""").find(text)?.destructured
        ?.let { (amount, unit) -> amount.toLong().coerceIn(1, 180) * if (unit == "час" || unit == "hour") 60 else 1 }
    val fast = listOf("бег", "спорт", "трениров", "бодр", "энерг", "workout").any { it in text }
    val slow = listOf("сон", "спокой", "ноч", "релакс", "chill").any { it in text }
    val old = "давно" in text || "ностальг" in text
    val offline = "офлайн" in text || "скачан" in text || "offline" in text
    val artist = Regex("""[«"]([^»"]+)[»"]""").find(text)?.groupValues?.get(1)
    val favorite = "любим" in text || "повтор" in text
    if (!fast && !slow && !old && !offline && !favorite && artist == null && minutes == null) return emptyList()
    val eligible = songs.filter { song ->
        val id = song.id.substringBefore(':')
        val tempo = (analysis[id] ?: 0) / 100
        (!fast || tempo >= 120) && (!slow || tempo in 1..105) && (!old || id !in recent) &&
            (!offline || id in saved) && (artist == null || artist in song.artist.lowercase().replace('ё', 'е'))
    }
    val ranked = makeAriaWave(eligible, recent, emptySet(), saved, null, false,
        if (favorite) AriaWaveMode.OBSESSION else AriaWaveMode.MIX, weights = weights)
    if (minutes == null) return ranked
    var remaining = minutes * 60000L
    return ranked.filter {
        if (it.durationMs !in 1..remaining) false else {
            remaining -= it.durationMs
            true
        }
    }
}
