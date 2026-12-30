package com.astralnihal.financetracker

import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class DataFilesTest {
    private val start = LocalDate.of(2026, 12, 1).startMillis()
    private val january = YearMonth.of(2027, 1)
    private val midnight = january.atDay(1).startMillis()
    private val row = Entry(1, Wallet.BANK, Kind.EXPENSE, 1205, "food", midnight,
        "A, \"B\"", " =1+1\nsecond line ₹ • café", Source.SMS, "012345678901")
    private val data = LedgerData(Wallet.entries.map { Account(it, 10000, start) },
        listOf(Category("food", "Food", Kind.EXPENSE), Category("pay", "Pay", Kind.INCOME)) +
            Kind.entries.map { Category("transfer_$it", "Self transfer", it, true) },
        listOf(row), SmsSettings("0123", true), emptyList(), listOf(SeenSms("012345678901")))

    @Test fun exactCsvFormat() {
        val out = ByteArrayOutputStream()
        assertEquals(1, data.writeCsv(out, ExportRange.MONTH, january))
        assertEquals("\uFEFFdate,time,type,amount,account,category,payee,note,source,upi_ref\r\n" +
            "\"2027-01-01\",\"00:00:00\",\"expense\",\"12.05\",\"Indian Bank\",\"Food\"," +
            "\"A, \"\"B\"\"\",\"' =1+1\nsecond line ₹ • café\",\"sms\",\"012345678901\"\r\n", out.toString("UTF-8"))
    }

    @Test fun rangesAndFormulaProtection() {
        val rows = listOf(row, row.copy(id = 2, timestamp = midnight - 1),
            row.copy(id = 3, timestamp = january.plusMonths(1).atDay(1).startMillis()),
            row.copy(id = 4, needsReview = true))
        fun count(range: ExportRange) = data.copy(entries = rows).writeCsv(ByteArrayOutputStream(), range, january)
        assertEquals(1, count(ExportRange.MONTH))
        assertEquals(2, count(ExportRange.YEAR))
        assertEquals(3, count(ExportRange.ALL))
        for (prefix in listOf("=", "+", "-", "@", "\t=", "  @")) {
            val out = ByteArrayOutputStream()
            data.copy(entries = listOf(row.copy(payee = prefix + "test"))).writeCsv(out, ExportRange.ALL, january)
            assertTrue(out.toString("UTF-8").contains("\"'$prefix" + "test\""))
        }
    }

    @Test fun backupRoundTripAndFailures() {
        val password = "sample long passphrase".toCharArray()
        val file = BackupFile.encode(data, password)
        assertFalse(file.contentEquals(BackupFile.encode(data, password)))
        assertEquals(data, BackupFile.decode(file.inputStream(), password).data)
        assertTrue(runCatching { BackupFile.decode(file.inputStream(), "different passphrase".toCharArray()) }.isFailure)
        assertTrue(runCatching { BackupFile.decode(file.take(20).toByteArray().inputStream(), password) }.isFailure)
        file[file.lastIndex] = (file.last().toInt() xor 1).toByte()
        assertTrue(runCatching { BackupFile.decode(file.inputStream(), password) }.isFailure)
    }
}
