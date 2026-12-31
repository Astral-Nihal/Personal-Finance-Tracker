package com.astralnihal.financetracker

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class AmountColorTest {
    @Test fun signsStayDistinctAndReadableAcrossPalettes() {
        for (theme in palettes) for (dark in listOf(false, true)) {
            val label = "${theme.name}, dark=$dark"
            val income = theme.amountColor(Kind.INCOME, dark)
            val expense = theme.amountColor(Kind.EXPENSE, dark)
            assertTrue(label, income.green > maxOf(income.red, income.blue))
            assertTrue(label, expense.red > maxOf(expense.green, expense.blue))

            // Check both the canvas and the strongest part of its radial wash.
            val base = if (dark) theme.dark else theme.light
            val canvas = if (dark) lerp(base, Color.Black, .55f) else lerp(base, Color.White, .90f)
            val wash = base.copy(alpha = if (dark) .76f else .41f).compositeOver(canvas)
            for (background in listOf(canvas, wash)) for (text in listOf(income, expense)) {
                val a = text.luminance() + .05f
                val b = background.luminance() + .05f
                val contrast = maxOf(a, b) / minOf(a, b)
                assertTrue("$label, contrast=$contrast", contrast >= 4.5f)
            }
        }
    }
}
