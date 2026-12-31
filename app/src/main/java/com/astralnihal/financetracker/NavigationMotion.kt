package com.astralnihal.financetracker

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Change the layer, never the identity of a retained page or its saved form fields.
@Composable
internal fun Modifier.arrive(route: Any, direction: Int): Modifier {
    val enabled = LocalMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val offset = remember(route, enabled) {
        Animatable(if (enabled) direction.toFloat() else 0f)
    }
    LaunchedEffect(offset) {
        if (offset.value != 0f) offset.animateTo(0f, Motion.glide)
    }
    return graphicsLayer {
        translationX = offset.value * minOf(size.width * .12f, 56.dp.toPx()) * if (rtl) -1 else 1
        alpha = 1f - .12f * kotlin.math.abs(offset.value)
    }
}

@Stable
internal class BackPreview {
    var progress by mutableFloatStateOf(0f)
    var edge by mutableIntStateOf(1)
    val visible by derivedStateOf { progress > 0f }
    var rebound: Job? = null
}

@Composable
internal fun rememberBackPreview(
    enabled: Boolean, blocked: Boolean = false, onBack: () -> Unit
): BackPreview {
    val motion = LocalMotion.current
    val preview = remember(enabled, motion, blocked) { BackPreview() }
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onBack)
    val locked by rememberUpdatedState(blocked)
    PredictiveBackHandler(enabled = enabled) { events ->
        preview.rebound?.cancel()
        try {
            events.collect { event ->
                if (motion && !locked) {
                    preview.edge = if (event.swipeEdge == BackEventCompat.EDGE_RIGHT) -1 else 1
                    preview.progress = event.progress.coerceIn(0f, 1f)
                }
            }
            if (!locked) commit()
            preview.progress = 0f
        } catch (cancelled: CancellationException) {
            // Android cancels collection if the finger returns to the edge.
            preview.rebound = scope.launch {
                animate(preview.progress, 0f, animationSpec = Motion.glide) { value, _ ->
                    preview.progress = value.coerceIn(0f, 1f)
                }
            }
            throw cancelled
        }
    }
    return preview
}

internal fun Modifier.backTransform(preview: BackPreview): Modifier = graphicsLayer {
    val p = preview.progress
    translationX = preview.edge * p * 32.dp.toPx()
    scaleX = 1f - .07f * p
    scaleY = scaleX
    alpha = 1f - .18f * p
}
