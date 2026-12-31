package com.astralnihal.financetracker

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.animateColorAsState
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat

// Main, Accent, Lighter, Darker from golden_ratio_palettes.csv.
internal data class Palette(val name: String, val main: Color, val accent: Color, val light: Color, val dark: Color,
                            val launch: LaunchStyles)

internal data class LaunchStyles(val system: Int, val light: Int, val dark: Int) {
    fun forMode(mode: Mode) = when (mode) {
        Mode.SYSTEM -> system
        Mode.LIGHT -> light
        Mode.DARK -> dark
    }
}
internal val palettes = listOf(
    Palette("Desert Clay", Color(0xFFD48948), Color(0xFF6E52F2), Color(0xFFCFB39A), Color(0xFF51341C),
        LaunchStyles(R.style.LaunchDesertClay, R.style.LaunchDesertClay_Light, R.style.LaunchDesertClay_Dark)),
    Palette("Electric Orchid", Color(0xFF9C52F2), Color(0xFF52F26D), Color(0xFFB39ACF), Color(0xFF3C1F5C),
        LaunchStyles(R.style.LaunchElectricOrchid, R.style.LaunchElectricOrchid_Light, R.style.LaunchElectricOrchid_Dark)),
    Palette("Coastal Mist", Color(0xFF64B5BF), Color(0xFFF2DD7F), Color(0xFFA9CACF), Color(0xFF264549),
        LaunchStyles(R.style.LaunchCoastalMist, R.style.LaunchCoastalMist_Light, R.style.LaunchCoastalMist_Dark)),
    Palette("Copper Kiln", Color(0xFFB16B40), Color(0xFF6558F2), Color(0xFFCFAF9C), Color(0xFF442918),
        LaunchStyles(R.style.LaunchCopperKiln, R.style.LaunchCopperKiln_Light, R.style.LaunchCopperKiln_Dark)),
    Palette("Deep Cobalt", Color(0xFF1150AF), Color(0xFFAFF218), Color(0xFF87A4CF), Color(0xFF061F43),
        LaunchStyles(R.style.LaunchDeepCobalt, R.style.LaunchDeepCobalt_Light, R.style.LaunchDeepCobalt_Dark)),
    Palette("Mint Sorbet", Color(0xFF88FFCC), Color(0xFFF2A181), Color(0xFFAACFBF), Color(0xFF34614E),
        LaunchStyles(R.style.LaunchMintSorbet, R.style.LaunchMintSorbet_Light, R.style.LaunchMintSorbet_Dark)),
    Palette("Blaze Sunset", Color(0xFFE56D00), Color(0xFF2D00F2), Color(0xFFCFA580), Color(0xFF572A00),
        LaunchStyles(R.style.LaunchBlazeSunset, R.style.LaunchBlazeSunset_Light, R.style.LaunchBlazeSunset_Dark)),
    Palette("Emerald Grove", Color(0xFF208468), Color(0xFFF2893B), Color(0xFF93CFBE), Color(0xFF0C3228),
        LaunchStyles(R.style.LaunchEmeraldGrove, R.style.LaunchEmeraldGrove_Light, R.style.LaunchEmeraldGrove_Dark))
)
private val defaultPalette = palettes.first { it.name == "Deep Cobalt" }
internal enum class Mode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

// Main and accent can both be green. Tint stable money colors with the theme's
// surface tone so changing palettes never reverses the meaning of a sign.
internal fun Palette.amountColor(kind: Kind, darkMode: Boolean): Color {
    val base = when (kind) {
        Kind.INCOME -> if (darkMode) Color(0xFF68F0AC) else Color(0xFF00643C)
        Kind.EXPENSE -> if (darkMode) Color(0xFFFFAAA6) else Color(0xFFAA203A)
    }
    return lerp(base, if (darkMode) light else dark, .18f)
}

private data class Appearance(
    val income: Color,
    val expense: Color,
    val colors: Palette,
    val mode: Mode,
    val dark: Boolean,
    val choose: (Palette) -> Unit,
    val setMode: (Mode) -> Unit,
    val reduce: Boolean,
    val setReduce: (Boolean) -> Unit
)

private val LocalAppearance = staticCompositionLocalOf<Appearance> { error("Missing GlassTheme") }
internal val palette: Palette @Composable get() = LocalAppearance.current.colors
internal val night: Boolean @Composable get() = LocalAppearance.current.dark
internal val incomeText: Color @Composable get() = LocalAppearance.current.income
internal val expenseText: Color @Composable get() = LocalAppearance.current.expense
internal val ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val actionColor: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val glassShape = RoundedCornerShape(24.dp)
internal val fieldShape = RoundedCornerShape(17.dp)
internal fun onFill(fill: Color) = if (fill.luminance() > .179f) Color.Black else Color.White

@Composable
internal fun TrackerTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("appearance", 0) }
    var p by remember { mutableStateOf(palettes.find { it.name == prefs.getString("theme", null) } ?: defaultPalette) }
    var mode by remember { mutableStateOf(Mode.entries.find { it.name == prefs.getString("mode", null) } ?: Mode.SYSTEM) }
    var reduce by remember { mutableStateOf(prefs.getBoolean("reduceMotion", false)) }
    // Android draws the starting window before Compose can read the preferences.
    // Persist the matching resource on first run after an upgrade and on each change.
    val activity = context as? Activity
    LaunchedEffect(activity, p, mode) {
        if (Build.VERSION.SDK_INT >= 31) {
            activity?.splashScreen?.setSplashScreenTheme(p.launch.forMode(mode))
        }
    }
    GlassTheme(p, mode, { choice ->
        p = choice
        prefs.edit().putString("theme", choice.name).apply()
    }, { value ->
        mode = value
        prefs.edit().putString("mode", value.name).apply()
    }, reduce, { value ->
        reduce = value
        prefs.edit().putBoolean("reduceMotion", value).apply()
    }) {
        val dark = night
        val window = activity?.window
        SideEffect {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        content()
    }
}

@Composable
internal fun GlassTheme(p: Palette, mode: Mode, choose: (Palette) -> Unit, setMode: (Mode) -> Unit,
                        reduce: Boolean = false, setReduce: (Boolean) -> Unit = {}, content: @Composable () -> Unit) {
    var systemMotion by remember { mutableStateOf(android.animation.ValueAnimator.areAnimatorsEnabled()) }
    LifecycleResumeEffect(Unit) {
        systemMotion = android.animation.ValueAnimator.areAnimatorsEnabled()
        onPauseOrDispose {}
    }
    val motion = systemMotion && !reduce
    val dark = mode == Mode.DARK || (mode == Mode.SYSTEM && isSystemInDarkTheme())
    val base by animateColorAsState(if (dark) p.dark else p.light, Motion.focus(motion), label = "Canvas")
    val shade = if (dark) Color.Black else Color.White
    val text = if (dark) Color(0xFFF6F9FF) else lerp(p.dark, Color.Black, .62f)
    val panel = lerp(if (dark) p.dark else p.light, shade, if (dark) .60f else .93f)
    val action = if (dark) lerp(p.light, Color.White, .47f) else lerp(p.dark, Color.Black, .24f)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = action, onPrimary = onFill(action), primaryContainer = p.main, onPrimaryContainer = onFill(p.main),
        secondary = action, onSecondary = onFill(action), secondaryContainer = p.accent, onSecondaryContainer = onFill(p.accent),
        surface = panel, surfaceTint = Color.Transparent, onSurface = text, background = if (dark) p.dark else p.light, onBackground = text,
        surfaceContainer = panel, surfaceContainerHigh = panel, surfaceContainerHighest = lerp(panel, text, .08f),
        surfaceVariant = panel, onSurfaceVariant = text.copy(alpha = .78f), outline = text.copy(alpha = .42f),
        outlineVariant = text.copy(alpha = .16f), inverseSurface = text, inverseOnSurface = panel, inversePrimary = base
    )
    val income = remember(p, dark) { p.amountColor(Kind.INCOME, dark) }
    val expense = remember(p, dark) { p.amountColor(Kind.EXPENSE, dark) }
    CompositionLocalProvider(LocalAppearance provides Appearance(income, expense, p, mode, dark, choose, setMode, reduce, setReduce),
        LocalMotion provides motion,
        LocalOverscrollFactory provides null,
        LocalContentColor provides text) {
        MaterialTheme(colorScheme = scheme, shapes = Shapes(small = fieldShape, medium = fieldShape, large = glassShape),
            typography = Typography(
                headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp),
                headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
                titleLarge = TextStyle(fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold),
                titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold)
            )) {
            Box(Modifier.fillMaxSize()) {
                Canvas(Modifier.matchParentSize()) {
                    val canvas = lerp(base, shade, if (dark) .55f else .90f)
                    drawRect(canvas)
                    drawRect(Brush.radialGradient(listOf(base.copy(alpha = if (dark) .76f else .41f),
                        base.copy(alpha = 0f)), Offset(size.width * .87f, 0f), size.width * 1.12f))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, canvas, base.copy(alpha = .13f))))
                }
                content()
            }
        }
    }
}

@Composable
internal fun Modifier.glass(shape: Shape = glassShape, tint: Color = Color.Transparent): Modifier {
    val base = if (night) lerp(palette.dark, Color.Black, .52f) else Color.White
    val top = if (night) lerp(palette.light, base, .74f) else Color.White
    val sheen = Brush.linearGradient(listOf(top.copy(alpha = .68f), base.copy(alpha = .46f), base.copy(alpha = .64f)))
    val rim = Brush.linearGradient(listOf(Color.White.copy(alpha = if (night) .33f else .95f),
        Color.White.copy(alpha = .06f), Color.White.copy(alpha = if (night) .16f else .58f)))
    return clip(shape).background(sheen).background(tint).border(1.dp, rim, shape)
}

@Composable
internal fun GlassPanel(modifier: Modifier = Modifier, tint: Color = Color.Transparent,
                        hero: Boolean = false, content: @Composable () -> Unit) {
    val surface = if (hero) actionColor.copy(alpha = .09f) else MaterialTheme.colorScheme.surface.copy(alpha = .84f)
    Box(modifier.clip(glassShape).background(surface).background(tint)) { content() }
}

@Composable
internal fun PrimaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                           content: @Composable RowScope.() -> Unit) {
    val fill = if (night) palette.accent else palette.dark
    val edge = lerp(fill, onFill(fill), .10f)
    val surface = Modifier.clip(fieldShape)
        .background(Brush.linearGradient(listOf(edge, fill)))
        .border(1.dp, Color.White.copy(alpha = .19f), fieldShape)
    BareAction(onClick, modifier.heightIn(min = 54.dp), enabled, if (enabled) onFill(fill) else muted,
        surface = if (enabled) surface else Modifier.background(ink.copy(alpha = .10f), fieldShape),
        content = content)
}

@Composable
internal fun GlassButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                         contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                         content: @Composable RowScope.() -> Unit) {
    BareAction(onClick, modifier, enabled, ink, contentPadding, Modifier.glass(fieldShape), content)
}

@Composable
internal fun ChoiceChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val fill by animateColorAsState(if (selected) actionColor else ink.copy(alpha = .06f),
        Motion.focus(LocalMotion.current), label = "Filter")
    BareAction(onClick, modifier.semantics { this.selected = selected },
        enabled, if (selected) onFill(actionColor) else ink, surface = Modifier.background(fill, fieldShape)) { label() }
}

@Composable
internal fun PalettePicker(compact: Boolean = false) {
    val appearance = LocalAppearance.current
    var showing by remember { mutableStateOf(false) }
    val p = palette
    Row(Modifier.touch { showing = true }.glass(if (compact) CircleShape else fieldShape)
        .semantics { contentDescription = "Color theme, ${p.name}" }
        .heightIn(min = 48.dp).padding(horizontal = if (compact) 8.dp else 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (!compact) Text("Appearance", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (compact) Box(Modifier.size(32.dp).background(
            Brush.sweepGradient(listOf(p.light, p.main, p.dark, p.accent, p.light)), CircleShape),
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(14.dp).background(MaterialTheme.colorScheme.surface, CircleShape))
        } else Swatches(p)
        if (!compact) {
            Text(p.name, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
            Glyph(Mark.NEXT, muted, 16.dp)
        }
    }
    if (showing) Prompt(onDismissRequest = { showing = false }, title = { Text("Appearance") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SliderTabs(Mode.entries.map { it.label }, appearance.mode.ordinal, { appearance.setMode(Mode.entries[it]) })
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Reduce motion", Modifier.weight(1f), color = ink)
                    SquashSwitch(appearance.reduce, appearance.setReduce, Modifier.semantics { contentDescription = "Reduce motion" })
                }
                palettes.forEach { option ->
                    val selected = p == option
                    Row(Modifier.fillMaxWidth().clip(fieldShape)
                        .background(if (selected) actionColor.copy(alpha = .13f) else Color.Transparent)
                        .touch { appearance.choose(option); showing = false }
                        .padding(horizontal = 10.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Swatches(option)
                        Text(option.name, Modifier.padding(start = 10.dp).weight(1f), color = ink,
                            style = MaterialTheme.typography.labelLarge)
                        if (selected) Glyph(Mark.CHECK, actionColor)
                    }
                }
            }
        }, confirmButton = { Action({ showing = false }, mark = Mark.CHECK) { Text("Close") } })
}

@Composable
private fun Swatches(p: Palette) {
    Row(horizontalArrangement = Arrangement.spacedBy((-5).dp)) {
        listOf(p.main, p.accent, p.light, p.dark).forEach {
            Box(Modifier.size(20.dp).background(it, CircleShape).border(1.dp, Color.White.copy(alpha = .7f), CircleShape))
        }
    }
}
