package com.astralnihal.financetracker

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal val LocalMotion = compositionLocalOf { true }

// A null interaction source lets Compose create the indication lazily on first
// input. Idle rows need neither an animation coroutine nor their own GPU layer.
private data class PressIndication(val depth: Float) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource) = PressNode(interactionSource, depth)
}

private class PressNode(private val source: InteractionSource, private val depth: Float) :
    Modifier.Node(), DrawModifierNode {
    private val factor = Animatable(1f)

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.filterIsInstance<PressInteraction>().collectLatest { event ->
                val pressed = event is PressInteraction.Press
                factor.animateTo(if (pressed) depth else 1f,
                    spring(dampingRatio = .82f, stiffness = if (pressed) 1800f else 580f))
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (factor.value == 1f) drawContent()
        else scale(factor.value) { this@draw.drawContent() }
    }
}

private val regularPress = PressIndication(.96f)
private val tabPress = PressIndication(.90f)

@Composable
internal fun pressIndication(tab: Boolean = false): IndicationNodeFactory? =
    if (!LocalMotion.current) null else if (tab) tabPress else regularPress

@Composable
internal fun Modifier.touch(label: String? = null, action: () -> Unit): Modifier =
    clickable(null, pressIndication(), role = Role.Button, onClickLabel = label, onClick = action)

@Composable
internal fun ChangingAmount(value: String, style: TextStyle, color: Color = ink) {
    if (!LocalMotion.current) {
        Text(value, style = style, color = color)
        return
    }
    // Draw one value and never resize a parent between two competing text layouts.
    var previous by remember { mutableStateOf(value) }
    val reveal = remember { Animatable(1f) }
    LaunchedEffect(value) {
        if (previous != value) {
            previous = value
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
        }
    }
    Text(value, style = style, color = color, modifier = Modifier.graphicsLayer {
        translationY = (1f - reveal.value) * 6.dp.toPx()
        alpha = .58f + .42f * reveal.value
    })
}

// Paths use a shared 24-unit grid and rounded strokes at every size.
internal enum class Mark(val path: String) {
    HOME("M3 10L12 3L21 10V19Q21 21 19 21H15V14H9V21H5Q3 21 3 19Z"),
    HISTORY("M3 12A9 9 0 1 0 6 5.3L3 8M3 3V8H8M12 7V12L15.5 14.5"),
    REPORT("M4 19V13M12 19V4M20 19V9"),
    REVIEW("M3 14L6 5Q6 4 8 4H16Q18 4 18 5L21 14V18Q21 20 19 20H5Q3 20 3 18ZM3 14H8L10 16H14L16 14H21"),
    WALLET("M20 8H6Q3 8 3 5.5Q3 3 6 3H17V8M3 6V18Q3 21 6 21H20V8M20 12H16A2.5 2.5 0 0 0 16 17H20"),
    BANK("M2 9L12 3L22 9ZM5 12V17M12 12V17M19 12V17M3 21H21"),
    CASH("M3 5H21V17H3ZM7 21H18M9 11A3 3 0 1 0 15 11A3 3 0 1 0 9 11M6 11H6.1M18 11H18.1"),
    FOOD("M4 3V8Q4 11 8 11Q12 11 12 8V3M8 3V21M19 21V3Q15 5 15 13H19"),
    SHOP("M5 8H19L21 21H3ZM9 10V6A3 3 0 0 1 15 6V10"),
    TRAVEL("M5 18L6 21M19 18L18 21M4 16V7Q4 3 12 3Q20 3 20 7V16Q20 18 18 18H6Q4 18 4 16ZM4 12H20M8 15H8.1M16 15H16.1"),
    BILLS("M5 3L8 5L12 3L16 5L19 3V21L16 19L12 21L8 19L5 21ZM9 10H15M9 14H13"),
    HEALTH("M9 3H15V9H21V15H15V21H9V15H3V9H9Z"),
    WORK("M3 8H21V20H3ZM9 8V4H15V8M3 12Q12 16 21 12M12 13V16"),
    MOVE("M3 8H20L16 4M21 16H4L8 20"),
    PLUS("M5 12H19M12 5V19"),
    IN("M18 6L6 18M6 7V18H17"),
    OUT("M6 18L18 6M18 17V6H7"),
    SEARCH("M17 10A7 7 0 1 0 3 10A7 7 0 1 0 17 10M15 15L21 21"),
    UP("M6 15L12 9L18 15"),
    TRASH("M3 6H21M9 6V3H15V6M6 6L7 20Q7 21 9 21H15Q17 21 17 20L18 6M10 10V17M14 10V17"),
    EDIT("M4 16L16 4Q18 2 20 4Q22 6 20 8L8 20L3 21ZM14 6L18 10"),
    DATE("M4 7Q4 5 6 5H18Q20 5 20 7V19Q20 21 18 21H6Q4 21 4 19ZM8 3V7M16 3V7M4 10H20M8 15H10"),
    DOWN("M6 9L12 15L18 9"),
    PREV("M15 5L8 12L15 19"),
    NEXT("M9 5L16 12L9 19"),
    CLOSE("M6 6L18 18M18 6L6 18"),
    CHECK("M4 12L10 18L20 6");

    val outline by lazy { PathParser().parsePathString(path).toPath() }
}

@Composable
internal fun Glyph(mark: Mark, color: Color = ink, sizeDp: Dp = 22.dp) {
    val path = mark.outline
    Canvas(Modifier.size(sizeDp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(if (mark == Mark.REPORT) 3.3f else 1.85f,
                cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun SliderTabs(labels: List<String>, selected: Int, change: (Int) -> Unit,
                        marks: List<Mark>? = null, pending: Int = 0) {
    val dock = marks != null
    val position by animateFloatAsState(selected.toFloat(),
        animationSpec = if (LocalMotion.current) spring(.92f, 720f) else snap(), label = "Selection")
    val shape = RoundedCornerShape(if (dock) 30.dp else 18.dp)
    val selectedColor = if (night) Color.White.copy(alpha = .16f) else Color.White.copy(alpha = .96f)
    Box(Modifier.fillMaxWidth().glass(shape, if (dock) Color.Transparent else ink.copy(alpha = .075f)).padding(4.dp)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / labels.size)
                .graphicsLayer { translationX = position * size.width
                    scaleX = 1f + kotlin.math.abs(position - selected).coerceAtMost(1f) * .14f }
                .background(selectedColor, shape).border(.8.dp, Color.White.copy(alpha = .32f), shape))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { i, label ->
                val active = i == selected
                val tint = if (active) actionColor else muted
                Column(Modifier.weight(1f)
                    .selectable(active, null, indication = pressIndication(tab = true), role = if (dock) Role.Tab else Role.RadioButton) { change(i) }
                    .heightIn(min = if (dock) 54.dp else 40.dp).padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (marks != null) {
                        Box {
                            Glyph(marks[i], tint, 21.dp)
                            if (i == 3 && pending > 0) Box(Modifier.align(Alignment.TopEnd).offset(9.dp, (-4).dp)
                                .background(actionColor, CircleShape).defaultMinSize(15.dp, 15.dp),
                                contentAlignment = Alignment.Center) {
                                Text(pending.toString(), color = onFill(actionColor), fontSize = 10.sp, lineHeight = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(label, color = tint, fontSize = if (dock) 10.sp else 14.sp,
                        lineHeight = if (dock) 13.sp else 19.sp, maxLines = 1,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun Hairline(modifier: Modifier = Modifier, color: Color = ink.copy(alpha = .10f)) {
    Spacer(modifier.fillMaxWidth().height(1.dp).background(color))
}

@Composable
internal fun MorphGlyph(mark: Mark, color: Color) {
    if (!LocalMotion.current) return Glyph(mark, color, 18.dp)
    AnimatedContent(mark, transitionSpec = {
        fadeIn(tween(170)) togetherWith fadeOut(tween(125))
    }, label = "Icon") { icon ->
        val blur by transition.animateDp(label = "Soft edge") { if (it == EnterExitState.Visible) 0.dp else 5.dp }
        Box(Modifier.blur(blur, BlurredEdgeTreatment.Unbounded)) { Glyph(icon, color, 18.dp) }
    }
}

@Composable
internal fun Modifier.maskedEntrance(): Modifier {
    if (!LocalMotion.current) return this
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(245, easing = LinearOutSlowInEasing)) }
    return drawWithContent {
        val t = reveal.value
        if (t == 1f) drawContent() else {
            val mask = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, size.maxDimension * .72f * t)) }
            clipPath(mask) { this@drawWithContent.drawContent() }
        }
    }
}

@Composable
internal fun Modifier.rubberBand(): Modifier {
    if (!LocalMotion.current) return this
    val limit = with(LocalDensity.current) { 72.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val connection = remember(limit) {
        object : NestedScrollConnection {
            var rebound: kotlinx.coroutines.Job? = null
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || drag * available.y >= 0f) return Offset.Zero
                rebound?.cancel()
                val unwind = if (drag > 0f) maxOf(-drag, available.y) else minOf(-drag, available.y)
                drag += unwind
                return Offset(0f, unwind)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
                rebound?.cancel()
                drag += available.y * .36f * (1f - kotlin.math.abs(drag) / limit).coerceIn(0f, 1f)
                drag = drag.coerceIn(-limit, limit)
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag != 0f) {
                    rebound?.cancel()
                    rebound = scope.launch { animate(drag, 0f, animationSpec = spring(.79f, 420f)) { y, _ -> drag = y } }
                }
                return Velocity.Zero
            }
        }
    }
    return clipToBounds().graphicsLayer { translationY = drag }.nestedScroll(connection)
}

@Composable
internal fun LoadingLedger() {
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        listOf(.35f, .64f, 1f, 1f, .48f, 1f, 1f, 1f).forEachIndexed { i, width ->
            Spacer(Modifier.fillMaxWidth(width).height(listOf(18, 44, 132, 108, 26, 58, 58, 58)[i].dp)
                .background(ink.copy(alpha = .075f), glassShape))
        }
    }
}

@Composable
internal fun Confirmation(message: String) {
    val motion = LocalMotion.current
    val pulse = remember { Animatable(if (motion) .7f else 1f) }
    LaunchedEffect(Unit) { pulse.animateTo(1f, spring(.48f, 530f)) }
    Row(Modifier.graphicsLayer { scaleX = pulse.value; scaleY = pulse.value }
        .background(ink, CircleShape).padding(horizontal = 16.dp, vertical = 12.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
        Glyph(Mark.CHECK, onFill(ink), 19.dp)
        Text("  $message", color = onFill(ink))
    }
}

