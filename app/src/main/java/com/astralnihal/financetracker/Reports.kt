package com.astralnihal.financetracker

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import ir.ehsannarmani.compose_charts.*
import ir.ehsannarmani.compose_charts.models.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val secondaryText: Color @Composable get() = muted

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Reports(store: ReportStore, day: LocalDate,
                     openingAt: Long, open: (Long) -> Unit) {
    val first = YearMonth.from(Instant.ofEpochMilli(openingAt).atZone(india))
    val last = YearMonth.from(day)
    var selection by rememberSaveable(openingAt) { mutableStateOf<YearMonth?>(null) }
    var yearly by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    val period = (selection ?: last).coerceIn(first, last)
    val title = if (yearly) period.year.toString() else period.format(monthTitle)
    val listState = rememberLazyListState()
    val year = key(store, period.year) {
        produceState(store.cached(period.year)) {
            if (value == null) value = store.load(period.year)
        }.value
    }
    LoadingHandoff(year == null, Skeleton.Reports, yearly = yearly)
    if (year == null) return
    val report = if (yearly) year.annual else year.monthly[period.monthValue - 1]
    val spending = remember(report) { report.spending.filter { it.amount.signum() > 0 } }
    val selected = report.spending.find { it.category.id == detail }
    val colors = listOf(expenseText, actionColor, lerp(palette.main, palette.accent, .45f),
        palette.light, lerp(expenseText, palette.main, .55f), palette.accent, palette.main, muted)

    fun step(delta: Long) {
        selection = (if (yearly) period.plusYears(delta) else period.plusMonths(delta)).coerceIn(first, last)
    }
    val motion = LocalMotion.current
    val target = selected?.category?.id
    val state = remember { SeekableTransitionState(target) }
    val transition = rememberTransition(state, label = "Report category")
    val scope = rememberCoroutineScope()
    LaunchedEffect(target, motion) {
        if (motion) state.animateTo(target) else state.snapTo(target)
    }
    PredictiveBackHandler(enabled = LocalTabActive.current && target != null) { events ->
        try {
            events.collect { event ->
                if (motion) state.seekTo(event.progress.coerceIn(0f, 1f), null)
            }
            detail = null
        } catch (cancelled: CancellationException) {
            // Reverse the same transition, keeping the detail list and scroll position.
            scope.launch { state.animateTo(target) }
            throw cancelled
        }
    }
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        transition.AnimatedContent(transitionSpec = {
            val direction = if (targetState == null) -1 else 1
            if (!motion) (EnterTransition.None togetherWith ExitTransition.None).using(null)
            else ((fadeIn(Motion.focus(true)) + slideInHorizontally(Motion.expand()) { it * direction / 12 })
                togetherWith (fadeOut(Motion.focus(true)) + slideOutHorizontally(Motion.expand()) { -it * direction / 12 }))
                .using(null)
        }) { id ->
            val visibility = this
            @Composable
            fun link(key: String, part: String): Modifier {
                if (!motion) return Modifier
                return Modifier.sharedBounds(
                    rememberSharedContentState(key to part), visibility,
                    boundsTransform = { _, _ -> Motion.expand() },
                    enter = fadeIn(Motion.focus(true)), exit = fadeOut(Motion.focus(true))
                )
            }
            val category = report.spending.find { it.category.id == id }
            if (category != null) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)) {
                    item {
                        Action({ detail = null }) {
                            Glyph(Mark.PREV, actionColor, 16.dp)
                            Text("  Back to reports")
                        }
                        Box(link(category.category.id, "title")) { Heading(category.category.name) }
                        Text(title, color = secondaryText)
                        Spacer(Modifier.height(16.dp))
                        Text(money(category.amount), link(category.category.id, "amount"), style = MaterialTheme.typography.headlineMedium, color = expenseText)
                        Text("${category.share} of spending", color = secondaryText)
                        if (category.entries.isEmpty()) Text("No expenses in this category.")
                    }
                    items(category.entries, key = { it.id }) { entry ->
                        TransactionRow(entry, category.category.name) { open(entry.id) }
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = pagePadding(),
                    verticalArrangement = Arrangement.spacedBy(sectionGap)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Heading("Reports")
                            if (period != last) Action({ selection = null }) { Text("Current") } else Spacer(Modifier.height(48.dp))
                        }
                        Spacer(Modifier.height(12.dp))
                        SliderTabs(listOf("Monthly", "Yearly"), if (yearly) 1 else 0, { yearly = it == 1 })
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Action({ step(-1) }, Modifier.semantics { contentDescription = "Previous period" }, enabled = if (yearly) period.year > first.year else period > first) {
                                Glyph(Mark.PREV, actionColor)
                            }
                            ChangingAmount(title, MaterialTheme.typography.titleMedium)
                            Action({ step(1) }, Modifier.semantics { contentDescription = "Next period" }, enabled = if (yearly) period.year < last.year else period < last) {
                                Glyph(Mark.NEXT, actionColor)
                            }
                        }
                        TotalsCard(report.totals)
                    }
                    item {
                        if (!yearly) {
                            val days = year.days[period.monthValue - 1]
                            key(period) { DailyFlow(days, incomeText, expenseText) }
                        } else Trend(report.trend, period.year, first, last) {
                            selection = it
                            yearly = false
                        }
                    }
                    item {
                        Text("Spending by category", Modifier.padding(top = 6.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge, color = ink)
                        Text(if (report.totals.spent.signum() == 0) "No spending recorded for this period."
                            else "Tap a category to see its transactions.", color = secondaryText,
                            style = MaterialTheme.typography.bodySmall)
                        if (spending.size > 1) SpendingRing(report, colors) { detail = it }
                    }
                    itemsIndexed(spending, key = { _, line -> line.category.id }) { index, line ->
                        val color = colors[index % colors.size]
                        GlassPanel((if (LocalMotion.current) Modifier.animateItem() else Modifier).touch { detail = line.category.id }) {
                            Column(Modifier.padding(panelInset), verticalArrangement = Arrangement.spacedBy(sectionGap)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).background(color, CircleShape))
                                    Spacer(Modifier.width(10.dp))
                                    Box(Modifier.weight(1f)) {
                                    Text(line.category.name, link(line.category.id, "title"), fontWeight = FontWeight.SemiBold)
                                }
                                    Text(line.share, color = secondaryText, style = MaterialTheme.typography.bodySmall)
                                    Spacer(Modifier.width(12.dp))
                                    Text(money(line.amount), link(line.category.id, "amount"), fontWeight = FontWeight.SemiBold, color = expenseText)
                                }
                            }
                        }
                    }
                    item { Text("Both accounts · Confirmed entries only · Transfers excluded",
                        style = MaterialTheme.typography.bodySmall, color = secondaryText) }
                }
            }
        }
    }
}

@Composable
private fun TotalsCard(totals: Totals) {
    GlassPanel(hero = true) {
        Column(Modifier.fillMaxWidth().padding(panelInset), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Net cash flow", style = MaterialTheme.typography.labelLarge)
            ChangingAmount(money(totals.net), MaterialTheme.typography.headlineMedium,
                when (totals.net.signum()) { 1 -> incomeText; -1 -> expenseText; else -> ink })
            Hairline(Modifier.padding(vertical = 6.dp), color = ink.copy(alpha = .13f))
            Row(horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
                Column(Modifier.weight(1f)) {
                    Text("Received", style = MaterialTheme.typography.labelLarge)
                    ChangingAmount(money(totals.received), MaterialTheme.typography.titleMedium, incomeText)
                }
                Column(Modifier.weight(1f)) {
                    Text("Spent", style = MaterialTheme.typography.labelLarge)
                    ChangingAmount(money(totals.spent), MaterialTheme.typography.titleMedium, expenseText)
                }
            }
        }
    }
}

// Only convert to floating point at the point of drawing.
@Composable
private fun SpendingRing(report: ReportData, colors: List<Color>, open: (String) -> Unit) {
    val slices = report.spending.mapIndexedNotNull { i, line ->
        if (line.amount.signum() == 0) null else Pie(line.category.id, line.amount.toDouble(), colors[i % colors.size])
    }
    if (slices.isEmpty()) return
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        key(slices) {
            PieChart(Modifier.size(148.dp).maskedEntrance(), data = slices, style = Pie.Style.Stroke(17.dp),
                onPieClick = { it.label?.let(open) })
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 108.dp)) {
            Text("Spent", color = muted, style = MaterialTheme.typography.labelMedium)
            Text(money(report.totals.spent), style = MaterialTheme.typography.labelLarge, color = expenseText)
        }
    }
}

@Composable
private fun Trend(months: List<Totals>, year: Int, first: YearMonth, last: YearMonth,
                  select: (YearMonth) -> Unit) {
    val start = if (first.year == year) first.monthValue - 1 else 0
    val end = if (last.year == year) last.monthValue else 12
    val tracked = months.subList(start, end)
    val max = tracked.maxOf { maxOf(it.spent, it.received) }
    GlassPanel() {
        Column(Modifier.fillMaxWidth().padding(panelInset), verticalArrangement = Arrangement.spacedBy(sectionGap)) {
            if (tracked.size == 1) {
                val date = YearMonth.of(year, start + 1)
                val totals = tracked.single()
                val title = date.format(monthTitle)
                Column(Modifier.fillMaxWidth().touch { select(date) }.semantics {
                    contentDescription = "$title, received ${money(totals.received)}, spent ${money(totals.spent)}"
                }, verticalArrangement = Arrangement.spacedBy(sectionGap)) {
                    Text("Cash flow · $title", style = MaterialTheme.typography.titleMedium)
                    if (max.signum() == 0) Text("No activity yet", color = muted)
                    else {
                        ComparisonBar("Received", totals.received.toDouble() / max.toDouble(), incomeText)
                        ComparisonBar("Spent", totals.spent.toDouble() / max.toDouble(), expenseText)
                    }
                }
                return@Column
            }
            Text("Monthly trend · $year", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(incomeText, CircleShape))
                Text("  Received     ", style = MaterialTheme.typography.labelMedium)
                Box(Modifier.size(9.dp).background(expenseText, CircleShape))
                Text("  Spent", style = MaterialTheme.typography.labelMedium)
            }
            if (max.signum() > 0) Text("Peak  ${money(max)}", style = MaterialTheme.typography.labelSmall, color = secondaryText)
            Box {
                Column(Modifier.fillMaxWidth().height(108.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    repeat(4) { Hairline(color = ink.copy(alpha = .18f)) }
                }
                val received = incomeText
                val spent = expenseText
                val motion = LocalMotion.current
                val series = remember(tracked, received, spent, motion) {
                    fun line(name: String, color: Color, values: List<Double>) =
                        Line(name, values, SolidColor(color), color.copy(alpha = .19f), color.copy(alpha = 0f),
                            strokeAnimationSpec = tween(if (motion) 340 else 0),
                            gradientAnimationSpec = tween(if (motion) 300 else 0), gradientAnimationDelay = 0)
                    listOf(line("Received", received, tracked.map { it.received.toDouble() }),
                        line("Spent", spent, tracked.map { it.spent.toDouble() }))
                }
                if (max.signum() > 0) BoxWithConstraints(Modifier.fillMaxWidth().height(108.dp)) {
                    // Match each data point with the center of its month hit target.
                    LineChart(Modifier.fillMaxSize().padding(horizontal = maxWidth / (2 * tracked.size), vertical = 3.dp),
                        data = series, animationDelay = 0, curvedEdges = false,
                        labelHelperProperties = LabelHelperProperties(enabled = false),
                        gridProperties = GridProperties(enabled = false),
                        dividerProperties = DividerProperties(enabled = false),
                        indicatorProperties = HorizontalIndicatorProperties(enabled = false),
                        popupProperties = PopupProperties(enabled = false))
                }
                Row(Modifier.fillMaxWidth()) {
                    tracked.forEachIndexed { index, totals ->
                        val date = YearMonth.of(year, start + index + 1)
                        val name = date.format(monthTitle)
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                            .touch { select(date) }
                            .semantics { contentDescription =
                                "$name, received ${money(totals.received)}, spent ${money(totals.spent)}"
                            },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(Modifier.height(108.dp))
                            Text(name.take(if (tracked.size <= 7) 3 else 1), Modifier.padding(vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = ink)
                        }
                    }
                }
            }
            Text("Tap a month to open its report.", style = MaterialTheme.typography.bodySmall, color = secondaryText)
        }
    }
}

@Composable
internal fun ComparisonBar(label: String, fraction: Double, color: Color, amount: String? = null) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val width by animateFloatAsState(if (visible) fraction.toFloat() else 0f,
        if (LocalMotion.current) Motion.expand() else snap(), label = label)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(80.dp), style = MaterialTheme.typography.labelMedium)
        Box(Modifier.weight(1f).height(14.dp).background(ink.copy(alpha = .06f), CircleShape)) {
            Spacer(Modifier.fillMaxSize().drawBehind {
                val w = size.width * width.coerceIn(0f, 1f)
                val radius = minOf(w, size.height) / 2
                val left = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) size.width - w else 0f
                drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(left, 0f),
                    size = androidx.compose.ui.geometry.Size(w, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius))
            })
        }
        if (amount != null) Text(amount, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelLarge, color = color)
    }
}
