package com.astralnihal.financetracker

import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LedgerPresentationTest {
    private val day = LocalDate.of(2026, 12, 31)
    private val start = day.startMillis()
    private val names = mapOf("food" to Category("food", "Food", Kind.EXPENSE))
    private val expense = Entry(1, Wallet.BANK, Kind.EXPENSE, 125, "food", start)

    @Test fun searchAndTotalsMatchAcrossBatches() = runBlocking {
        val rows = (0..799).map { i ->
            expense.copy(id = i.toLong(), timestamp = start - i * 3600000L,
                note = if (i % 3 == 0) "Coffee" else "Tea")
        }
        val data = HistorySnapshot(rows)
        val old = async(start = CoroutineStart.UNDISPATCHED) { data.matching(HistoryFilter("tea"), names) }
        old.cancelAndJoin()
        val query = HistoryFilter("coffee", wallet = Wallet.BANK)
        assertEquals(query.apply(rows, names), data.matching(query, names))
        assertEquals(monthlyTotal(rows, Kind.EXPENSE, day), data.summary(day).spent)
        assertEquals(listOf(day.withDayOfMonth(1), day.minusMonths(1).withDayOfMonth(1)), data.months)
        assertEquals(rows[512], data.byId[512L])
    }

    @Test fun reviewCountsOnlyConfirmedEntriesThroughEachDraft() {
        val bank = Account(Wallet.BANK, 1000, start)
        val history = listOf(expense.copy(timestamp = start + 2, type = Kind.INCOME),
            expense.copy(timestamp = start + 1, needsReview = true),
            expense.copy(timestamp = start + 1, accountId = Wallet.CASH, transferKey = "key"),
            expense, expense.copy(timestamp = start - 1))
        val payment = SmsDraft("a", Kind.EXPENSE, start, 25, null, null, 850, null)
        val drafts = listOf(payment, payment.copy(token = "b", type = Kind.INCOME),
            payment.copy(token = "c", timestamp = start + 1), payment.copy(token = "d", amount = null, timestamp = start + 2))
        assertEquals(mapOf("a" to 850L, "b" to 900L, "c" to 975L).mapValues { it.value.toBigInteger() },
            reviewBalances(bank, history, drafts))
    }

    @Test fun reportCacheIsBoundedAndScopedToHistory() = runBlocking {
        val store = ReportStore(HistorySnapshot(listOf(expense)), names, start, day)
        val year = store.load(2026)
        assertSame(year, store.load(2026))
        assertEquals(125L.toBigInteger(), year.monthly[11].totals.spent)
        assertEquals(125L.toBigInteger(), year.days[11].single().second.spent)
        store.load(2025)
        assertNull(store.cached(2026))
        val updated = ReportStore(HistorySnapshot(emptyList()), names, start, day)
        assertEquals(0L.toBigInteger(), updated.load(2026).annual.totals.spent)
    }
}
