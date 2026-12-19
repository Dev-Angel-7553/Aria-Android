package ru.muz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import ru.muz.player.PlayerState
import ru.muz.settings.Deck

@Composable
internal fun RecordDeck(mode: Deck, state: PlayerState, url: String?) {
    val angle = remember(state.mediaId) { mutableFloatStateOf(0f) }
    val motion = state.isPlaying && LocalPlayerTransitions.current && !LocalReduceMotion.current
    LaunchedEffect(motion) {
        if (!motion) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            angle.floatValue = (angle.floatValue + (now - last).coerceIn(0L, 50000000L) * 0.00000010f) % 360f
            last = now
        }
    }
    val ink = PlayerAccent
    val progress = state.progress.coerceIn(0f,1f)
    val black = Color(0xff111115)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (mode == Deck.VINYL) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension * 0.49f
                drawCircle(Brush.sweepGradient(listOf(black, Color(0xff414147), black, black,
                    Color(0xff36363b), black)), r)
                repeat(54) { i -> drawCircle(Color.White.copy(alpha = if (i % 7 == 0) 0.16f else 0.055f),
                    r * (0.44f + i * 0.010f), style = Stroke(0.55.dp.toPx())) }
                rotate(angle.floatValue) { drawCircle(ink, r * 0.009f, center + Offset(r * 0.95f, 0f)) }
            }
            Artwork(url, Modifier.fillMaxSize(0.405f).graphicsLayer { rotationZ = angle.floatValue }.clip(CircleShape), 0.dp)
            Canvas(Modifier.fillMaxSize()) {
                val d = size.minDimension
                drawCircle(black, d * 0.022f)
                val pivot = Offset(d * 0.88f, d * 0.12f)
                val tip = Offset(d * (if (state.playWhenReady || state.isPlaying) 0.91f - 0.2f * progress else 0.95f), d * 0.56f)
                drawLine(black, pivot, tip, d * 0.035f, StrokeCap.Round)
                drawLine(Color.LightGray, pivot, tip, d * 0.018f, StrokeCap.Round)
                drawCircle(black, d * 0.064f, pivot)
                drawCircle(Color.Gray, d * 0.037f, pivot)
                drawCircle(ink, d * 0.022f, tip)
            }
        } else {
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.68f).clip(RoundedCornerShape(18.dp))
                .background(black), contentAlignment = Alignment.Center) {
                Artwork(url, Modifier.fillMaxSize(), 0.dp)
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    drawRect(Brush.verticalGradient(listOf(black.copy(alpha = 0.24f), black.copy(alpha = 0.92f))))
                    drawRoundRect(black, Offset(w * 0.13f,h * 0.34f),Size(w * 0.74f,h * 0.32f),CornerRadius(h * 0.16f))
                    repeat(2) { i ->
                        val c = Offset(w * (0.29f + 0.42f * i), h * 0.5f)
                        drawCircle(Color.DarkGray, h * (0.105f + 0.05f * if (i == 0) 1f-progress else progress), c)
                        drawCircle(Color.LightGray, h * 0.09f, c)
                        drawCircle(black, h * 0.063f, c)
                        repeat(6) { j -> rotate(angle.floatValue + j*60f,c) {
                            drawLine(Color.LightGray, c + Offset(h*0.04f,0f), c + Offset(h*0.07f,0f), h*0.018f)
                        } }
                    }
                    repeat(3) { drawRect(ink.copy(alpha = 1f-it*0.25f),Offset(0f,h*(0.78f+it*0.04f)),Size(w,h*0.026f)) }
                    repeat(4) { drawCircle(Color.Gray,h*0.014f,Offset(w*(if(it%2==0) 0.05f else 0.95f),h*(if(it<2) 0.07f else 0.93f))) }
                }
            }
        }
    }
}
