package com.astralnihal.financetracker

import java.math.BigInteger
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

internal data class Totals(val received: BigInteger, val spent: BigInteger) {
    val net get() = received - spent
}

internal data class Spending(
    val category: Category,
    val entries: List<Entry>,
    val amount: BigInteger,
    val share: String
)

internal data class ReportData(
    val totals: Totals,
    val trend: List<Totals>,
    val spending: List<Spending>
)

private fun List<Entry>.totals() = Totals(
    filter { it.type == Kind.INCOME }.sumOf { it.amountPaise.toBigInteger() },
    filter { it.type == Kind.EXPENSE }.sumOf { it.amountPaise.toBigInteger() }
)

private fun percentage(amount: BigInteger, total: BigInteger): String {
    if (amount.signum() == 0) return "0%"
    val percent = amount.toBigDecimal().movePointRight(2)
        .divide(total.toBigDecimal(), 1, RoundingMode.HALF_UP)
    return if (percent.signum() == 0) "<0.1%" else percent.stripTrailingZeros().toPlainString() + "%"
}

// A single calendar-year snapshot supplies both the bars and the selected period.
internal class ReportYear(
    history: List<Entry>,
    categories: Map<String, Category>,
    private val year: Int,
    openingAt: Long
) {
    private val expenses = categories.values.filter { it.type == Kind.EXPENSE && !it.excludeFromTotals }
    private val opening = Instant.ofEpochMilli(openingAt).atZone(india).toLocalDate()
    private val start = maxOf(openingAt, LocalDate.of(year, 1, 1).startMillis())
    private val end = LocalDate.of(year + 1, 1, 1).startMillis()
    private val records = history.filter {
        !it.needsReview && it.transferKey == null && it.timestamp in start until end &&
            categories[it.categoryId]?.excludeFromTotals == false
    }
    private val byMonth = records.groupBy { it.day().monthValue }
    private val trend = (1..12).map { byMonth[it].orEmpty().totals() }

    fun daily(month: Int, through: LocalDate): List<Pair<LocalDate, Totals>> {
        val period = YearMonth.of(year, month)
        val first = maxOf(opening, period.atDay(1))
        val last = minOf(through, period.atEndOfMonth())
        if (first > last) return emptyList()
        val rows = byMonth[month].orEmpty().groupBy { it.day() }
        return (first.dayOfMonth..last.dayOfMonth).map {
            val date = period.atDay(it)
            date to rows[date].orEmpty().totals()
        }
    }

    fun report(month: Int?): ReportData {
        val rows = if (month == null) records else byMonth[month].orEmpty()
        val totals = if (month == null) records.totals() else trend[month - 1]
        val groups = rows.filter { it.type == Kind.EXPENSE }.groupBy { it.categoryId }
        val spending = expenses.map { category ->
            val entries = groups[category.id].orEmpty()
            val amount = entries.sumOf { it.amountPaise.toBigInteger() }
            Spending(category, entries, amount, percentage(amount, totals.spent))
        }.sortedWith(compareByDescending<Spending> { it.amount }.thenBy { it.category.name })
        return ReportData(totals, trend, spending)
    }
}
