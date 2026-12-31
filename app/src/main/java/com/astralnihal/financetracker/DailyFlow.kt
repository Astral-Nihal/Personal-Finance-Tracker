package com.astralnihal.financetracker

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDay = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

@Composable
internal fun DailyFlow(days: List<Pair<LocalDate, Totals>>, incoming: Color, outgoing: Color) {
    if (days.isEmpty()) return
    var index by rememberSaveable(days.first().first, days.last().first) { mutableIntStateOf(days.lastIndex) }
    val selected = index.coerceIn(days.indices)
    // Anchor weeks to the last tracked day, so the latest page is always full if possible.
    val end = days.lastIndex - ((days.lastIndex - selected) / 7) * 7
    val start = maxOf(0, end - 6)
    val week = days.subList(start, end + 1)
    val peak = days.maxOf { maxOf(it.second.received, it.second.spent) }.toDouble().coerceAtLeast(1.0)
    val (date, totals) = days[selected]
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Daily cash flow", style = MaterialTheme.typography.titleMedium)
                    Text(date.format(shortDay), color = muted, style = MaterialTheme.typography.bodySmall)
                }
                if (days.size > 7) BareAction({ index = start - 1 }, Modifier.semantics { contentDescription = "Earlier days" },
                    enabled = start > 0) { Glyph(Mark.PREV, actionColor, 17.dp) }
                if (days.size > 7) BareAction({ index = end + 7 }, Modifier.semantics { contentDescription = "Later days" },
                    enabled = end < days.lastIndex) { Glyph(Mark.NEXT, actionColor, 17.dp) }
            }
            Spacer(Modifier.height(10.dp))
            if (week.size == 1) {
                Column(Modifier.semantics {
                    this.selected = true
                    contentDescription = "${date.format(dateFormat)}, income ${money(totals.received)}, expense ${money(totals.spent)}"
                }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ComparisonBar("Income", totals.received.toDouble() / peak, incoming, money(totals.received))
                    ComparisonBar("Expenses", totals.spent.toDouble() / peak, outgoing, money(totals.spent))
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                week.forEachIndexed { offset, (day, flow) ->
                    val active = start + offset == selected
                    val label = day.format(dateFormat)
                    val track = muted.copy(alpha = .09f)
                    val tint = actionColor
                    val highlight by animateFloatAsState(if (active) .12f else 0f,
                        tween(if (LocalMotion.current) 125 else 0), label = "Selected day")
                    Column(Modifier.weight(1f, fill = false).widthIn(max = 52.dp).fillMaxWidth()
                        .drawBehind { drawRoundRect(tint.copy(alpha = highlight), cornerRadius = CornerRadius(14.dp.toPx())) }
                        .touch { index = start + offset }.semantics {
                            this.selected = active
                            contentDescription = "$label, income ${money(flow.received)}, expense ${money(flow.spent)}"
                        }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Canvas(Modifier.width(24.dp).height(92.dp)) {
                            val w = size.width * .39f
                            fun bar(x: Float, fraction: Double, color: Color) {
                                val radius = CornerRadius(w / 2)
                                drawRoundRect(track, Offset(x, 0f), Size(w, size.height), radius)
                                if (fraction > 0) {
                                    val h = (size.height * fraction.toFloat()).coerceAtLeast(1.dp.toPx())
                                    drawRoundRect(color, Offset(x, size.height - h), Size(w, h), radius)
                                }
                            }
                            bar(0f, flow.received.toDouble() / peak, incoming)
                            bar(size.width - w, flow.spent.toDouble() / peak, outgoing)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(day.dayOfMonth.toString(), color = if (active) ink else muted,
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (week.size > 1) Row(Modifier.padding(top = 14.dp)) {
                FlowValue("Income", incoming, money(totals.received))
                Spacer(Modifier.width(10.dp))
                FlowValue("Expenses", outgoing, money(totals.spent))
            }
        }
    }
}

@Composable
private fun RowScope.FlowValue(title: String, color: Color, value: String) {
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(8.dp).background(color, CircleShape))
            Text("  $title", style = MaterialTheme.typography.labelMedium, color = muted)
        }
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}
