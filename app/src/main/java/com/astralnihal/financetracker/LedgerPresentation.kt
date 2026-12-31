package com.astralnihal.financetracker

import java.math.BigInteger
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

// One immutable view of a Room history emission, shared across tab visits.
internal class HistorySnapshot(val entries: List<Entry>) {
    val byId = entries.associateBy { it.id }
    val recent = entries.take(5)
    private val totals = entries.groupBy { it.day().withDayOfMonth(1) }.mapValues { (month, rows) ->
        Totals(monthlyTotal(rows, Kind.INCOME, month), monthlyTotal(rows, Kind.EXPENSE, month))
    }
    val months = totals.keys.toList()

    fun summary(day: LocalDate) = totals[day.withDayOfMonth(1)] ?: Totals(BigInteger.ZERO, BigInteger.ZERO)

    suspend fun matching(filter: HistoryFilter, names: Map<String, Category>) = withContext(Dispatchers.Default) {
        // Cancel obsolete queries between batches without changing search or transfer semantics.
        val result = ArrayList<Entry>()
        for (start in entries.indices step 256) {
            ensureActive()
            result.addAll(filter.apply(entries.subList(start, minOf(start + 256, entries.size)), names))
        }
        result
    }
}

// Bound the cache to one year. The owner replaces it on edits, category or opening-date
// changes, and at midnight. Month and year switches then need only indexed reads.
internal class ReportStore(
    private val history: HistorySnapshot,
    private val categories: Map<String, Category>,
    private val openingAt: Long,
    private val day: LocalDate
) {
    class Year(val number: Int, source: ReportYear, day: LocalDate) {
        val annual = source.report(null)
        val monthly = (1..12).map { source.report(it) }
        val days = (1..12).map { source.daily(it, day) }
    }

    private var latest: Year? = null
    fun cached(year: Int) = latest?.takeIf { it.number == year }

    suspend fun load(year: Int): Year = cached(year) ?: withContext(Dispatchers.Default) {
        Year(year, ReportYear(history.entries, categories, year, openingAt), day)
    }.also { latest = it }
}

// Room returns newest entries first and oldest drafts first. Each draft includes
// confirmed entries at the same timestamp, but never another pending payment.
internal fun reviewBalances(bank: Account, history: List<Entry>, drafts: List<SmsDraft>): Map<String, BigInteger> {
    var index = history.lastIndex
    var total = bank.openingBalancePaise.toBigInteger()
    return buildMap {
        for (draft in drafts) {
            val amount = draft.amount ?: continue
            while (index >= 0 && history[index].timestamp <= draft.timestamp) {
                val e = history[index--]
                if (e.timestamp < bank.openingAt || e.needsReview) continue
                if (e.accountId == Wallet.BANK) {
                    total += if (e.type == Kind.INCOME) e.amountPaise.toBigInteger() else -e.amountPaise.toBigInteger()
                } else if (e.transferKey != null) total += e.amountPaise.toBigInteger()
            }
            put(draft.token, total + if (draft.type == Kind.INCOME) amount.toBigInteger() else -amount.toBigInteger())
        }
    }
}
