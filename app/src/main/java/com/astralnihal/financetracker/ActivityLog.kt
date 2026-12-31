package com.astralnihal.financetracker

import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate

fun Wallet.other() = if (this == Wallet.BANK) Wallet.CASH else Wallet.BANK
fun Entry.day(): LocalDate = Instant.ofEpochMilli(timestamp).atZone(india).toLocalDate()

enum class Filter(val label: String) {
    ALL("All"), SPENT("Expenses"), RECEIVED("Income"), MOVED("Transfers")
}

data class HistoryFilter(
    val query: String = "",
    val type: Filter = Filter.ALL,
    val wallet: Wallet? = null,
    val categoryName: String? = null,
    val month: LocalDate? = null
) {
    fun apply(entries: List<Entry>, categories: Map<String, Category>): List<Entry> {
        val term = query.trim()
        return entries.filter { e ->
            val transfer = e.transferKey != null
            val matchesType = when (type) {
                Filter.ALL -> true
                Filter.SPENT -> !transfer && e.type == Kind.EXPENSE
                Filter.RECEIVED -> !transfer && e.type == Kind.INCOME
                Filter.MOVED -> transfer
            }
            matchesType && (wallet == null || transfer || wallet == e.accountId) &&
                (categoryName == null || (!transfer && categories[e.categoryId]?.name == categoryName)) &&
                (month == null || month.withDayOfMonth(1) == e.day().withDayOfMonth(1)) &&
                (term.isEmpty() || listOfNotNull(
                    e.note, e.payee, categories[e.categoryId]?.name, e.accountId.label,
                    if (transfer) e.accountId.other().label else null, rupees(e.amountPaise), e.upiRef
                ).any { it.contains(term, ignoreCase = true) })
        }
    }
}

fun monthlyTotal(entries: List<Entry>, kind: Kind, day: LocalDate): BigInteger {
    val start = day.withDayOfMonth(1)
    val from = start.startMillis()
    val end = start.plusMonths(1).startMillis()
    return entries.asSequence().filter {
        it.timestamp in from until end && it.type == kind && !it.needsReview && it.transferKey == null
    }.sumOf { it.amountPaise.toBigInteger() }
}
