package ru.muz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.muz.player.AudioEffects
import kotlinx.coroutines.launch
import ru.muz.settings.AppSettings

internal data class EqPreset(val name: String, val bands: List<Int>)

internal val EQ_PRESETS = listOf(
    EqPreset("Ровно", listOf(0, 0, 0, 0, 0)),
    EqPreset("Бас", listOf(6, 3, 0, 0, 1)),
    EqPreset("Голос", listOf(-2, 0, 3, 4, 1)),
    EqPreset("Акустика", listOf(3, 1, 1, 2, 3)),
    EqPreset("Электроника", listOf(5, 2, -1, 2, 4)),
    EqPreset("Рок", listOf(4, 1, -2, 2, 4)),
    EqPreset("Наушники", listOf(2, 0, -1, 1, 3)),
    EqPreset("Тихо ночью", listOf(-3, 0, 2, 1, -3)),
)

private fun bandLabel(hz: Float): String = if (hz >= 1000f) "${(hz / 1000f).let { if (it % 1f == 0f) it.toInt().toString() else String.format(java.util.Locale.ROOT, "%.1f", it) }} кГц" else "${hz.toInt()} Гц"

@Composable
internal fun SoundControls(settings: AppSettings, onChange: (AppSettings) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        SoundMeter()
        val context = androidx.compose.ui.platform.LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val latest = androidx.compose.runtime.rememberUpdatedState(settings)
        val picker = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.GetContent()
        ) { uri ->
            if (uri != null) scope.launch {
                val gains = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { input ->
                            val buffer = CharArray(65537)
                            var size = 0
                            while (size < buffer.size) {
                                val n = input.read(buffer, size, buffer.size - size)
                                if (n <= 0) break
                                size += n
                            }
                            if (size == buffer.size) null else ru.muz.player.graphicEqBands(String(buffer, 0, size))
                        }
                    }.getOrNull()
                }
                if (gains != null) onChange(latest.value.copy(eqBands = gains, peakQ = 10))
                else android.widget.Toast.makeText(context, "Нужен файл GraphicEQ до 64 КБ", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        androidx.compose.material3.TextButton(onClick = { picker.launch("text/*") }, modifier = Modifier.padding(horizontal = 10.dp)) {
            Text("Импорт AutoEQ · адаптация под 5 полос")
        }
        Text("Эквалайзер", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(EQ_PRESETS) { preset ->
                FilterChip(
                    selected = settings.eqBands == preset.bands,
                    onClick = { onChange(settings.copy(eqBands = preset.bands)) },
                    label = { Text(preset.name) },
                )
            }
        }
        AudioEffects.FREQUENCIES.forEachIndexed { index, hz ->
            val gain = settings.eqBands.getOrElse(index) { 0 }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(bandLabel(hz), color = SoftText, fontSize = 13.sp, modifier = Modifier.width(64.dp))
                StyledSlider(
                    value = gain.toFloat(),
                    onValueChange = { raw ->
                        val next = kotlin.math.round(raw).toInt().coerceIn(-AudioEffects.MAX_GAIN_DB, AudioEffects.MAX_GAIN_DB)
                        if (next != gain) onChange(settings.copy(eqBands = settings.eqBands.toMutableList().also { list -> while (list.size < 5) list += 0; list[index] = next }))
                    },
                    valueRange = -AudioEffects.MAX_GAIN_DB.toFloat()..AudioEffects.MAX_GAIN_DB.toFloat(),
                    steps = AudioEffects.MAX_GAIN_DB * 2 - 1,
                    modifier = Modifier.weight(1f),
                )
                Text(if (gain > 0) "+$gain" else "$gain", fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(36.dp))
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text("Ширина стерео · ${settings.stereoWidth}%", fontWeight = FontWeight.SemiBold)
            StyledSlider(value = settings.stereoWidth.toFloat(), valueRange = 0f..150f, steps = 29,
                onValueChange = { onChange(settings.copy(stereoWidth = kotlin.math.round(it).toInt())) })
            Text("Добротность средних полос · Q ${settings.peakQ / 10f}", fontWeight = FontWeight.SemiBold)
            StyledSlider(value = settings.peakQ.toFloat(), valueRange = 5f..30f, steps = 24,
                onValueChange = { onChange(settings.copy(peakQ = kotlin.math.round(it).toInt())) })
            Text("Чем выше Q, тем уже полоса коррекции", color = SoftText, fontSize = 13.sp)
            if (settings.peakQ != 10 || settings.stereoWidth != 100) {
                androidx.compose.material3.TextButton(onClick = { onChange(settings.copy(peakQ = 10, stereoWidth = 100)) }) {
                    Text("Сбросить ширину и Q")
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text("Плавный переход", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (settings.crossfadeSeconds == 0) "Выключен" else "${settings.crossfadeSeconds} с", color = SoftText)
        }
        StyledSlider(
            value = settings.crossfadeSeconds.toFloat(),
            onValueChange = { raw -> kotlin.math.round(raw).toInt().coerceIn(0, 12).let { if (it != settings.crossfadeSeconds) onChange(settings.copy(crossfadeSeconds = it)) } },
            valueRange = 0f..12f,
            steps = 11,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        Text(
            "Конец трека затихает, следующий плавно набирает громкость",
            color = SoftText,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
    }
}

@Composable
internal fun SoundSheet(settings: AppSettings, onChange: (AppSettings) -> Unit, onDismiss: () -> Unit) {
    AriaSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text("Звук", fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(12.dp))
            SoundControls(settings, onChange)
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun SoundMeter() {
    val reading = androidx.compose.runtime.produceState<ru.muz.player.SoundReading?>(null) {
        while (true) {
            value = ru.muz.player.AudioPulse.reading.takeIf {
                android.os.SystemClock.elapsedRealtime() - ru.muz.player.AudioPulse.updatedAt < 1500
            }
            kotlinx.coroutines.delay(240)
        }
    }.value ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text("Оценка · ${reading.bpm.takeIf { it > 0 } ?: "—"} BPM · ${reading.label}", color = SoftText)
        val color = MaterialTheme.colorScheme.primary
        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(38.dp)) {
            val width = size.width / 12
            reading.spectrum.forEachIndexed { index, level ->
                val height = size.height * level
                drawRect(color, androidx.compose.ui.geometry.Offset(index * width, size.height - height),
                    androidx.compose.ui.geometry.Size(width * 0.78f, height))
            }
        }
    }
}
