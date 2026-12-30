package com.astralnihal.financetracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val incomeColor = Color(0xFF14785F)
private val expenseColor = Color(0xFFD36947)
private val secondaryText = Color(0xFF526961)
private val panel = RoundedCornerShape(22.dp)

@Composable
internal fun Reports(history: List<Entry>, categories: Map<String, Category>, day: LocalDate,
                     openingAt: Long, open: (Long) -> Unit) {
    val first = YearMonth.from(Instant.ofEpochMilli(openingAt).atZone(india))
    val last = YearMonth.from(day)
    var selection by rememberSaveable(openingAt) { mutableStateOf<YearMonth?>(null) }
    var yearly by rememberSaveable { mutableStateOf(false) }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    val period = (selection ?: last).coerceIn(first, last)
    val title = if (yearly) period.year.toString() else period.format(monthTitle)
    val year = remember(history, categories, period.year, openingAt) {
        ReportYear(history, categories, period.year, openingAt)
    }
    val report = remember(year, yearly, period) { year.report(if (yearly) null else period.monthValue) }
    val selected = report.spending.find { it.category.id == detail }
    val listState = rememberLazyListState()
    if (selected != null) {
        BackHandler { detail = null }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                TextButton({ detail = null }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                    Text("  Back to reports")
                }
                Heading(selected.category.name)
                Text(title, color = secondaryText)
                Spacer(Modifier.height(16.dp))
                Text(money(selected.amount), style = MaterialTheme.typography.headlineMedium, color = green)
                Text("${selected.share} of spending", color = secondaryText)
                if (selected.entries.isEmpty()) Text("No expenses in this category.")
            }
            items(selected.entries, key = { it.id }) { entry ->
                TransactionRow(entry, selected.category.name) { open(entry.id) }
            }
        }
        return
    }

    fun step(delta: Long) {
        selection = (if (yearly) period.plusYears(delta) else period.plusMonths(delta)).coerceIn(first, last)
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Heading("Reports")
                if (period != last) TextButton({ selection = null }) { Text("Current") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).background(Color(0xFFE3ECE7), CircleShape).padding(4.dp)) {
                listOf("Monthly", "Yearly").forEachIndexed { index, label ->
                    val active = yearly == (index == 1)
                    Surface(onClick = { yearly = index == 1 }, modifier = Modifier.weight(1f),
                        shape = CircleShape, color = if (active) Color.White else Color.Transparent) {
                        Box(Modifier.height(40.dp), contentAlignment = Alignment.Center) {
                            Text(label, color = green, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton({ step(-1) }, enabled = if (yearly) period.year > first.year else period > first) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Previous period")
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
                IconButton({ step(1) }, enabled = if (yearly) period.year < last.year else period < last) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, "Next period")
                }
            }
            TotalsCard(report.totals)
        }
        item {
            Trend(report.trend, period.year, if (yearly) null else period.monthValue, first, last) {
                selection = it
                yearly = false
            }
        }
        item {
            Text("Spending by category", style = MaterialTheme.typography.titleLarge, color = green)
            Text(if (report.totals.spent.signum() == 0) "No spending recorded for this period."
                else "Tap a category to see its transactions.", color = secondaryText,
                style = MaterialTheme.typography.bodySmall)
        }
        items(report.spending, key = { it.category.id }) { line ->
            Surface(onClick = { detail = line.category.id }, shape = RoundedCornerShape(16.dp), color = Color.White) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(line.category.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(line.share, color = secondaryText, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(12.dp))
                        Text(money(line.amount), fontWeight = FontWeight.SemiBold, color = green)
                    }
                    LinearProgressIndicator(progress = { proportion(line.amount, report.totals.spent) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        color = expenseColor, trackColor = Color(0xFFF2EBE6), drawStopIndicator = {})
                }
            }
        }
        item { Text("Both accounts · Confirmed entries only · Transfers excluded",
            style = MaterialTheme.typography.bodySmall, color = secondaryText) }
    }
}

@Composable
private fun TotalsCard(totals: Totals) {
    Surface(shape = panel, color = green, contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Net cash flow", color = Color(0xFFD9F4E7))
            Text(money(totals.net), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Color.White.copy(alpha = .25f))
            Row {
                Column(Modifier.weight(1f)) {
                    Text("↙  Received", color = Color(0xFFA2EECB))
                    Text(money(totals.received), style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.weight(1f)) {
                    Text("↗  Spent", color = Color(0xFFFFC4AD))
                    Text(money(totals.spent), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

// Only convert to floating point at the point of drawing.
private fun proportion(value: BigInteger, limit: BigInteger) =
    if (limit.signum() == 0) 0f else (value.toDouble() / limit.toDouble()).toFloat()

@Composable
private fun Trend(months: List<Totals>, year: Int, active: Int?, first: YearMonth, last: YearMonth,
                  select: (YearMonth) -> Unit) {
    val max = months.maxOf { maxOf(it.spent, it.received) }
    Surface(shape = panel, color = Color.White) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Monthly trend · $year", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(incomeColor, CircleShape))
                Text("  Received     ", style = MaterialTheme.typography.labelMedium)
                Box(Modifier.size(9.dp).background(expenseColor, CircleShape))
                Text("  Spent", style = MaterialTheme.typography.labelMedium)
            }
            if (max.signum() > 0) Text("Peak  ${money(max)}", style = MaterialTheme.typography.labelSmall, color = secondaryText)
            Box {
                Column(Modifier.fillMaxWidth().height(108.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    repeat(4) { HorizontalDivider(color = Color(0xFFE4EBE7)) }
                }
                Row(Modifier.fillMaxWidth()) {
                    months.forEachIndexed { index, totals ->
                        val date = YearMonth.of(year, index + 1)
                        val enabled = date in first..last
                        val current = date.monthValue == active
                        val name = date.format(monthTitle)
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(6.dp))
                            .background(if (current) Color(0xFFDFF2EA) else Color.Transparent)
                            .clickable(enabled = enabled) { select(date) }
                            .semantics { contentDescription = if (enabled)
                                "$name, received ${money(totals.received)}, spent ${money(totals.spent)}"
                                else "$name, outside tracking period" },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(Modifier.height(108.dp).fillMaxWidth(.72f), horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.Bottom) {
                                listOf(totals.received to incomeColor, totals.spent to expenseColor).forEach { (amount, color) ->
                                    val height = if (amount.signum() == 0) 0.dp else (108.dp * proportion(amount, max)).coerceAtLeast(2.dp)
                                    Box(Modifier.weight(1f).height(height).background(color, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
                                }
                            }
                            Text(name.take(1), Modifier.padding(vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (enabled) green else Color(0xFFABBAB2))
                        }
                    }
                }
            }
            Text("Tap a month to open its report.", style = MaterialTheme.typography.bodySmall, color = secondaryText)
        }
    }
}
