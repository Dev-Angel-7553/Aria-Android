package ru.muz.ui

import android.net.Uri
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlinx.coroutines.*
import ru.muz.lyrics.LrcParser
import ru.muz.lyrics.Lyrics

internal data class TrackExtras(val clip: File? = null, val translation: Lyrics? = null, val backing: Lyrics? = null)
internal val LocalClip = compositionLocalOf<File?> { null }

private enum class Part(val label: String) {
    VIDEO("Видеообложка"), TRANSLATION("Перевод LRC"), BACKING("Бэк-вокал LRC")
}

private fun File.lyrics(): Lyrics? = if (isFile) LrcParser.parse(readText()).takeIf { it.synced && it.lines.isNotEmpty() } else null

@Composable
internal fun rememberTrackExtras(id: String, open: Boolean, dismiss: () -> Unit): TrackExtras {
    val context = LocalContext.current
    val folder = remember(id) {
        File(context.filesDir, "track_extras/" + java.util.UUID.nameUUIDFromBytes(id.toByteArray()))
    }
    fun file(part: Part) = File(folder, part.name)
    var extras by remember(id) { mutableStateOf(TrackExtras()) }
    var revision by remember(id) { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Pair<String, Part>?>(null) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(folder, revision) {
        extras = withContext(Dispatchers.IO) {
            TrackExtras(file(Part.VIDEO).takeIf { it.isFile }, file(Part.TRANSLATION).lyrics(), file(Part.BACKING).lyrics())
        }
    }
    val error = tr("Не удалось открыть файл")
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val selection = pending
        pending = null
        if (uri != null && selection != null && selection.first == id && uri.scheme == "content") {
            val part = selection.second
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        folder.mkdirs()
                        val temp = File.createTempFile("import", ".tmp", folder)
                        try {
                            val limit = if (part == Part.VIDEO) 32 * 1024 * 1024 else 256 * 1024
                            checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                                temp.outputStream().use { output ->
                                    val buffer = ByteArray(16384)
                                    var total = 0
                                    while (true) {
                                        ensureActive()
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        total += count
                                        require(total <= limit)
                                        output.write(buffer, 0, count)
                                    }
                                    require(total > 0)
                                }
                            }
                            if (part != Part.VIDEO) requireNotNull(temp.lyrics())
                            ensureActive()
                            check(temp.renameTo(file(part)))
                        } finally { temp.delete() }
                    }
                    revision++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                } finally { busy = false }
            }
        }
    }
    if (open) AriaSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Оформление трека", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text("Квадратное видео до 32 МБ, текст с таймкодами до 256 КБ", color = SoftText)
            Part.entries.forEach { part ->
                val present = when (part) {
                    Part.VIDEO -> extras.clip != null
                    Part.TRANSLATION -> extras.translation != null
                    Part.BACKING -> extras.backing != null
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SheetAction(if (part == Part.VIDEO) Icons.Rounded.Image else Icons.Rounded.Lyrics, part.label, {
                            pending = id to part
                            picker.launch(if (part == Part.VIDEO) "video/*" else "*/*")
                        }, !busy && id.isNotBlank())
                    }
                    if (present) androidx.compose.material3.IconButton(enabled = !busy, onClick = {
                        if (file(part).delete()) revision++
                    }) { Icon(Icons.Rounded.Delete, "Удалить") }
                }
            }
        }
    }
    return if (busy) TrackExtras() else extras
}

@Composable
internal fun CoverLoop(file: File, playing: Boolean) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!lifecycle.isAtLeast(Lifecycle.State.STARTED)) return
    var player by remember(file) { mutableStateOf<ExoPlayer?>(null) }
    var ready by remember(file) { mutableStateOf(false) }
    DisposableEffect(file) {
        val video = ExoPlayer.Builder(context).build()
        video.volume = 0f
        video.repeatMode = Player.REPEAT_MODE_ONE
        video.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { ready = true }
            override fun onPlayerError(error: PlaybackException) { ready = false }
        })
        video.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        video.prepare()
        player = video
        onDispose { video.release() }
    }
    player?.let { video ->
        SideEffect { video.playWhenReady = playing && lifecycle.isAtLeast(Lifecycle.State.RESUMED) }
        AndroidView(factory = { TextureView(it).also(video::setVideoTextureView) },
            update = { it.alpha = if (ready) 1f else 0f }, modifier = Modifier.fillMaxSize())
    }
}

internal fun Lyrics.cueAt(ms: Long): String {
    val line = lines.getOrNull(activeIndexAt(ms)) ?: return ""
    return if (ms < line.endMs) line.text else ""
}

@Composable
internal fun ExtraVocals(extras: TrackExtras, ms: Long) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp)) {
        extras.translation?.let { track ->
            PlayerCrossfade(track.cueAt(ms)) { line ->
                androidx.compose.material3.Text(line, maxLines = 2, minLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        extras.backing?.let { track ->
            PlayerCrossfade(track.cueAt(ms)) { line ->
                androidx.compose.material3.Text(line, color = PlayerAccent, maxLines = 1,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}
