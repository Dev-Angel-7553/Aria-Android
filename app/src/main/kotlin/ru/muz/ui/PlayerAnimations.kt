package ru.muz.ui

import androidx.compose.animation.*
import ru.muz.settings.AppStyle
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import ru.muz.player.PlayerState

@Composable
internal fun playerTransitionDuration(baseMs: Int): Int =
    if (!LocalPlayerTransitions.current || LocalReduceMotion.current) 0 else animationDuration(
        when (LocalAppStyle.current) {
            AppStyle.GLASS -> baseMs * 6 / 5
            AppStyle.MATERIAL_YOU -> baseMs * 4 / 5
            AppStyle.MINIMAL -> baseMs / 2
            AppStyle.CLASSIC -> baseMs
        }
    )

@Composable
internal fun <T> PlayerCrossfade(target: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val style = LocalAppStyle.current
    val duration = playerTransitionDuration(240)
    if (duration == 0 || style == AppStyle.MINIMAL || style == AppStyle.CLASSIC) {
        Crossfade(target, modifier, tween(duration), label = "player-content", content = content)
    } else {
        AnimatedContent(target, modifier, transitionSpec = {
            val enter = if (style == AppStyle.GLASS) {
                scaleIn(tween(duration), initialScale = 1.045f)
            } else {
                slideInVertically(tween(duration)) { it / 10 }
            }
            ((enter + fadeIn(tween(duration))) togetherWith fadeOut(tween(duration / 2))).using(null)
        }, label = "player-content") { content(it) }
    }
}

@Composable
internal fun loadingPhase(): Float {
    if (!LocalAnimateLoading.current) return 0.5f
    val transition = rememberInfiniteTransition(label = "loading")
    val phase by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(animationDuration(900)), RepeatMode.Reverse), label = "loading-phase")
    return phase
}

@Composable
internal fun PlaybackIcon(state: PlayerState, modifier: Modifier = Modifier, color: Color = PlayerAccent) {
    val mode = when {
        state.isBuffering -> 0
        state.playWhenReady || state.isPlaying -> 1
        else -> 2
    }
    PlayerCrossfade(mode, modifier) { value ->
        if (value == 0) {
            MuzLoadingIndicator(Modifier.fillMaxSize(), color)
        } else {
            Icon(if (value == 1) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (value == 1) "Пауза" else "Играть", tint = color, modifier = Modifier.fillMaxSize())
        }
    }
}
