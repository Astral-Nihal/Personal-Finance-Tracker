package com.astralnihal.financetracker

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal val pageInset = 18.dp
internal val panelInset = 16.dp
internal val sectionGap = 12.dp
internal val controlGap = 8.dp
internal val selectionInset = 4.dp
internal val fieldRadius = 16.dp
internal val glassShape = RoundedCornerShape(24.dp)
internal val fieldShape = RoundedCornerShape(fieldRadius)
internal val controlPanelShape = RoundedCornerShape(fieldRadius + panelInset)
internal val modalShape = RoundedCornerShape(fieldRadius + pageInset)
internal val menuSelectionShape = RoundedCornerShape(fieldRadius - selectionInset)

// Scaffold measures the dock, including system navigation, at layout time.
// Forward its live padding to scroll content instead of shrinking the viewport.
internal val LocalPageInsets = compositionLocalOf<PaddingValues> { PaddingValues(0.dp) }

@Composable
internal fun pagePadding(): PaddingValues {
    val bars = LocalPageInsets.current
    return remember(bars) {
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = pageInset
            override fun calculateRightPadding(layoutDirection: LayoutDirection) = pageInset
            override fun calculateTopPadding(): Dp = bars.calculateTopPadding() + pageInset
            override fun calculateBottomPadding(): Dp = bars.calculateBottomPadding() + pageInset
        }
    }
}

// Keep focus requests inside the unobscured part of a page, including when the
// keyboard opens. Nested menus and horizontal text fields use their own viewport.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PageViewport(bars: PaddingValues, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val height = remember { mutableIntStateOf(0) }
    val parent = LocalBringIntoViewSpec.current
    val focus = remember(bars, density, parent) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize != height.intValue.toFloat()) {
                    return parent.calculateScrollDistance(offset, size, containerSize)
                }
                val top = with(density) { (bars.calculateTopPadding() + controlGap).toPx() }
                val bottom = with(density) { (bars.calculateBottomPadding() + controlGap).toPx() }
                return parent.calculateScrollDistance(offset - top, size, (containerSize - top - bottom).coerceAtLeast(1f))
            }
        }
    }
    CompositionLocalProvider(LocalPageInsets provides bars, LocalBringIntoViewSpec provides focus) {
        Box(Modifier.fillMaxSize().onSizeChanged { height.intValue = it.height }
            .consumeWindowInsets(bars).pageEdges(bars)) { content() }
    }
}

// Fade scrolling content under the system icons and the floating navigation row.
// Cache both brushes until the viewport, insets or color scheme changes.
@Composable
private fun Modifier.pageEdges(bars: PaddingValues): Modifier {
    val base = if (night) palette.dark else palette.light
    val canvas = lerp(base, if (night) Color.Black else Color.White, if (night) .55f else .90f)
    val topTone = lerp(canvas, base, if (night) .52f else .30f)
    val bottomTone = lerp(canvas, base, .13f)
    return drawWithCache {
        val top = bars.calculateTopPadding().toPx()
        val bottom = bars.calculateBottomPadding().toPx()
        val fade = pageInset.toPx()
        val start = size.height - bottom - fade
        val topWash = Brush.verticalGradient(
            0f to topTone, top / (top + fade) to topTone.copy(alpha = .92f), 1f to topTone.copy(alpha = 0f),
            endY = top + fade
        )
        val bottomWash = Brush.verticalGradient(
            0f to bottomTone.copy(alpha = 0f), fade / (bottom + fade) to bottomTone.copy(alpha = .92f), 1f to bottomTone,
            startY = start, endY = size.height
        )
        onDrawWithContent {
            drawContent()
            if (top > 0f) drawRect(topWash, size = Size(size.width, top + fade))
            if (bottom > 0f) drawRect(bottomWash, Offset(0f, start), Size(size.width, bottom + fade))
        }
    }
}
