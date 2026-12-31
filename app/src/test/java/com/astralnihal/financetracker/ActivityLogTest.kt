package com.astralnihal.financetracker

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ActivityLogTest {
    private val day = LocalDate.of(2027, 1, 1)
    private val food = Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 2500,
        categoryId = "food", timestamp = day.startMillis(), payee = "Cafe", note = "Lunch")
    private val income = food.copy(type = Kind.INCOME, accountId = Wallet.BANK, categoryId = "gift", payee = "Ana", note = null)
    private val transfer = food.copy(transferKey = "t", categoryId = "transfer", payee = null, note = null)
    private val lastYear = food.copy(timestamp = day.startMillis() - 1)
    private val rows = listOf(food, income, transfer, lastYear)
    private val categories = mapOf("food" to Category("food", "Meals", Kind.EXPENSE))

    @Test fun totalsFollowIndianMonthAndExcludeTransfersAndReview() {
        val entries = rows + food.copy(needsReview = true) + income.copy(timestamp = day.plusMonths(1).startMillis())
        for (kind in Kind.entries) assertEquals(2500L.toBigInteger(), monthlyTotal(entries, kind, day))
        assertEquals("₹1,23,456.78", money(12345678L))
    }

    @Test fun sharedCategoryNameRespectsTheTypeFilter() {
        val names = mapOf("out" to Category("out", "Other", Kind.EXPENSE),
            "in" to Category("in", "Other", Kind.INCOME))
        val expense = food.copy(categoryId = "out")
        val received = income.copy(categoryId = "in")
        val entries = listOf(expense, received, food, transfer)
        val other = HistoryFilter(categoryName = "Other")
        assertEquals(listOf(expense, received), other.apply(entries, names))
        assertEquals(listOf(expense), other.copy(type = Filter.SPENT).apply(entries, names))
        assertEquals(listOf(received), other.copy(type = Filter.RECEIVED).apply(entries, names))
    }

    @Test fun historyCombinesFilters() {
        for (term in listOf("LUNCH", "cafe", "meals", "25.00")) {
            val filter = HistoryFilter(term, Filter.SPENT, Wallet.CASH, "Meals", day)
            assertEquals(listOf(food), filter.apply(rows, categories))
        }
        assertEquals(listOf(income), HistoryFilter(type = Filter.RECEIVED).apply(rows, categories))
        assertEquals(listOf(transfer), HistoryFilter(type = Filter.MOVED, wallet = Wallet.BANK).apply(rows, categories))
        assertEquals(listOf(lastYear), HistoryFilter(month = day.minusDays(1)).apply(rows, categories))
    }
}
