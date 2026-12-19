package ru.muz.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize

@OptIn(ExperimentalSharedTransitionApi::class)
private val LocalPlayerSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
private val LocalPlayerVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PlayerScene(expanded: Boolean, content: @Composable (Boolean) -> Unit) {
    val duration = playerTransitionDuration(340)
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        val shared = this
        AnimatedContent(
            targetState = expanded,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                fadeIn(tween(duration * 2 / 3, delayMillis = duration / 3, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween(duration / 3))
            },
            label = "player-scene",
        ) { visible ->
            CompositionLocalProvider(
                LocalPlayerSharedScope provides shared,
                LocalPlayerVisibilityScope provides this,
            ) { content(visible) }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.playerArtworkTransition(mediaId: String, coverUrl: String?): Modifier {
    val shared = LocalPlayerSharedScope.current ?: return this
    val visibility = LocalPlayerVisibilityScope.current ?: return this
    if (!LocalPlayerTransitions.current || LocalReduceMotion.current || mediaId.isBlank() || coverUrl.isNullOrBlank()) return this
    val loader = coil.Coil.imageLoader(androidx.compose.ui.platform.LocalContext.current)
    if (loader.memoryCache?.get(coil.memory.MemoryCache.Key(coverUrl)) == null) return this
    val duration = playerTransitionDuration(340)
    return with(shared) {
        sharedElement(
            rememberSharedContentState("player-artwork:$mediaId"),
            animatedVisibilityScope = visibility,
            boundsTransform = { _, _ -> tween(duration, easing = FastOutSlowInEasing) },
        )
    }
}

@Composable
internal fun PlayerPage(lyrics: Boolean, modifier: Modifier, content: @Composable (Boolean) -> Unit) {
    val style = LocalAppStyle.current
    val duration = playerTransitionDuration(when (style) {
        ru.muz.settings.AppStyle.GLASS -> 320
        ru.muz.settings.AppStyle.MATERIAL_YOU -> 260
        ru.muz.settings.AppStyle.MINIMAL -> 125
        else -> 210
    })
    AnimatedContent(lyrics, modifier, transitionSpec = {
        val exit = duration / 3
        val enter = fadeIn(tween(duration - exit, delayMillis = exit))
        val incoming = when (style) {
            ru.muz.settings.AppStyle.GLASS -> enter + androidx.compose.animation.scaleIn(
                tween(duration - exit, delayMillis = exit, easing = EmphasizedEasing),
                initialScale = if (targetState) 0.94f else 1.05f)
            ru.muz.settings.AppStyle.MATERIAL_YOU -> enter + androidx.compose.animation.slideInVertically(
                tween(duration - exit, delayMillis = exit, easing = EmphasizedEasing)) { if (targetState) it / 10 else -it / 10 }
            else -> enter
        }
        (incoming togetherWith fadeOut(tween(exit))).using(null)
    }, label = "cover-lyrics") { content(it) }
}
