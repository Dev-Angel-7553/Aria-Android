package ru.muz.download

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

object QuoteVideo {
    @OptIn(UnstableApi::class)
    suspend fun render(
        context: Context,
        frames: List<Pair<File, Long>>,
        audioUrl: String,
        clip: QuoteClip.Range,
        output: File,
        smoothMotion: Boolean = false,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.Main) {
        output.parentFile?.mkdirs()
        output.delete()
        require(frames.isNotEmpty()) { "Нет кадров для видео" }
        val pictures = frames.map { (image, durationMs) ->
            EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(image))
                    .setMimeType(if (image.extension.equals("jpg", true)) MimeTypes.IMAGE_JPEG else MimeTypes.IMAGE_PNG)
                    .setImageDurationMs(durationMs.coerceAtLeast(1))
                    .build(),
            ).setFrameRate(if (smoothMotion) 60 else 30).build()
        }
        val sound = EditedMediaItem.Builder(
            MediaItem.Builder()
                .setUri(audioUrl)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs)
                        .build(),
                )
                .build(),
        ).setRemoveVideo(true).build()
        val composition = Composition.Builder(
            EditedMediaItemSequence(pictures),
            EditedMediaItemSequence(listOf(sound)),
        ).apply {
            if (smoothMotion) {
                // Use composition time across still-image boundaries to keep the camera moving continuously.
                val camera = androidx.media3.effect.MatrixTransformation { timeUs ->
                    val phase = timeUs.toDouble() * 2.0 * kotlin.math.PI / 6000000.0
                    val scale = 1f + 0.016f * (1f - kotlin.math.cos(phase).toFloat())
                    android.graphics.Matrix().apply { setScale(scale, scale) }
                }
                setEffects(androidx.media3.transformer.Effects(emptyList(), listOf(camera)))
            }
        }.build()
        val handler = Handler(Looper.getMainLooper())
        suspendCancellableCoroutine { continuation ->
            val holder = ProgressHolder()
            lateinit var transformer: Transformer
            val poll = object : Runnable {
                override fun run() {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    handler.postDelayed(this, 200)
                }
            }
            transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        handler.removeCallbacks(poll)
                        onProgress(100)
                        if (continuation.isActive) continuation.resume(output)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        handler.removeCallbacks(poll)
                        output.delete()
                        if (continuation.isActive) continuation.resumeWithException(exportException)
                    }
                })
                .build()
            continuation.invokeOnCancellation {
                handler.post {
                    handler.removeCallbacks(poll)
                    transformer.cancel()
                    output.delete()
                }
            }
            transformer.start(composition, output.absolutePath)
            handler.post(poll)
        }
    }
}
