package com.astralnihal.financetracker

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LedgerTest {
    @Test fun accountsAndTransfers() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "ledger-test-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, FinanceDb::class.java, name).build()
        val date = today().minusDays(1)
        val start = date.startMillis()
        var db = open()
        try {
            val ledger = db.ledger()
            ledger.configure(100000, 5000, date)
            val categories = ledger.categories().first()
            assertEquals(2, categories.count { it.excludeFromTotals })
            val entry = Entry(accountId = Wallet.BANK, type = Kind.INCOME, amountPaise = 20000,
                categoryId = categories.first { it.name == "Salary" }.id, timestamp = start)
            ledger.record(entry)
            ledger.record(entry.copy(needsReview = true, categoryId = null, source = Source.SMS))
            ledger.record(entry.copy(type = Kind.EXPENSE, categoryId = "EXPENSE_Food", amountPaise = 1001))
            assertTrue(runCatching { ledger.record(entry.copy(timestamp = start - 1)) }.isFailure)
            assertTrue(runCatching { ledger.transfer(Wallet.BANK, Wallet.BANK, 1, start) }.isFailure)
            val key = ledger.transfer(Wallet.BANK, Wallet.CASH, 30000, start)
            assertEquals(listOf(88999L, 35000L), ledger.balances().first().map { it.current })
            assertEquals(2, ledger.reportEntries(start, start + 1).size)
            assertTrue(ledger.reportEntries(0, start).isEmpty())
            assertTrue(runCatching { ledger.configure(0, 0, today()) }.isFailure)
            db.close()
            db = open()
            val reopened = db.ledger()
            assertEquals(listOf(88999L, 35000L), reopened.balances().first().map { it.current })
            assertEquals(2, reopened.undoTransfer(key))
            reopened.configure(100000, 5000, date)
            reopened.transfer(Wallet.CASH, Wallet.BANK, 4000, start)
            assertEquals(listOf(122999L, 1000L), reopened.balances().first().map { it.current })
            assertTrue(runCatching { reopened.transfer(Wallet.CASH, Wallet.BANK, Long.MAX_VALUE, start) }.isFailure)
            assertEquals(listOf(122999L, 1000L), reopened.balances().first().map { it.current })
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
