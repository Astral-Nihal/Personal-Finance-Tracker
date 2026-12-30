package com.astralnihal.financetracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.*

class TrackerTest {
    @get:Rule val ui = createComposeRule()
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, FinanceDb::class.java
    ).build()

    @After fun cleanup() = db.close()

    private fun waitFor(label: String) {
        ui.waitUntil(8000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private val settings = SmsSettings("1234", true)
    private val sender = "AX-INDBNK-S"
    private val body = "Sent Rs.20.00 from A/c *1234 on 30-12-26 to Example.RRN 012345678901.Avl Bal Rs.79.00.Not you?SMS BLOCK to 1234567890-Bank"
    private val date = java.time.LocalDate.of(2026, 12, 30)
    private val arrival = date.startMillis() + 1000

    @Test fun fileControlsAndPasswordConfirmation() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        ui.setContent { MaterialTheme { Tracker(ledger) {} } }
        waitFor("Accounts")
        ui.onNodeWithText("Accounts").performClick()
        ui.onNodeWithText("Export and backup").performScrollTo().performClick()
        ui.onNodeWithText("Month").performClick()
        ui.onNodeWithText("Export CSV").assertIsEnabled()
        ui.onNodeWithText("Year").performClick()
        ui.onNodeWithText("All time").performClick()
        ui.onNodeWithText("Create backup").performScrollTo().performClick()
        ui.onNodeWithText("Choose location").assertIsNotEnabled()
        ui.onNodeWithText("Password").performTextInput("Testing12345")
        ui.onNodeWithText("Repeat password").performTextInput("Testing12345")
        ui.onNodeWithText("Choose location").assertIsEnabled()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Choose backup").performScrollTo().assertIsEnabled()
    }

    @Test fun reportNavigationAndCategoryDetails() {
        val ledger = db.ledger()
        val now = today()
        val start = now.withDayOfYear(1)
        runBlocking {
            ledger.configure(100000, 50000, start)
            val entry = Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 1250,
                categoryId = "EXPENSE_Food", timestamp = now.startMillis(), note = "Test lunch")
            ledger.record(entry)
            ledger.record(entry.copy(amountPaise = 3750, categoryId = "EXPENSE_Bills", note = "Test bill"))
            ledger.transfer(Wallet.BANK, Wallet.CASH, 1000, now.startMillis())
            if (start.month != now.month) ledger.record(entry.copy(timestamp = start.startMillis(), note = "January"))
        }
        ui.setContent { MaterialTheme { Tracker(ledger) {} } }
        waitFor("Reports")
        ui.onNodeWithText("Reports").performClick()
        ui.onNodeWithText("−₹50.00").assertExists()
        ui.onNodeWithText("Yearly").performClick()
        ui.onNodeWithText(if (start.month != now.month) "−₹62.50" else "−₹50.00").assertExists()
        val title = now.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.ENGLISH))
        ui.onNodeWithContentDescription("$title, received", substring = true).performClick()
        ui.onNodeWithText(title).assertExists()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Food"))
        ui.onNodeWithText("25%").assertExists()
        ui.onNodeWithText("Food").performClick()
        waitFor("Test lunch")
        ui.onNodeWithText("Test bill").assertDoesNotExist()
        ui.onNodeWithText("January").assertDoesNotExist()
        ui.onNodeWithText("Test lunch").performClick()
        ui.onNodeWithText("Edit transaction").assertExists()
        ui.onNodeWithText("Cancel").performClick()
        waitFor("Test lunch")
    }

    @Test fun simulatedInboxAndLiveOverlap() = runBlocking {
        val ledger = db.ledger()
        ledger.configure(10000, 5000, date)
        ledger.saveSettings(settings)
        val credit = "Your A/c *1234 is credited with Rs.20.00 on 30-12-26 by Example. RRN 123456789012. Available balance is Rs. 120.00 - Bank"
        val cursor = android.database.MatrixCursor(arrayOf("address", "date", "body"))
        cursor.addRow(arrayOf<Any>("AX-OTHERX-T", arrival, body))
        cursor.addRow(arrayOf<Any>(sender, arrival, "Your OTP is 000000"))
        cursor.addRow(arrayOf<Any>(sender, arrival, credit))
        cursor.addRow(arrayOf<Any>(sender, arrival + 1, body))
        cursor.addRow(arrayOf<Any>(sender, arrival + 2, credit))
        Assert.assertTrue(ledger.receive(sender, body, arrival + 1, settings))
        Assert.assertEquals(1, cursor.use { importBankRows(it, ledger, settings) })
        val pending = ledger.drafts().first()
        Assert.assertEquals(listOf(Kind.INCOME, Kind.EXPENSE), pending.map { it.type })
        val bank = ledger.balances().first().first().account
        Assert.assertEquals(12000L.toBigInteger(), pending.first().expectedBalance(bank, emptyList()))
    }

    @Test fun duplicateAndReviewRules() = runBlocking {
        val ledger = db.ledger()
        ledger.configure(10000, 5000, date)
        Assert.assertFalse(ledger.receive(sender, body, arrival, settings))
        ledger.saveSettings(settings)
        Assert.assertFalse(ledger.receive(sender, body.replace("1234 on", "4567 on"), arrival, settings))
        Assert.assertFalse(ledger.receive(sender, body.replace("30-12", "29-12"), arrival, settings))
        val results = List(4) { async { ledger.receive(sender, body, arrival, settings) } }.awaitAll()
        Assert.assertEquals(1, results.count { it })
        val draft = ledger.drafts().first().single()
        Assert.assertEquals(10000L, ledger.balances().first().first().current)
        Assert.assertTrue(ledger.history().first().isEmpty())
        val invalid = Entry(accountId = Wallet.BANK, type = Kind.EXPENSE, amountPaise = 2000,
            categoryId = "INCOME_Gift", timestamp = arrival, source = Source.SMS, upiRef = draft.ref)
        Assert.assertTrue(runCatching { ledger.confirm(draft.token, invalid) }.isFailure)
        Assert.assertEquals(draft, ledger.drafts().first().single())
        ledger.dismiss(draft.token)
        Assert.assertFalse(ledger.receive("JD-INDBNK-P", body, arrival + 100, settings))
        val missing = body.replace("012345678901", "01234567890")
        Assert.assertTrue(ledger.receive(sender, missing, arrival, settings))
        Assert.assertFalse(ledger.receive(sender, missing, arrival, settings))
        val partial = ledger.drafts().first().single()
        Assert.assertNull(partial.ref)
        Assert.assertEquals(SmsResult.Reason.REFERENCE, partial.reason)
        Assert.assertEquals(2000L, partial.amount)
        ledger.restart(10000, 5000, date)
        Assert.assertTrue(ledger.drafts().first().isEmpty())
        Assert.assertTrue(ledger.receive(sender, body, arrival, settings))
        ledger.saveSettings(settings.copy(enabled = false))
        Assert.assertFalse(ledger.receive(sender, missing, arrival, settings))
    }

    @Test fun confirmSmsPayment() {
        val ledger = db.ledger()
        runBlocking {
            ledger.configure(10000, 5000, date)
            ledger.saveSettings(settings)
            ledger.receive(sender, body, arrival, settings)
        }
        ui.setContent { MaterialTheme { Tracker(ledger) {} } }
        waitFor("Review")
        ui.onNodeWithText("Review").performClick()
        waitFor("Review payment")
        ui.onNodeWithText("Balance mismatch", substring = true).assertExists()
        ui.onNodeWithText("Review payment").performScrollTo().performClick()
        ui.onNodeWithText("Choose category").performScrollTo().performClick()
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Confirm payment").performScrollTo().performClick()
        waitFor("No payments waiting for review.")
        runBlocking {
            val saved = ledger.history().first().single()
            Assert.assertEquals("012345678901", saved.upiRef)
            Assert.assertEquals(Source.SMS, saved.source)
            Assert.assertEquals(8000L, ledger.balances().first().first().current)
            ledger.edit(saved.copy(note = "Edited"))
            Assert.assertFalse(ledger.receive(sender, body, arrival, settings))
        }
    }

    @Test fun manualExpenseLifecycle() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(10000, 5000, today()) }
        ui.setContent { MaterialTheme { Tracker(ledger) {} } }
        waitFor("Add transaction")
        ui.onNodeWithText("Add transaction").performClick()
        ui.onNodeWithText("Amount").performTextInput("12.34")
        ui.onNodeWithText("Choose category").performScrollTo().performClick()
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Save transaction").performScrollTo().performClick()
        waitFor("₹37.66")
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Amount").performTextReplacement("10")
        ui.onNodeWithText("Save changes").performScrollTo().performClick()
        waitFor("−₹10.00")
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Delete transaction").performScrollTo().performClick()
        ui.onNodeWithText("Delete").performClick()
        waitFor("0 transactions")
        Assert.assertTrue(runBlocking { ledger.history().first().isEmpty() })
    }
}
