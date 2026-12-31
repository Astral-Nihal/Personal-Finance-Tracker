package com.astralnihal.financetracker

import androidx.compose.runtime.mutableStateOf
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asAndroidBitmap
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
    private val ui = createComposeRule()
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, FinanceDb::class.java
    ).build()

    // Dispose Compose and stop its Room collectors before closing the test database.
    @get:Rule val lifecycle: org.junit.rules.RuleChain = org.junit.rules.RuleChain.outerRule(
        object : org.junit.rules.ExternalResource() {
            override fun after() = db.close()
        }
    ).around(ui)

    private fun waitFor(label: String) {
        ui.waitUntil(8000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private val settings = SmsSettings("1234", true)
    private val sender = "AX-INDBNK-S"
    private val body = "Sent Rs.20.00 from A/c *1234 on 30-12-26 to Example.RRN 012345678901.Avl Bal Rs.79.00.Not you?SMS BLOCK to 1234567890-Bank"
    private val date = java.time.LocalDate.of(2026, 12, 30)
    private val arrival = date.startMillis() + 1000

    @Test fun sheetDragAndTabReturnPreserveState() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(5000, 2500, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithContentDescription("Add transaction").performClick()
        ui.onNodeWithContentDescription("Drag down to dismiss").performTouchInput {
            swipe(center, center.copy(y = center.y + height * .35f), 350)
        }
        ui.onNodeWithContentDescription("Amount").assertExists()
        ui.onNodeWithContentDescription("Drag down to dismiss").performTouchInput {
            swipe(center, center.copy(y = center.y + height * 6f), 300)
        }
        waitFor("Total balance")
        ui.onNodeWithText("Reports").performClick()
        ui.onNodeWithText("Yearly").performClick()
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Reports").performClick()
        ui.onNodeWithText("Yearly").assertIsSelected()
        Assert.assertTrue(runBlocking { ledger.history().first().isEmpty() })
    }

    @Test fun swipesMoveOneTabAtATimeAndStopAtEdges() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        render(ledger)
        waitFor("Total balance")
        fun swipe(next: Boolean, expected: String) {
            ui.onRoot().performTouchInput {
                val left = center.copy(x = width * .15f)
                val right = center.copy(x = width * .85f)
                if (next) swipe(right, left, 300) else swipe(left, right, 300)
            }
            waitFor(expected)
        }
        swipe(false, "Total balance")
        ui.onRoot().performTouchInput {
            swipe(center, center.copy(x = center.x - width * .10f), 500)
        }
        ui.onNodeWithText("Total balance").assertExists()
        swipe(true, "0 transactions")
        swipe(true, "Monthly")
        swipe(true, "Enable SMS import")
        swipe(true, "Edit opening balances")
        swipe(true, "Edit opening balances")
        swipe(false, "Enable SMS import")
        swipe(false, "Monthly")
        swipe(false, "0 transactions")
        swipe(false, "Total balance")
    }

    @Test fun historyCategoriesFollowTransactionType() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Expenses").performClick()
        ui.onNodeWithText("Category").performClick()
        ui.onNodeWithText("Salary", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Other").assertExists()
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Income").performClick()
        ui.onNodeWithText("Category").performClick()
        ui.onNodeWithText("Food", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Salary").performClick()
        ui.onNodeWithText("Transfers").performClick()
        ui.onNodeWithText("Category").assertDoesNotExist()
        ui.onNodeWithText("Salary").assertDoesNotExist()
        ui.onNodeWithText("All").performClick()
        ui.onNodeWithText("Category").performClick()
        ui.onAllNodesWithText("Other", substring = true).assertCountEquals(1)
        ui.onNodeWithText("Other").performScrollTo().performClick()
        ui.onNodeWithText("Expenses").performClick()
        ui.onNodeWithText("Other").assertIsDisplayed()
        ui.onNodeWithText("Income").performClick()
        ui.onNodeWithText("Other").assertIsDisplayed()
    }

    @Test fun reviewWithoutSettingsReachesSetup() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithText("Review").performClick()
        waitFor("Enable SMS import")
        ui.onNodeWithText("Enable SMS import").assertIsNotEnabled()
        ui.onNodeWithText("No payments waiting for review.").assertExists()
    }

    @Test fun hiddenHistoryCannotInterceptBackOrExposeItsMenu() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Account").performClick()
        ui.onNodeWithText("All accounts").assertIsSelected()
        ui.onNodeWithText("Reports").performClick()
        waitFor("Monthly")
        ui.onNodeWithText("All accounts").assertDoesNotExist()
        ui.onNodeWithText("Total balance").assertDoesNotExist()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitFor("Total balance")
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Account").assertIsDisplayed()
        ui.onNodeWithText("All accounts").assertDoesNotExist()
    }

    private lateinit var dispatcher: OnBackPressedDispatcher

    private fun gesture(commit: Boolean) {
        ui.runOnIdle {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(160f, 300f, .58f, BackEventCompat.EDGE_LEFT))
        }
        ui.mainClock.advanceTimeBy(64)
        ui.runOnUiThread {
            if (commit) dispatcher.onBackPressed() else dispatcher.dispatchOnBackCancelled()
        }
        ui.waitForIdle()
    }

    @Test fun predictiveBackCancelsAndCommitsWithoutLosingFormOrTabState() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(10000, 5000, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithText("Accounts").performClick()
        ui.onNodeWithText("Transfer money").performClick()
        ui.onNodeWithText("Cancel").assertExists()
        gesture(false)
        ui.onNodeWithText("Cancel").assertExists()
        gesture(true)
        waitFor("Edit opening balances")
        gesture(false)
        ui.onNodeWithText("Edit opening balances").assertExists()
        gesture(true)
        waitFor("Total balance")
        Assert.assertTrue(runBlocking { ledger.history().first().isEmpty() })
    }

    private fun render(ledger: Ledger) {
        ui.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val current = remember { mutableStateOf(palettes.first { it.name == "Deep Cobalt" }) }
            val mode = remember { mutableStateOf(Mode.LIGHT) }
            val reduce = remember { mutableStateOf(false) }
            GlassTheme(current.value, mode.value, { current.value = it }, { mode.value = it },
                reduce.value, { reduce.value = it }) {
                Tracker(ledger) {}
            }
        }
    }

    private fun sampleScreen(name: String, dialog: Boolean = false) {
        if (InstrumentationRegistry.getArguments().getString("samples") != "yes") return
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        // Allow the device render thread to present the frame after the test clock settles.
        android.os.SystemClock.sleep(180)
        val target = if (dialog) ui.onNode(isDialog()) else ui.onRoot()
        val image = target.captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        java.io.File(dir, "$name.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun skeletonsExposeOnlyLoadingAndFollowPageState() {
        val page = mutableStateOf(Skeleton.Home)
        val yearly = mutableStateOf(false)
        val payments = mutableStateOf(true)
        val mode = mutableStateOf(Mode.LIGHT)
        ui.setContent {
            GlassTheme(palettes.first { it.name == "Deep Cobalt" }, mode.value, {}, {}) {
                PageSkeleton(page.value, yearly.value, payments.value)
            }
        }
        fun checkPage(name: String) {
            ui.onNode(hasProgressBarRangeInfo(androidx.compose.ui.semantics.ProgressBarRangeInfo.Indeterminate))
                .assertIsDisplayed()
            ui.onAllNodes(hasClickAction()).assertCountEquals(0)
            sampleScreen(name)
        }
        Skeleton.entries.forEach { screen ->
            ui.runOnIdle { page.value = screen }
            checkPage("skeleton${screen.name}")
        }
        ui.runOnIdle { mode.value = Mode.DARK; page.value = Skeleton.Reports; yearly.value = true }
        checkPage("skeletonYear")
        ui.runOnIdle { page.value = Skeleton.Review; payments.value = false }
        checkPage("skeletonEmpty")
    }

    @Test fun historyScrollsBehindDockAndLastTransactionClearsIt() {
        val ledger = db.ledger()
        runBlocking {
            ledger.configure(100000, 50000, today())
            repeat(24) { index ->
                ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 100,
                    categoryId = "EXPENSE_Food", timestamp = today().startMillis() + index, payee = "Sample $index"))
            }
        }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithText("History").performTouchInput { click() }
        waitFor("24 transactions")
        val list = ui.onNode(hasScrollToIndexAction())
        val dock = ui.onNodeWithContentDescription("Add transaction").fetchSemanticsNode().boundsInRoot
        val viewport = list.fetchSemanticsNode().boundsInRoot
        Assert.assertTrue("History should extend behind the dock", viewport.bottom >= dock.bottom)
        list.performScrollToIndex(10)
        sampleScreen("edgeHistory")
        list.performScrollToIndex(24)
        val last = ui.onNodeWithText("Sample 0")
        last.assertIsDisplayed()
        Assert.assertTrue("Last row is obstructed", last.fetchSemanticsNode().boundsInRoot.bottom < dock.top)
        sampleScreen("edgeEnd")
        last.performTouchInput { click() }
        waitFor("Edit transaction")
        ui.onNodeWithText("Cancel").performClick()
        waitFor("Sample 0")
    }

    @Test fun repeatedNavigation() {
        val ledger = db.ledger()
        runBlocking {
            ledger.configure(100000, 50000, today().withDayOfYear(1))
            ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 18500,
                categoryId = "EXPENSE_Food", timestamp = today().startMillis()))
        }
        render(ledger)
        waitFor("Total balance")
        val measure = InstrumentationRegistry.getArguments().getString("frames") == "yes"
        fun stats(option: String): String {
            val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
            val pipe = automation.executeShellCommand("dumpsys gfxinfo com.astralnihal.financetracker $option")
            return android.os.ParcelFileDescriptor.AutoCloseInputStream(pipe).bufferedReader().use { it.readText() }
        }
        fun cycle() {
            listOf("Reports", "Accounts", "History", "Home").forEach {
                ui.onNodeWithText(it).performClick()
                ui.waitForIdle()
            }
        }
        cycle()
        if (measure) {
            stats("reset")
            repeat(4) { cycle() }
            val lines = stats("").lineSequence().filter {
                it.contains("Total frames") || it.contains("Janky frames") || it.contains("percentile")
            }.joinToString("\n")
            InstrumentationRegistry.getInstrumentation().sendStatus(0, android.os.Bundle().apply {
                putString("stream", lines)
            })
        }
        ui.onNodeWithText("Total balance").assertExists()
    }

    @Test fun chooseTheme() {
        val ledger = db.ledger()
        runBlocking {
            ledger.configure(12345678, 102500, today())
            ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 18500,
                categoryId = "EXPENSE_Food", timestamp = today().startMillis(), payee = "Coffee House"))
            ledger.record(Entry(accountId = Wallet.BANK, type = Kind.INCOME, amountPaise = 1250000,
                categoryId = "INCOME_Salary", timestamp = today().startMillis() + 1, payee = "Studio salary"))
        }
        render(ledger)
        waitFor("Total balance")
        sampleScreen("light")
        ui.onNodeWithContentDescription("Color theme, Deep Cobalt").performClick()
        ui.onNodeWithText("Dark").performClick()
        ui.onNodeWithText("Dark").assertIsSelected()
        ui.onNodeWithText("Close").performClick()
        sampleScreen("dark")
        ui.onNodeWithContentDescription("Color theme, Deep Cobalt").performClick()
        ui.onNodeWithText("Mint Sorbet").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Color theme, Mint Sorbet").assertExists()
        sampleScreen("mint")
        ui.onNodeWithText("Reports").performClick()
        waitFor("Monthly")
        sampleScreen("reports")
        ui.onNodeWithText("Accounts").performClick()
        ui.onNodeWithText("Mint Sorbet", substring = true).assertExists()
        ui.onNodeWithContentDescription("Color theme, Mint Sorbet").performClick()
        ui.onNodeWithText("Dark").assertIsSelected()
        ui.onNodeWithText("Light").performClick()
        ui.onNodeWithText("Light").assertIsSelected()
        ui.onNodeWithText("Electric Orchid").performScrollTo().performClick()
        sampleScreen("orchid")
        ui.onNodeWithText("Home").performClick()
        ui.onNodeWithContentDescription("Color theme, Electric Orchid").assertExists()
        ui.onNodeWithContentDescription("Color theme, Electric Orchid").performClick()
        ui.onNodeWithText("System").performClick()
        ui.onNodeWithText("System").assertIsSelected()
        ui.onNodeWithContentDescription("Reduce motion").performClick().assertIsOn()
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("Cash").performClick()
        waitFor("Coffee House")
        ui.onNodeWithText("1 transaction").assertExists()
        ui.onNodeWithText("Studio salary").assertDoesNotExist()
        sampleScreen("history")
        ui.onNodeWithText("Home").performClick()
        ui.onNodeWithText("View all").performClick()
        waitFor("Studio salary")
        ui.onNodeWithContentDescription("Search history").performTextInput("Coffee")
        waitFor("1 transaction")
        ui.onNodeWithText("Studio salary").assertDoesNotExist()
        ui.onNodeWithContentDescription("Clear search").performClick()
        waitFor("2 transactions")
        waitFor("Studio salary")
        ui.onNodeWithText("Studio salary").assertIsDisplayed()
        Assert.assertEquals(2, runBlocking { ledger.history().first().size })
    }

    @Test fun filtersExpandInPlaceAndOpeningBalancesCanBeCancelled() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        render(ledger)
        waitFor("Accounts")
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Account").performClick()
        ui.onAllNodes(isDialog()).assertCountEquals(0)
        ui.onNodeWithText("All accounts").assertIsSelected()
        sampleScreen("filters")
        ui.onNodeWithText("Month").performClick()
        ui.onNodeWithText("All accounts").assertDoesNotExist()
        ui.onNodeWithText("All months").performClick()
        ui.onNodeWithText("All months").assertDoesNotExist()
        ui.onNodeWithText("Accounts").performClick()
        sampleScreen("accounts")
        ui.onNodeWithText("Edit opening balances").performClick()
        sampleScreen("opening")
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithText("Edit opening balances").assertExists()
        ui.onNodeWithText("Transfer money").performClick()
        sampleScreen("transfer")
        ui.onNodeWithText("Swap accounts").performClick()
        ui.onNodeWithText("Cancel").performClick()
        Assert.assertTrue(runBlocking { ledger.history().first().isEmpty() })
    }

    @Test fun fileControlsAndPasswordConfirmation() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(1000, 2000, today()) }
        render(ledger)
        waitFor("Accounts")
        ui.onNodeWithText("Accounts").performClick()
        ui.onNodeWithText("Export and backup").performScrollTo().performClick()
        ui.onNodeWithText("Month").performClick()
        ui.onNodeWithText("Export CSV").assertIsEnabled()
        sampleScreen("export")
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

    @Test fun dailyFlowPagesAndSelectsDates() {
        val ledger = db.ledger()
        val month = java.time.YearMonth.from(today()).minusMonths(1)
        val last = month.atEndOfMonth()
        runBlocking {
            ledger.configure(1000000, 500000, month.atDay(1))
            repeat(7) { n ->
                val time = last.minusDays(n.toLong()).startMillis()
                ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE,
                    amountPaise = (n + 1) * 2450L, categoryId = if (n % 2 == 0) "EXPENSE_Food" else "EXPENSE_Bills",
                    timestamp = time))
                if (n % 2 == 0) ledger.record(Entry(accountId = Wallet.BANK, type = Kind.INCOME,
                    amountPaise = (8 - n) * 3200L, categoryId = "INCOME_Salary", timestamp = time + 1))
            }
        }
        render(ledger)
        waitFor("Reports")
        ui.onNodeWithText("Reports").performClick()
        ui.onNodeWithContentDescription("Previous period").performClick()
        waitFor("Daily cash flow")
        ui.onNodeWithContentDescription("Later days").assertIsNotEnabled()
        val day = last.minusDays(2).format(dateFormat)
        ui.onNodeWithContentDescription("$day, income ₹192.00, expense ₹73.50").performClick().assertIsSelected()
        ui.onNodeWithText("₹73.50").assertIsDisplayed()
        sampleScreen("daily")
        ui.onNodeWithContentDescription("Earlier days").performClick()
        ui.onNodeWithContentDescription(last.minusDays(7).format(dateFormat), substring = true).assertIsSelected()
        ui.onNodeWithContentDescription("Later days").performClick()
        ui.onNodeWithContentDescription(last.format(dateFormat), substring = true).assertIsSelected()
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
        render(ledger)
        waitFor("Reports")
        ui.onNodeWithText("Reports").performClick()
        ui.onNodeWithText("−₹50.00").assertExists()
        ui.onNodeWithText("Yearly").performClick()
        ui.onNodeWithText(if (start.month != now.month) "−₹62.50" else "−₹50.00").assertExists()
        val title = now.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", java.util.Locale.ENGLISH))
        ui.onNodeWithContentDescription("$title, received", substring = true).performClick()
        ui.onNodeWithText(title).assertExists()
        // Scroll through the dock overlap before sending a real touch to the row.
        ui.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        ui.onNodeWithText("25%").assertExists()
        val food = ui.onNodeWithText("Food")
        val dock = ui.onNodeWithContentDescription("Add transaction").fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(food.fetchSemanticsNode().boundsInRoot.bottom < dock.top)
        sampleScreen("edgeCategory")
        food.performTouchInput { click() }
        waitFor("Test lunch")
        ui.onNodeWithText("Test bill").assertDoesNotExist()
        ui.onNodeWithText("January").assertDoesNotExist()
        ui.onNodeWithText("Test lunch").performClick()
        ui.onNodeWithText("Edit transaction").assertIsDisplayed()
        ui.onAllNodes(isDialog()).assertCountEquals(1)
        ui.onNodeWithContentDescription("Drag down to dismiss").assertDoesNotExist()
        ui.onNodeWithText("Cancel").performClick()
        waitFor("Test lunch")
        gesture(false)
        ui.onNodeWithText("Test lunch").assertExists()
        gesture(true)
        waitFor("25%")
        ui.onNodeWithText("Test lunch").assertDoesNotExist()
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
        render(ledger)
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

    @Test fun pillAndSwitchAcceptReversalsWhileAnimating() {
        val index = mutableStateOf(0)
        val checked = mutableStateOf(false)
        ui.setContent {
            GlassTheme(palettes.first(), Mode.LIGHT, {}, {}) {
                androidx.compose.foundation.layout.Column {
                    SliderTabs(listOf("First", "Middle", "Last"), index.value, { index.value = it })
                    SquashSwitch(checked.value, { checked.value = it }, androidx.compose.ui.Modifier)
                }
            }
        }
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithText("Last").performClick()
            ui.onNode(isToggleable()).performClick()
            ui.mainClock.advanceTimeBy(64)
            ui.onNodeWithText("Middle").performClick()
            ui.onNode(isToggleable()).performClick()
            ui.mainClock.advanceTimeBy(48)
            ui.onNodeWithText("First").performClick()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitForIdle()
        ui.onNodeWithText("First").assertIsSelected()
        ui.onNodeWithText("Last").assertIsNotSelected()
        ui.onNode(isToggleable()).assertIsOff()
    }

    @Test fun briefTapCannotConfirmReset() {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        ui.setContent { HoldToConfirm("reset") { calls.incrementAndGet() } }
        val control = ui.onNodeWithText("Hold to reset")
        control.performTouchInput { click() }
        ui.waitForIdle()
        Assert.assertEquals(0, calls.get())
        control.performTouchInput { down(center) }
        ui.waitUntil(3000) { calls.get() == 1 }
        control.performTouchInput { up() }
        ui.waitForIdle()
        Assert.assertEquals(1, calls.get())
    }

    @Test fun calendarRespectsTrackingWindow() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(10000, 5000, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithContentDescription("Add transaction").performClick()
        ui.onNodeWithText("Date").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Previous month").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Next month").assertIsNotEnabled()
        ui.onNodeWithText(today().dayOfMonth.toString()).assertIsSelected()
        ui.onNodeWithText("Set date").performClick()
        ui.onNodeWithText("Set date").assertDoesNotExist()
        ui.onNodeWithText("Cancel").performScrollTo().performClick()
        waitFor("Total balance")
        Assert.assertTrue(runBlocking { ledger.history().first().isEmpty() })
    }

    @Test fun homeTransactionOpensInBoundedDialog() {
        val ledger = db.ledger()
        runBlocking {
            ledger.configure(10000, 5000, today())
            ledger.record(Entry(accountId = Wallet.CASH, type = Kind.EXPENSE, amountPaise = 1250,
                categoryId = "EXPENSE_Food", timestamp = today().startMillis(), payee = "Coffee House"))
        }
        render(ledger)
        waitFor("Total balance")
        val screen = ui.onRoot().fetchSemanticsNode().size
        ui.onNodeWithText("Coffee House").performScrollTo().performClick()
        waitFor("Edit transaction")
        val form = ui.onNode(hasScrollAction() and hasAnyAncestor(isDialog()) and
            hasAnyDescendant(hasText("Edit transaction"))).fetchSemanticsNode().size
        Assert.assertTrue("Popup $form must fit inside $screen", form.width < screen.width && form.height < screen.height)
        sampleScreen("transactionPopup", dialog = true)
        ui.onNodeWithText("Delete transaction").performScrollTo().assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitFor("Coffee House")
        ui.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test fun manualExpenseLifecycle() {
        val ledger = db.ledger()
        runBlocking { ledger.configure(10000, 5000, today()) }
        render(ledger)
        waitFor("Total balance")
        ui.onNodeWithContentDescription("Add transaction").performClick()
        ui.onNodeWithContentDescription("Amount").performTextInput("12.34")
        sampleScreen("editor")
        ui.onNodeWithText("Choose category").performScrollTo().performClick()
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Save transaction").performScrollTo().performClick()
        waitFor("₹37.66")
        ui.onNodeWithText("History").performClick()
        ui.onNodeWithText("Food").performClick()
        ui.onAllNodes(isDialog()).assertCountEquals(1)
        ui.onNodeWithContentDescription("Amount").performTextReplacement("10")
        ui.onNodeWithText("Save changes").performScrollTo().performClick()
        waitFor("−₹10.00")
        ui.onNodeWithText("Food").performClick()
        ui.onNodeWithText("Delete transaction").performScrollTo().performClick()
        ui.onNodeWithText("Delete").performClick()
        waitFor("0 transactions")
        Assert.assertTrue(runBlocking { ledger.history().first().isEmpty() })
    }
}
