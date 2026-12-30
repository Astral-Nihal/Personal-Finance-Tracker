package com.astralnihal.financetracker

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LedgerTest {
    @Test fun encryptedBackupRestoreAndRollback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FinanceDb::class.java).build()
        val fresh = Room.inMemoryDatabaseBuilder(context, FinanceDb::class.java).build()
        try {
            val ledger = db.ledger()
            val date = today()
            val time = date.startMillis()
            ledger.configure(15000, 3000, date)
            ledger.transfer(Wallet.BANK, Wallet.CASH, 500, time)
            ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 100,
                categoryId = "EXPENSE_Food", timestamp = time, note = "Sample"))
            val settings = SmsSettings("1234", true)
            ledger.saveSettings(settings)
            val day = date.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yy", java.util.Locale.ENGLISH))
            val body = "Sent Rs.20.00 from A/c *1234 on $day to Test.RRN 012345678901.Avl Bal Rs.125.00"
            assertTrue(ledger.receive("AX-INDBNK-S", body, time, settings))
            val before = ledger.exportData()
            val password = "example-only-test".toCharArray()
            val file = BackupFile.encode(before, password)
            val data = BackupFile.decode(file.inputStream(), password).data
            val target = fresh.ledger()
            target.restore(data, target.exportData())
            assertEquals(before, target.exportData())
            assertEquals(listOf(14500L, 3400L), target.balances().first().map { it.current })
            assertFalse(target.receive("AX-INDBNK-S", body, time, settings))
            assertEquals(3, data.writeCsv(java.io.ByteArrayOutputStream(), ExportRange.ALL, java.time.YearMonth.from(date)))
            val broken = data.copy(entries = data.entries.drop(1))
            assertTrue(runCatching { target.restore(broken, before) }.isFailure)
            val overflow = data.copy(accounts = data.accounts.map {
                if (it.id == Wallet.CASH) it.copy(openingBalancePaise = Long.MAX_VALUE) else it
            })
            assertTrue(runCatching { target.restore(overflow, before) }.isFailure)
            assertEquals(before, target.exportData())
            target.dismiss("012345678901")
            assertTrue(runCatching { target.restore(data, before) }.exceptionOrNull() is LedgerChanged)
            assertTrue(target.exportData().pending.isEmpty())
            target.restore(data, target.exportData())
            assertEquals(before, target.exportData())
        } finally {
            db.close()
            fresh.close()
        }
    }

    @Test fun editDeleteAndRestart() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, FinanceDb::class.java).build()
        try {
            val ledger = db.ledger()
            val start = today().minusDays(1)
            ledger.configure(10000, 5000, start)
            ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 50,
                categoryId = "EXPENSE_Food", timestamp = start.startMillis()))
            val original = ledger.history().first().single()
            assertTrue(runCatching { ledger.edit(original.copy(type = Kind.INCOME)) }.isFailure)
            ledger.edit(original.copy(type = Kind.INCOME, accountId = Wallet.BANK, categoryId = "INCOME_Gift"))
            assertEquals(listOf(10050L, 5000L), ledger.balances().first().map { it.current })
            ledger.remove(original.id)
            ledger.transfer(Wallet.BANK, Wallet.CASH, 100, start.startMillis())
            val move = ledger.history().first().single()
            ledger.edit(move.copy(accountId = Wallet.CASH, amountPaise = 70))
            assertEquals(listOf(10070L, 4930L), ledger.balances().first().map { it.current })
            ledger.remove(ledger.history().first().single().id)
            assertEquals(listOf(10000L, 5000L), ledger.balances().first().map { it.current })
            ledger.transfer(Wallet.CASH, Wallet.BANK, 500, start.startMillis())
            assertTrue(runCatching { ledger.restart(0, 0, today().plusDays(1)) }.isFailure)
            assertEquals(1, ledger.history().first().size)
            val categories = ledger.categories().first()
            ledger.restart(111, 222, today())
            assertTrue(ledger.history().first().isEmpty())
            assertEquals(categories, ledger.categories().first())
            assertEquals(listOf(111L, 222L), ledger.balances().first().map { it.current })
        } finally {
            db.close()
        }
    }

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
