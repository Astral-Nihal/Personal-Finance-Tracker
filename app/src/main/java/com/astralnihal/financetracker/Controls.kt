package com.astralnihal.financetracker

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val pageInset = 18.dp

@Composable
internal fun FormHeader(title: String, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = ink)
        action()
    }
}

@Composable
internal fun Action(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                    mark: Mark? = null, destructive: Boolean = false, content: @Composable RowScope.() -> Unit) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else actionColor
    val shape = RoundedCornerShape(15.dp)
    val surface = Modifier.clip(shape)
        .background(tint.copy(alpha = if (destructive) .095f else .075f))
        .border(1.dp, tint.copy(alpha = if (destructive) .20f else .11f), shape)
    BareAction(onClick, modifier, enabled, tint, surface = surface) {
        if (mark != null) {
            Glyph(mark, tint, 17.dp)
            Spacer(Modifier.width(7.dp))
        }
        content()
    }
}

@Composable
internal fun CancelAction(close: () -> Unit, enabled: Boolean = true) {
    Action(close, enabled = enabled, mark = Mark.CLOSE) { Text("Cancel") }
}

@Composable
internal fun BareAction(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                    tint: Color = actionColor, padding: PaddingValues = PaddingValues(horizontal = 12.dp),
                    surface: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.then(if (enabled) Modifier else Modifier.graphicsLayer { alpha = .68f })
        .clickable(null, pressIndication(), enabled, role = Role.Button, onClick = onClick).then(surface)
        .defaultMinSize(48.dp, 48.dp).padding(padding),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = (-.2).sp)) { content() }
        }
    }
}

@Composable
internal fun SoftField(value: String, change: (String) -> Unit, modifier: Modifier = Modifier,
                       label: @Composable () -> Unit, prefix: (@Composable () -> Unit)? = null,
                       isError: Boolean = false, supportingText: (@Composable () -> Unit)? = null,
                       visualTransformation: VisualTransformation = VisualTransformation.None,
                       keyboardOptions: KeyboardOptions = KeyboardOptions.Default) {
    var active by remember { mutableStateOf(false) }
    val tint by animateColorAsState(when {
        isError -> MaterialTheme.colorScheme.error
        active -> actionColor
        else -> muted
    }, Motion.focus(LocalMotion.current), label = "Field focus")
    BasicTextField(value, change, modifier.fillMaxWidth().onFocusChanged { active = it.isFocused }
        .glass(fieldShape, tint.copy(alpha = .045f))
        .border(1.dp, tint.copy(alpha = if (active || isError) .72f else .09f), fieldShape)
        .padding(horizontal = 16.dp, vertical = 11.dp),
        singleLine = true, visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        textStyle = MaterialTheme.typography.titleMedium.copy(color = ink), cursorBrush = SolidColor(tint)) { field ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CompositionLocalProvider(LocalContentColor provides tint) {
                ProvideTextStyle(MaterialTheme.typography.labelMedium, label)
                Row(verticalAlignment = Alignment.CenterVertically) { prefix?.invoke(); field() }
                supportingText?.let { ProvideTextStyle(MaterialTheme.typography.bodySmall, it) }
            }
        }
    }
}

@Composable
internal fun SquashSwitch(checked: Boolean, change: (Boolean) -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val motion = LocalMotion.current
    val haptics = LocalHapticFeedback.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val x by animateFloatAsState(if (checked) 1f else 0f, if (motion) Motion.settle else snap(), label = "Thumb")
    val squeeze by animateFloatAsState(if (pressed) 1f else 0f,
        if (!motion) snap() else if (pressed) Motion.press else Motion.release, label = "Squash")
    val off = ink.copy(alpha = .19f)
    val on = actionColor
    Box(modifier.toggleable(checked, source, null, role = Role.Switch) {
        haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        change(it)
    }
        .height(48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(54.dp, 32.dp).drawBehind {
            val radius = size.height / 2
            drawRoundRect(lerp(off, on, x.coerceIn(0f, 1f)),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
        }.padding(4.dp)) {
            Box(Modifier.size(24.dp).graphicsLayer {
                val t = x.coerceIn(0f, 1f)
                val squash = if (motion) maxOf(squeeze, 2.4f * t * (1f - t)) else 0f
                translationX = 22.dp.toPx() * x * if (rtl) -1 else 1
                transformOrigin = TransformOrigin(if (rtl) 1f - t else t, .5f)
                scaleX = 1f + squash * .28f
                scaleY = 1f - squash * .12f
            }.background(if (checked) onFill(on) else Color.White, CircleShape))
        }
    }
}

@Composable
internal fun Prompt(onDismissRequest: () -> Unit, title: @Composable () -> Unit,
                    text: @Composable () -> Unit, confirmButton: @Composable () -> Unit,
                    dismissButton: (@Composable () -> Unit)? = null) {
    Dialog(onDismissRequest) {
        Column(Modifier.fillMaxWidth().maskedEntrance().clip(glassShape)
            .background(MaterialTheme.colorScheme.surface).glass().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ProvideTextStyle(MaterialTheme.typography.titleLarge, title)
            Box(Modifier.weight(1f, fill = false).rubberBand().verticalScroll(rememberScrollState())) { text() }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (dismissButton != null) Box(Modifier.weight(1f, fill = false)) { dismissButton() }
                Box(Modifier.weight(1f, fill = false)) { confirmButton() }
            }
        }
    }
}

internal class MenuChoice<T>(
    val title: String, val options: List<T>, val current: T,
    val label: (T) -> String, val choose: (T) -> Unit
) {
    @Composable
    fun Rows(enabled: Boolean, close: () -> Unit) {
        options.forEach { option ->
            val active = current == option
            Row(Modifier.fillMaxWidth().background(if (active) actionColor.copy(alpha = .10f) else Color.Transparent, fieldShape)
                .clickable(null, pressIndication(), enabled, role = Role.Button) { close(); choose(option) }.semantics { selected = active }
                .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label(option), Modifier.weight(1f), color = if (active) actionColor else ink,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                if (active) Glyph(Mark.CHECK, actionColor, 18.dp)
            }
        }
    }
}

@Composable
internal fun InlineMenus(vararg menus: MenuChoice<*>) {
    var open by remember(menus.size) { mutableIntStateOf(-1) }
    val focus = LocalFocusManager.current
    val visible = LocalTabActive.current
    BackHandler(visible && open >= 0) { open = -1 }
    if (!visible && open >= 0) SideEffect { open = -1 }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            menus.forEachIndexed { index, menu ->
                val active = open == index
                val tint = if (active) onFill(actionColor) else ink
                BareAction({
                    focus.clearFocus()
                    open = if (active) -1 else index
                }, Modifier.weight(1f).semantics { stateDescription = if (active) "Expanded" else "Collapsed" },
                    tint = tint, padding = PaddingValues(horizontal = 8.dp),
                    surface = if (active) Modifier.background(actionColor, fieldShape) else Modifier.glass(fieldShape)) {
                    Text(menu.title, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontSize = 14.sp)
                    Spacer(Modifier.width(3.dp))
                    MorphGlyph(if (active) Mark.UP else Mark.DOWN, tint)
                }
            }
        }
        val motion = LocalMotion.current
        // Keep choices in the existing scroll hierarchy. Limit long month and year lists.
        var last by remember(menus.size) { mutableIntStateOf(0) }
        if (open >= 0 && last != open) SideEffect { last = open }
        val showing = visible && open >= 0
        AnimatedVisibility(showing,
            enter = if (motion) expandVertically(Motion.expand(), Alignment.Top) +
                fadeIn(Motion.focus(true)) else EnterTransition.None,
            exit = if (motion && visible) shrinkVertically(Motion.expand(), Alignment.Top) +
                fadeOut(Motion.focus(true)) else ExitTransition.None
        ) {
            val index = if (showing) open else last
            key(index) {
                val interactive = if (showing) Modifier else Modifier.clearAndSetSemantics {}
                Column(interactive.fillMaxWidth().padding(top = 6.dp).glass(fieldShape)
                    .heightIn(max = 244.dp).padding(5.dp).verticalScroll(rememberScrollState())) {
                    menus.getOrNull(index)?.Rows(showing) { open = -1 }
                }
            }
        }
    }
}

@Composable
internal fun Option(text: @Composable () -> Unit, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().touch(action = choose).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { text() }
        Glyph(Mark.NEXT, muted, 15.dp)
    }
}

@Composable
internal fun CalendarPrompt(initial: LocalDate, first: LocalDate, close: () -> Unit, select: (LocalDate) -> Unit) {
    val last = today()
    var date by remember { mutableStateOf(initial.coerceIn(first, last)) }
    var month by remember { mutableStateOf(YearMonth.from(date)) }
    var years by remember { mutableStateOf(false) }
    Prompt(close, title = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BareAction({ month = month.minusMonths(1) }, Modifier.semantics { contentDescription = "Previous month" },
                enabled = month.atDay(1) > first && !years) { Glyph(Mark.PREV, actionColor) }
            BareAction({ years = !years }, Modifier.weight(1f), padding = PaddingValues(0.dp)) {
                Text(month.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)))
            }
            BareAction({ month = month.plusMonths(1) }, Modifier.semantics { contentDescription = "Next month" },
                enabled = month.atEndOfMonth() < last && !years) { Glyph(Mark.NEXT, actionColor) }
        }
    }, text = {
        Column {
            if (years) {
                for (year in last.year downTo first.year) {
                    BareAction({
                        month = month.withYear(year).coerceIn(YearMonth.from(first), YearMonth.from(last))
                        years = false
                    }, Modifier.fillMaxWidth()) { Text(year.toString()) }
                }
            } else {
                val start = month.atDay(1).dayOfWeek.value - 1
                Row {
                    "MTWTFSS".forEach {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(it.toString(), color = muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                repeat((start + month.lengthOfMonth() + 6) / 7) { week ->
                    Row {
                        repeat(7) { day ->
                            val n = week * 7 + day - start + 1
                            if (n !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                            else {
                                val candidate = month.atDay(n)
                                val selected = candidate == date
                                BareAction({ date = candidate }, Modifier.weight(1f).height(42.dp)
                                    .semantics { this.selected = selected }
                                    .background(if (selected) actionColor else Color.Transparent, CircleShape),
                                    enabled = candidate in first..last, tint = if (selected) onFill(actionColor) else ink,
                                    padding = PaddingValues(0.dp)) { Text(n.toString()) }
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = { Action({ select(date); close() }, enabled = !years, mark = Mark.CHECK) { Text("Set date") } },
        dismissButton = { CancelAction(close) })
}

@Composable
internal fun Notice(state: SnackbarHostState) {
    SnackbarHost(state) { data ->
        Row(Modifier.padding(12.dp).background(ink, glassShape).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, Modifier.weight(1f).padding(vertical = 8.dp), color = onFill(ink))
            data.visuals.actionLabel?.let { BareAction(data::performAction, tint = onFill(ink)) { Text(it) } }
        }
    }
}

@Composable
internal fun ActivityStrip(modifier: Modifier) {
    val motion = LocalMotion.current
    // A pressed state responds immediately. Avoid flashing a loader on quick operations.
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(250); show = true }
    if (!show) return
    val progress = remember { Animatable(0f) }
    LaunchedEffect(motion) {
        if (motion) progress.animateTo(1f, infiniteRepeatable(tween(870), RepeatMode.Reverse))
    }
    Box(modifier.height(5.dp).background(ink.copy(alpha = .1f), CircleShape)
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(if (motion) .33f else 1f)
            .graphicsLayer { translationX = if (motion) progress.value * size.width * 2 else 0f }
            .background(actionColor, CircleShape))
    }
}

@Composable
internal fun HoldToConfirm(label: String, confirm: () -> Unit) {
    val current by rememberUpdatedState(confirm)
    val progress = remember { Animatable(0f) }
    val danger = MaterialTheme.colorScheme.error
    val haptics = LocalHapticFeedback.current
    val motion = LocalMotion.current
    Box(Modifier.clip(fieldShape).background(danger.copy(alpha = .10f)).semantics(mergeDescendants = true) {
        role = Role.Button
        onClick(label) { current(); true }
    }.pointerInput(motion) {
        detectTapGestures(onPress = {
            kotlinx.coroutines.coroutineScope {
                val fill = launch {
                    progress.snapTo(0f)
                    if (motion) progress.animateTo(1f, tween(750, easing = LinearEasing))
                    else progress.snapTo(.25f)
                }
                // Gesture time is independent of Android's animator duration scale.
                val released = withTimeoutOrNull(750) { tryAwaitRelease() }
                fill.cancel()
                if (released == null) {
                    progress.snapTo(1f)
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    current()
                } else if (motion) progress.animateTo(0f, Motion.press)
                else progress.snapTo(0f)
            }
        })
    }, contentAlignment = Alignment.Center) {
        Spacer(Modifier.matchParentSize().drawBehind {
            drawRect(danger.copy(alpha = .22f), size = Size(size.width * progress.value.coerceIn(0f, 1f), size.height))
        })
        Text("Hold to $label", Modifier.padding(horizontal = 14.dp, vertical = 15.dp),
            color = danger, style = MaterialTheme.typography.labelLarge)
    }
}
