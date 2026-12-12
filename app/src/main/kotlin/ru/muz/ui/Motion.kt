package ru.muz.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable

internal val EmphasizedEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
internal val EmphasizedExit = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

internal val PressSpring: AnimationSpec<Float> = spring(dampingRatio = 0.6f, stiffness = 700f)

internal fun <T> followFinger(dragging: Boolean): AnimationSpec<T> =
    if (dragging) androidx.compose.animation.core.snap() else spring(dampingRatio = 0.72f, stiffness = 420f)

@Composable
internal fun revealIn(): EnterTransition {
    if (LocalReduceMotion.current) return EnterTransition.None
    return fadeIn(tween(animationDuration(220), delayMillis = animationDuration(40))) +
        expandVertically(tween(animationDuration(280), easing = EmphasizedEasing), expandFrom = androidx.compose.ui.Alignment.Top)
}

@Composable
internal fun revealOut(): ExitTransition {
    if (LocalReduceMotion.current) return ExitTransition.None
    return fadeOut(tween(animationDuration(140))) +
        shrinkVertically(tween(animationDuration(240), easing = EmphasizedEasing), shrinkTowards = androidx.compose.ui.Alignment.Top)
}

@Composable
internal fun pageEnter(forward: Boolean): EnterTransition {
    if (LocalReduceMotion.current) return fadeIn(tween(1))
    when (LocalAppStyle.current) {
        ru.muz.settings.AppStyle.GLASS -> return fadeIn(tween(animationDuration(240))) +
            androidx.compose.animation.scaleIn(tween(animationDuration(380), easing = EmphasizedEasing), initialScale = if (forward) 0.96f else 1.04f)
        ru.muz.settings.AppStyle.MINIMAL -> return fadeIn(tween(animationDuration(110)))
        ru.muz.settings.AppStyle.MATERIAL_YOU -> return fadeIn(tween(animationDuration(180))) +
            androidx.compose.animation.slideInVertically(tween(animationDuration(320), easing = EmphasizedEasing)) { if (forward) it / 12 else -it / 12 }
        else -> Unit
    }
    val duration = animationDuration(300)
    return fadeIn(tween(duration / 2, delayMillis = duration / 6)) +
        slideInHorizontally(tween(duration, easing = EmphasizedEasing)) { width -> (if (forward) width else -width) / 6 }
}

@Composable
internal fun pageExit(forward: Boolean): ExitTransition {
    if (LocalReduceMotion.current) return fadeOut(tween(1))
    if (LocalAppStyle.current != ru.muz.settings.AppStyle.CLASSIC) return fadeOut(tween(animationDuration(110)))
    val duration = animationDuration(220)
    return fadeOut(tween(duration / 2)) +
        slideOutHorizontally(tween(duration, easing = EmphasizedExit)) { width -> (if (forward) -width else width) / 10 }
}

private fun screenDepth(key: String): Int = when {
    key == "login" || key == "restoring" || key == "main" -> 0
    key.startsWith("playlist:") -> 1
    key == "settings" -> 2
    else -> 1
}

@Composable
internal fun ScreenTransition(key: String, content: @Composable (String) -> Unit) {
    val forwardEnter = pageEnter(true)
    val forwardExit = pageExit(true)
    val backEnter = pageEnter(false)
    val backExit = pageExit(false)
    androidx.compose.animation.AnimatedContent(
        targetState = key,
        modifier = androidx.compose.ui.Modifier.fillMaxSize(),
        transitionSpec = {
            val forward = screenDepth(targetState) >= screenDepth(initialState)
            val transform = if (initialState == "player" || targetState == "player") {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                (if (forward) forwardEnter else backEnter) togetherWith (if (forward) forwardExit else backExit)
            }
            transform.targetContentZIndex = if (forward) 1f else 0f
            transform
        },
        label = "screen",
    ) { current ->
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxSize().background(AppBackground),
        ) { content(current) }
    }
}

@Composable
internal fun barEnter(): EnterTransition {
    if (LocalReduceMotion.current) return fadeIn(tween(1))
    return fadeIn(tween(animationDuration(220))) +
        expandVertically(tween(animationDuration(300), easing = EmphasizedEasing), expandFrom = androidx.compose.ui.Alignment.Bottom, clip = false)
}

@Composable
internal fun barExit(): ExitTransition {
    if (LocalReduceMotion.current) return fadeOut(tween(1))
    return fadeOut(tween(animationDuration(160))) +
        shrinkVertically(tween(animationDuration(260), easing = EmphasizedEasing), shrinkTowards = androidx.compose.ui.Alignment.Bottom, clip = false)
}
