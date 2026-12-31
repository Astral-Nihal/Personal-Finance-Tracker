package com.astralnihal.financetracker

import java.math.BigInteger
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReportDataTest {
    private val start = LocalDate.of(2024, 1, 1)
    private val categories = listOf(
        Category("food", "Food", Kind.EXPENSE), Category("rent", "Rent", Kind.EXPENSE),
        Category("other", "Other", Kind.EXPENSE), Category("pay", "Salary", Kind.INCOME),
        Category("skip", "Self transfer", Kind.EXPENSE, true)
    ).associateBy { it.id }

    private fun expense(date: LocalDate, amount: Long, category: String = "food") =
        Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = amount,
            categoryId = category, timestamp = date.startMillis())

    private fun reports(entries: List<Entry>) = ReportYear(entries, categories, 2024, start.minusYears(1).startMillis())

    @Test fun calendarBoundariesAndYearlyReconciliation() {
        val rows = (1..12).flatMap { month ->
            val day = start.withMonth(month)
            listOf(expense(day, month.toLong()), expense(day, 50, "pay").copy(type = Kind.INCOME,
                accountId = Wallet.BANK, source = Source.SMS))
        } + listOf(
            expense(start.minusDays(1), 910), expense(start.plusYears(1), 920),
            expense(LocalDate.of(2024, 2, 29), 34), expense(start, 930, "skip"),
            expense(start, 940).copy(transferKey = "transfer"), expense(start, 950).copy(needsReview = true)
        )
        val year = reports(rows)
        val all = year.report(null)
        assertEquals(12, all.trend.size)
        assertEquals(112L.toBigInteger(), all.totals.spent)
        assertEquals(600L.toBigInteger(), all.totals.received)
        assertEquals(488L.toBigInteger(), all.totals.net)
        assertEquals(36L.toBigInteger(), all.trend[1].spent)
        assertEquals(all.trend, (1..12).map { year.report(it).totals })
        assertEquals(all.totals.spent, all.trend.sumOf { it.spent })
        assertEquals(all.totals.received, all.trend.sumOf { it.received })
    }

    @Test fun dailyTotalsRespectIndiaMidnightTrackingWindowAndEmptyDays() {
        val first = LocalDate.of(2024, 2, 26)
        val leap = LocalDate.of(2024, 2, 29)
        val rows = listOf(expense(first.minusDays(1), 99), expense(first, 120),
            expense(first, 30), expense(first, 90).copy(needsReview = true),
            expense(first, 500).copy(transferKey = "pair"), expense(first, 50, "skip"),
            expense(leap, 20).copy(timestamp = leap.startMillis() - 1),
            expense(leap, 800, "pay").copy(type = Kind.INCOME))
        val year = ReportYear(rows, categories, 2024, first.startMillis())
        val days = year.daily(2, leap.plusDays(1))
        assertEquals(listOf(150L, 0L, 20L, 0L), days.map { it.second.spent.longValueExact() })
        assertEquals(leap, days.last().first)
        assertEquals(800L.toBigInteger(), days.last().second.received)
        assertEquals(year.report(2).totals.net, days.sumOf { it.second.net })
        assertEquals(1, year.daily(2, first).size)
        assertTrue(year.daily(1, leap).isEmpty())
    }

    @Test fun largestFirstAndOnlyMatchingEntries() {
        val rent = expense(start, 300, "rent")
        val rows = listOf(rent, expense(start, 100), expense(start.plusMonths(1), 1111))
        val jan = reports(rows).report(1)
        assertEquals(listOf("Rent", "Food", "Other"), jan.spending.map { it.category.name })
        assertEquals(listOf("75%", "25%", "0%"), jan.spending.map { it.share })
        assertEquals(listOf(rent), jan.spending.first().entries)
        assertEquals((-400L).toBigInteger(), jan.totals.net)
    }

    @Test fun emptyPeriodsAndOpeningDate() {
        val year = ReportYear(listOf(expense(start, 1)), categories, 2024, start.plusDays(1).startMillis())
        val jan = year.report(1)
        assertEquals(BigInteger.ZERO, jan.totals.net)
        assertTrue(jan.spending.all { it.share == "0%" && it.entries.isEmpty() })
    }

    @Test fun exactPaiseBeyondLongAndSmallShares() {
        val rows = listOf(expense(start, Long.MAX_VALUE), expense(start, 1, "rent"))
        val month = reports(rows).report(1)
        assertEquals(Long.MAX_VALUE.toBigInteger() + BigInteger.ONE, month.totals.spent)
        assertEquals("<0.1%", month.spending[1].share)
    }
}
