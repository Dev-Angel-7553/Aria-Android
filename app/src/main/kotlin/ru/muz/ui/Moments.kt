package ru.muz.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.*
import ru.muz.player.formatDuration
import ru.muz.yandex.*

internal data class Moment(val track: YandexClient.Track, val ms: Long, val note: String = "") {
    val key get() = "${track.id}:${ms / 1000}"
}

@Composable
internal fun MomentsSheet(
    track: YandexClient.Track?, position: () -> Long, loop: Pair<Long, Long?>?,
    onLoop: (Pair<Long, Long?>?) -> Unit, onPlay: (Moment) -> Unit, close: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("aria_moments", Context.MODE_PRIVATE) }
    var entries by remember {
        mutableStateOf(prefs.all.values.mapNotNull { raw ->
            runCatching {
                val obj = Json.parseToJsonElement(raw as String).jsonObject
                val item = obj.getValue("track").jsonObject.toTrack() ?: return@runCatching null
                obj.getValue("created").jsonPrimitive.long to Moment(item, obj.getValue("ms").jsonPrimitive.long, obj["note"]?.jsonPrimitive?.contentOrNull.orEmpty())
            }.getOrNull()
        }.sortedByDescending { it.first }.map { it.second })
    }
    var note by remember(track?.id) { mutableStateOf("") }
    var onlyCurrent by remember(track?.id) { mutableStateOf(false) }
    val visible = remember(onlyCurrent, entries, track?.id) {
        if (onlyCurrent) entries.filter { it.track.id.substringBefore(':') == track?.id?.substringBefore(':') }
            .sortedBy { it.ms } else entries
    }
    val clock by rememberUpdatedState(position)
    val second by remember { derivedStateOf { clock().coerceAtLeast(0) / 1000 } }
    val canFinish by remember(loop) { derivedStateOf { loop != null && clock() >= loop.first + 1000 } }
    AriaSheet(onDismissRequest = close) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Моменты", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.weight(1f))
                if (track != null) androidx.compose.material3.FilterChip(selected = onlyCurrent,
                    onClick = { onlyCurrent = !onlyCurrent }, label = { Text("Этот трек") })
            }
            if (track != null) androidx.compose.material3.OutlinedTextField(
                value = note, onValueChange = { note = it.take(80) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("Подпись к моменту") }, singleLine = true)
            TextButton(enabled = track != null, onClick = {
                if (track != null) {
                    val ms = position().coerceAtLeast(0)
                    val mark = Moment(track, ms, note.trim().ifEmpty {
                        entries.firstOrNull { it.track.id == track.id && it.ms / 1000 == ms / 1000 }?.note.orEmpty()
                    })
                    note = ""
                    val value = buildJsonObject {
                        put("track", track.toJson())
                        put("ms", mark.ms)
                        put("note", mark.note)
                        put("created", System.currentTimeMillis())
                    }
                    prefs.edit().putString(mark.key, value.toString()).apply()
                    entries = listOf(mark) + entries.filterNot { it.key == mark.key }
                }
            }) { Text("Сохранить · ${formatDuration(second * 1000)}") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val a = loop?.first
                val b = loop?.second
                TextButton(onClick = { onLoop(position() to null) }) { Text("A · ${a?.let(::formatDuration) ?: "—"}") }
                TextButton(enabled = canFinish, onClick = {
                    if (a != null && position() >= a + 1000) onLoop(a to position())
                }) { Text("B · ${b?.let(::formatDuration) ?: "—"}") }
                if (a != null) TextButton(onClick = { onLoop(null) }) { Text("Сбросить") }
            }
            Text("Повтор A–B работает, пока открыт плеер", color = SoftText)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(visible, key = { it.key }) { mark ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clickable { onPlay(mark) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Artwork(mark.track.coverUrl, Modifier.size(44.dp), 10.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                if (mark.note.isNotEmpty()) Text(mark.note, color = Accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(mark.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(mark.track.artist, color = SoftText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(formatDuration(mark.ms), color = Accent)
                        }
                        androidx.compose.material3.IconButton(onClick = {
                            prefs.edit().remove(mark.key).apply()
                            entries = entries.filterNot { it.key == mark.key }
                        }) { Icon(Icons.Rounded.Delete, "Удалить отметку") }
                    }
                }
            }
        }
    }
}
