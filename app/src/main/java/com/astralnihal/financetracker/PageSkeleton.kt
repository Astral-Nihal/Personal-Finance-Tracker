package com.astralnihal.financetracker

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun PageSkeleton(page: Skeleton, yearly: Boolean = false, hasPayments: Boolean = false) {
    SkeletonCanvas(Modifier.fillMaxSize().safeDrawingPadding().padding(pagePadding())) {
        when (page) {
            Skeleton.Home -> home()
            Skeleton.History -> history()
            Skeleton.Reports -> reports(yearly)
            Skeleton.Review -> review(hasPayments)
            Skeleton.Accounts -> accounts()
        }
    }
}

@Composable
internal fun SkeletonRows() {
    SkeletonCanvas(Modifier.fillMaxWidth().height(244.dp)) { transactions(0f, 4) }
}

// One draw pass per placeholder. No dummy list items, clickable controls or financial values.
@Composable
private fun SkeletonCanvas(modifier: Modifier, draw: Outline.() -> Unit) {
    val tone = lerp(ink, actionColor, .4f)
    val main = palette.main
    val accent = palette.accent
    Canvas(modifier.clipToBounds().semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        val width = size.width / density
        val height = size.height / density
        val rtl = layoutDirection == LayoutDirection.Rtl
        if (rtl) drawContext.transform.translate(size.width, 0f)
        scale(if (rtl) -density else density, density, Offset.Zero) {
            Outline(this, width, height, tone, main, accent).draw()
        }
        if (rtl) drawContext.transform.translate(-size.width, 0f)
    }
}

// Coordinates are dp within the same content insets as the loaded page.
private class Outline(
    private val canvas: DrawScope, private val w: Float, private val h: Float,
    tone: Color, main: Color, accent: Color
) {
    private val panel = tone.copy(alpha = .055f)
    private val line = tone.copy(alpha = .10f)
    private val strong = tone.copy(alpha = .16f)
    private val primary = main.copy(alpha = .18f)
    private val secondary = accent.copy(alpha = .18f)

    private fun block(x: Float, y: Float, width: Float, height: Float, color: Color = line, radius: Float = 20f) {
        if (y >= h || width <= 0f) return
        val r = minOf(width / 2, height / 2, radius)
        canvas.drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(r))
    }

    private fun title(fraction: Float) = block(0f, 10f, w * fraction, 28f, strong)

    private fun pair(y: Float, inset: Float) {
        val half = (w - inset * 2 - 12) / 2
        repeat(2) { i ->
            val x = inset + i * (half + 12)
            block(x, y, half * .43f, 10f)
            block(x, y + 18, half * .68f, 16f, strong)
        }
    }

    fun home() {
        block(0f, 5f, w * .28f, 13f)
        block(0f, 30f, w * .56f, 35f, strong)
        block(w - 48, 11f, 48f, 48f)
        val card = (w - 12) / 2
        repeat(2) { i ->
            val x = i * (card + 12)
            val tint = if (i == 0) primary else secondary
            block(x, 90f, card, 144f, tint, 24f)
            block(x + 16, 106f, 25f, 25f, line, 8f)
            block(x + 16, 171f, card * .42f, 11f)
            block(x + 16, 193f, card * .66f, 20f, strong)
            block(x, 310f, 34f, 34f, tint)
            block(x + 43, 310f, card * .32f, 10f)
            block(x + 43, 329f, card * .54f, 15f, strong)
        }
        block(0f, 268f, w * .44f, 19f, strong)
        block(w - 18, 269f, 18f, 18f)
        block(0f, 367f, w, 1f)
        block(0f, 395f, w * .43f, 19f, strong)
        block(w - 96, 380f, 96f, 48f, line, 15f)
        transactions(440f, 5)
    }

    fun history() {
        title(.32f)
        block(w * .54f, 0f, w * .46f, 48f)
        block(w * .54f + 14, 15f, 18f, 18f)
        block(w * .54f + 40, 19f, w * .18f, 10f)
        segments(4)
        val third = (w - 16) / 3
        repeat(3) { i ->
            val x = i * (third + 8)
            block(x, 116f, third, 48f, panel, 17f)
            block(x + 12, 134f, third * .47f, 12f)
            block(x + third - 22, 135f, 10f, 10f)
        }
        block(0f, 182f, w * .34f, 13f)
        transactions(224f, 1 + (h / 64).toInt())
    }

    fun transactions(top: Float, count: Int) {
        val available = (w - 148).coerceAtLeast(0f)
        repeat(count) { i ->
            val y = top + 64 * i
            if (y >= h) return
            block(0f, y + 3, 46f, 46f)
            block(58f, y + 9, available * (.78f - .12f * (i % 3)), 15f, strong)
            block(58f, y + 32, available * .48f, 10f)
            block(w - 76, y + 9, 76f, 15f, strong)
            block(w - 58, y + 32, 58f, 10f)
        }
    }

    private fun segments(count: Int, selected: Int = 0) {
        val slot = (w - 8) / count
        block(0f, 60f, w, 48f, panel, 16f)
        block(4 + slot * selected, 64f, slot, 40f, line, 12f)
        repeat(count) { block(4 + slot * (it + .22f), 78f, slot * .56f, 12f) }
    }

    fun reports(yearly: Boolean) {
        title(.34f)
        segments(2, if (yearly) 1 else 0)
        block(0f, 118f, 48f, 48f, line, 15f)
        block(w * .32f, 134f, w * .36f, 16f, strong)
        block(w - 48, 118f, 48f, 48f, line, 15f)
        block(0f, 176f, w, 154f, panel, 24f)
        block(16f, 194f, w * .29f, 12f)
        block(16f, 218f, w * .46f, 26f, strong)
        block(16f, 260f, w - 32, 1f)
        pair(276f, 16f)
        block(0f, 342f, w, 258f, panel, 24f)
        block(16f, 360f, w * .39f, 17f, strong)
        block(16f, 386f, w * .24f, 11f)
        if (yearly) {
            repeat(4) { block(16f, 417f + 34 * it, w - 32, 2f) }
        } else {
            // Empty paired tracks match the seven day chart without implying a trend.
            val slot = (w - 32) / 7
            repeat(7) {
                val x = 16 + slot * (it + .5f)
                block(x - 11, 416f, 9f, 92f)
                block(x + 2, 416f, 9f, 92f)
                block(x - 8, 518f, 16f, 10f)
            }
        }
        pair(550f, 16f)
        block(0f, 625f, w * .60f, 20f, strong)
        block(0f, 657f, w * .75f, 12f)
    }

    private fun actions(y: Float) {
        val button = (w - 42) / 2
        block(16f, y, button, 48f, line, 15f)
        block(26 + button, y, button, 48f, line, 15f)
    }

    fun review(hasPayments: Boolean) {
        title(.30f)
        block(0f, 60f, w, 156f, panel, 32f)
        block(16f, 81f, w * .49f, 19f, strong)
        block(16f, 119f, w * .77f, 13f)
        actions(150f)
        block(0f, 232f, w * .57f, 20f, strong)
        block(0f, 265f, w * .70f, 12f)
        if (!hasPayments) return
        block(0f, 310f, w, 244f, panel, 32f)
        block(16f, 328f, w * .28f, 11f)
        block(16f, 353f, w * .48f, 16f, strong)
        block(16f, 387f, w * .39f, 24f, strong)
        block(16f, 429f, w * .57f, 12f)
        block(16f, 455f, w * .41f, 12f)
        actions(490f)
    }

    fun accounts() {
        title(.41f)
        block(0f, 68f, w * .51f, 14f)
        block(0f, 102f, w, 224f, panel, 32f)
        repeat(2) { i ->
            val y = 102f + i * 72
            block(16f, y + 24, 24f, 24f, line, 7f)
            block(52f, y + 16, w * .27f, 15f, strong)
            block(52f, y + 41, w * .36f, 10f)
            block(w - 94, y + 27, 78f, 17f, strong)
            block(16f, y + 71, w - 32, 1f)
        }
        block(16f, 262f, w - 32, 48f, line, 16f)
        block(0f, 342f, w, 54f, strong, 17f)
        block(0f, 412f, w, 48f, panel, 17f)
        block(16f, 427f, w * .42f, 16f)
        repeat(3) { block(w - 78 + 21f * it, 426f, 20f, 20f, if (it == 1) primary else line) }
        block(0f, 476f, w, 112f, panel, 24f)
        repeat(2) { i ->
            block(16f, 497f + i * 56, w * (.45f - i * .08f), 14f)
            block(w - 32, 497f + i * 56, 14f, 14f)
        }
        block(16f, 532f, w - 32, 1f)
        block(0f, 604f, w, 48f, line, 15f)
    }
}
