package com.astralnihal.financetracker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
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
