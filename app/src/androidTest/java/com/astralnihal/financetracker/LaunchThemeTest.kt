package com.astralnihal.financetracker

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

@SdkSuppress(minSdkVersion = 31)
class LaunchThemeTest {
    @Test fun launchMatchesPaletteAndModeUnderBothSystemThemes() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        for (systemDark in listOf(false, true)) {
            val config = Configuration(app.resources.configuration)
            val night = if (systemDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
            val context = app.createConfigurationContext(config)
            for (p in palettes) for (mode in Mode.entries) {
                val themed = ContextThemeWrapper(context, p.launch.forMode(mode))
                val dark = mode == Mode.DARK || (mode == Mode.SYSTEM && systemDark)
                val expected = if (dark) lerp(p.dark, Color.Black, .55f) else lerp(p.light, Color.White, .90f)
                val attrs = themed.obtainStyledAttributes(intArrayOf(
                    android.R.attr.windowSplashScreenBackground, android.R.attr.windowSplashScreenAnimatedIcon))
                val label = "${p.name} $mode systemDark=$systemDark"
                try {
                    val actual = attrs.getColor(0, 0)
                    for (shift in listOf(0, 8, 16, 24)) {
                        val delta = ((expected.toArgb() shr shift) and 255) - ((actual shr shift) and 255)
                        org.junit.Assert.assertTrue(label, abs(delta) <= 1)
                    }
                    val icon = requireNotNull(attrs.getDrawable(1))
                    bitmap.eraseColor(0)
                    icon.setBounds(0, 0, 144, 144)
                    icon.draw(Canvas(bitmap))
                    assertEquals(label, p.dark.toArgb(), bitmap.getPixel(72, 105))
                    assertEquals(label, p.accent.toArgb(), bitmap.getPixel(83, 76))
                } finally {
                    attrs.recycle()
                }
            }
        }
    }
}
