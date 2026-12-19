package ru.muz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random
import ru.muz.BuildConfig
import ru.muz.yandex.YandexClient

internal enum class AriaWaveMode(val title: String, val description: String) {
    MIX("Мой микс", "Треки из вашей коллекции с упором на то, что давно не звучало."),
    REDISCOVER("Давно не слушал", "Треки, которых не было в истории прослушивания за последние 7 дней."),
    DISCOVERY("Открытия", "Рекомендации и чарты без песен из коллекции и недавней истории."),
    INFINITY("Без конца", "Начинаем с коллекции и рекомендаций. Онлайн очередь пополняется по последнему треку."),
    OBSESSION("На повторе", "Впереди песни, которые вы часто включали и слушали подолгу."),
    DJ("Aria DJ", "Соседние треки подбираются по близости темпа и тональности. Оценки появляются во время прослушивания."),
    NIGHT("Ночной драйв", "Более спокойная часть коллекции · до 105 BPM по оценке Aria."),
    ENERGY("Энергия", "Быстрые треки из коллекции · от 120 BPM по оценке Aria."),
    UNDERGROUND("Вне чартов", "Рекомендации за пределами вашей коллекции и текущего чарта."),
    OFFLINE("Скачанное", "Только полностью сохранённые треки, которые есть в коллекции."),
}

internal fun makeAriaWave(
    tracks: List<YandexClient.Track>,
    recent: Set<String>,
    previous: Set<String>,
    saved: Set<String>,
    available: Set<String>?,
    hideExplicit: Boolean,
    mode: AriaWaveMode,
    random: Random = Random.Default,
    weights: Map<String, Int> = emptyMap(),
    analysis: Map<String, Int> = emptyMap(),
): List<YandexClient.Track> {
    fun id(track: YandexClient.Track) = track.id.substringBefore(':')
    fun artists(track: YandexClient.Track) = track.artists.map { it.name }.ifEmpty { listOf(track.artist) }
        .map { it.trim().lowercase() }.filter(String::isNotBlank).toSet()
    fun Set<String>.ids() = mapTo(hashSetOf()) { it.substringBefore(':') }
    val recentIds = recent.ids()
    val previousIds = previous.ids()
    val availableIds = available?.ids()
    val savedIds = if (mode == AriaWaveMode.OFFLINE) saved.ids() else null
    val candidates = tracks.asSequence().filter { track ->
        val id = id(track)
        val bpm = (analysis[id] ?: 0) / 100
        val match = when (mode) {
            AriaWaveMode.NIGHT -> bpm in 1..105
            AriaWaveMode.ENERGY -> bpm >= 120
            AriaWaveMode.DJ -> bpm > 0
            else -> true
        }
        match && id.isNotBlank() && (!hideExplicit || !track.explicit) && (availableIds == null || id in availableIds) &&
            (savedIds == null || id in savedIds) && (mode != AriaWaveMode.REDISCOVER && mode != AriaWaveMode.DISCOVERY || id !in recentIds)
    }.distinctBy(::id).toList().shuffled(random)
        .sortedBy {
            val weight = weights[id(it)] ?: 0
            val penalty = (if (id(it) in previousIds) 2 else 0) + if (id(it) in recentIds) 1 else 0
            when (mode) {
                AriaWaveMode.OBSESSION -> -weight * 4 + penalty
                AriaWaveMode.MIX, AriaWaveMode.INFINITY -> penalty * 2 - weight.coerceAtMost(1)
                else -> penalty
            }
        }
        .map { it to artists(it) }.toMutableList()
    val result = mutableListOf<YandexClient.Track>()
    var last = emptySet<String>()
    var penultimate = emptySet<String>()
    while (candidates.isNotEmpty() && result.size < 30) {
        if (mode == AriaWaveMode.DJ && result.isNotEmpty()) {
            val prev = analysis.getValue(id(result.last()))
            candidates.sortBy { (song, _) ->
                val nextCode = analysis.getValue(id(song))
                val delta = kotlin.math.abs(prev % 100 - nextCode % 100) % 12
                val harmony = when {
                    prev % 100 == 0 || nextCode % 100 == 0 -> 4
                    delta == 0 -> 0
                    delta == 5 || delta == 7 -> 1
                    else -> 5
                }
                kotlin.math.abs(prev / 100 - nextCode / 100) + harmony
            }
        }
        // Relax the two-track gap before allowing the same performer twice in a row.
        val next = candidates.indexOfFirst { (_, names) -> names.none { it in last || it in penultimate } }
            .takeIf { it >= 0 } ?: candidates.indexOfFirst { (_, names) -> names.none { it in last } }.coerceAtLeast(0)
        val (track, names) = candidates.removeAt(next)
        result += track
        penultimate = last
        last = names
    }
    return result
}

@Composable
internal fun NewFeatureBadge(introducedIn: Int) {
    if (BuildConfig.VERSION_CODE == introducedIn) FeatureBadge("Новое")
}

@Composable
private fun FeatureBadge(label: String) {
    Surface(
        color = Accent.copy(alpha = 0.16f),
        shape = MaterialTheme.shapes.small,
        contentColor = Color.Unspecified,
    ) {
        Text(label, color = Accent, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun AriaWaveScreen(
    padding: PaddingValues,
    mode: AriaWaveMode,
    tracks: List<YandexClient.Track>,
    loading: Boolean,
    generated: Boolean,
    compact: Boolean,
    listScale: Int,
    onSettings: () -> Unit,
    onGenerate: (AriaWaveMode, Int) -> Unit,
    onPlay: (Int) -> Unit,
    onTrackMore: (YandexClient.Track) -> Unit,
) {
    val novelty = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(40) }
    LazyColumn(contentPadding = padding) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Волна Aria", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    FeatureBadge("Бета")
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Настройки") }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AriaWaveMode.entries.forEach { option ->
                        FilterChip(
                            selected = mode == option,
                            onClick = { onGenerate(option, novelty.intValue) },
                            enabled = !loading,
                            label = { Text(option.title) },
                        )
                    }
                }
                if (mode == AriaWaveMode.INFINITY) {
                    Text("Доля открытий при следующей сборке · ${novelty.intValue}%")
                    StyledSlider(value = novelty.intValue.toFloat(), valueRange = 0f..100f, steps = 9,
                        onValueChange = { novelty.intValue = kotlin.math.round(it).toInt() })
                }
                val ready = !loading && tracks.isNotEmpty()
                val scheme = MaterialTheme.colorScheme
                val radius = if (LocalAppStyle.current == ru.muz.settings.AppStyle.MINIMAL) 8.dp else 24.dp
                Column(
                    Modifier.fillMaxWidth().background(
                        Brush.linearGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerHigh)),
                        RoundedCornerShape(radius),
                    ).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (ready) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val covers = tracks.mapNotNull { it.coverUrl }.distinct().take(3)
                            if (covers.isNotEmpty()) Box(Modifier.size(76.dp, 60.dp)) {
                                covers.indices.reversed().forEach { i ->
                                    Artwork(covers[i], Modifier.offset(x = (i * 10).dp, y = (i * 2).dp)
                                        .size((56 - i * 2).dp), 12.dp)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(ru.muz.text.tracksLabel(tracks.size), style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold, color = scheme.onPrimaryContainer)
                                Text(ru.muz.player.formatDuration(tracks.sumOf { it.durationMs.coerceAtLeast(0L) }),
                                    color = scheme.onPrimaryContainer)
                            }
                        }
                    }
                    Text(mode.description, color = scheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                    if (loading) {
                        Text("Собираем…", color = scheme.onPrimaryContainer)
                        MuzWavyProgress(Modifier.fillMaxWidth())
                    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (ready) Button(onClick = { onPlay(0) }) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Text("Включить")
                        }
                        if (generated) OutlinedButton(onClick = { onGenerate(mode, novelty.intValue) }) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Text("Пересобрать", modifier = Modifier.padding(start = 4.dp), color = scheme.onPrimaryContainer)
                        } else Button(onClick = { onGenerate(mode, novelty.intValue) }) { Text("Собрать") }
                    }
                }
                if (generated && tracks.isEmpty() && !loading) Text("Для этой подборки пока нет треков.", color = SoftText)
            }
        }
        if (!loading) itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
            TrackRow(track, compact, listScale, onMore = onTrackMore) { onPlay(index) }
        }
    }
}
