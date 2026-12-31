package com.astralnihal.financetracker

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)


fun money(value: Long) = money(value.toBigInteger())

fun money(value: java.math.BigInteger): String {
    val (whole, fraction) = value.abs().toBigDecimal(2).toPlainString().split('.')
    val prefix = whole.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
    val grouped = if (prefix.isEmpty()) whole else "$prefix,${whole.takeLast(3)}"
    return (if (value.signum() < 0) "−₹" else "₹") + "$grouped.$fraction"
}

@Composable
fun Accounts(ledger: Ledger, accounts: List<Balance>, smsTest: @Composable () -> Unit,
             pageState: MutableState<String> = rememberSaveable { mutableStateOf("accounts") }) {
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    var page by pageState
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var arrival by remember { mutableIntStateOf(0) }
    fun navigate(target: String) {
        arrival = if (target == "accounts") -1 else 1
        error = null
        page = target
    }
    fun submit(action: suspend () -> String?) {
        if (saving) return
        saving = true
        scope.launch {
            val key = try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = if (e is IllegalArgumentException) e.message else "Could not save. Please retry."
                return@launch
            } finally {
                saving = false
            }
            navigate("accounts")
            if (key != null && messages.showSnackbar("Transfer saved", "Undo") == SnackbarResult.ActionPerformed) {
                try {
                    ledger.undoTransfer(key)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = "Could not undo the transfer. Check your balances."
                }
            }
        }
    }
    val back = rememberBackPreview(page != "accounts" && page != "files", saving) { navigate("accounts") }
    val transition = Modifier.arrive(page, arrival).backTransform(back)
    if (page == "files") {
        Box(transition) {
            DataFiles(ledger, accounts.firstOrNull()?.account?.openingAt) { navigate("accounts") }
        }
        return
    }
    if (page == "sms") {
        Column(transition.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(pagePadding()), verticalArrangement = Arrangement.spacedBy(panelInset)) {
            Action({ navigate("accounts") }, mark = Mark.PREV) { Text("Back to accounts") }
            smsTest()
        }
        return
    }
    Scaffold(modifier = transition, containerColor = androidx.compose.ui.graphics.Color.Transparent, snackbarHost = { Notice(messages) }) { inset ->
        Column(
            Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding().verticalScroll(key(page) { rememberScrollState() })
                .padding(pagePadding()),
            verticalArrangement = Arrangement.spacedBy(panelInset)
        ) {
            if (page != "accounts") {
                val title = when (page) {
                    "restart" -> "Reset tracking"
                    "transfer" -> "Transfer money"
                    else -> "Opening balances"
                }
                FormHeader(title) { CancelAction({ navigate("accounts") }, enabled = !saving) }
            } else if (accounts.isEmpty()) Heading("Opening balances")
            when {
                page == "restart" -> OpeningForm(emptyList(), saving, restart = true) { bank, cash, date ->
                    submit { ledger.restart(bank, cash, date); null }
                }
                accounts.isEmpty() || page == "edit" -> OpeningForm(accounts, saving) { bank, cash, date ->
                    submit { ledger.configure(bank, cash, date); null }
                }
                page == "transfer" -> TransferForm(accounts, saving) { from, to, amount ->
                    submit { ledger.transfer(from, to, amount, System.currentTimeMillis()) }
                }
                else -> {
                    Heading("Accounts")
                    Text("Tracking since ${openingDate(accounts).format(dateFormat)}", color = muted)
                    GlassPanel(Modifier.fillMaxWidth(), shape = controlPanelShape) {
                        Column {
                            accounts.forEach { row ->
                                Row(Modifier.fillMaxWidth().padding(panelInset), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
                                    Glyph(if (row.account.id == Wallet.BANK) Mark.BANK else Mark.CASH, actionColor)
                                    Column(Modifier.weight(1f)) {
                                        Text(row.account.id.label, style = MaterialTheme.typography.titleMedium)
                                        Text("Opened at ${money(row.account.openingBalancePaise)}",
                                            style = MaterialTheme.typography.bodySmall, color = muted)
                                    }
                                    ChangingAmount(money(row.current), MaterialTheme.typography.titleMedium)
                                }
                                Hairline(Modifier.padding(horizontal = 16.dp))
                            }
                            Action({ navigate("edit") }, Modifier.fillMaxWidth().padding(panelInset), mark = Mark.EDIT) {
                                Text("Edit opening balances")
                            }
                        }
                    }
                    PrimaryButton({ navigate("transfer") }, Modifier.fillMaxWidth()) {
                        Glyph(Mark.MOVE, LocalContentColor.current, 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Transfer money")
                    }
                    PalettePicker()
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (page == "accounts") {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Column {
                        SettingsRow(if (accounts.isEmpty()) "Restore from backup" else "Export and backup") { navigate("files") }
                        Hairline(Modifier.padding(horizontal = 16.dp))
                        SettingsRow("Test SMS reception") { navigate("sms") }
                    }
                }
            }
            if (page == "accounts" && accounts.isNotEmpty()) {
                Action({ navigate("restart") }, Modifier.fillMaxWidth(), mark = Mark.TRASH, destructive = true) {
                    Text("Reset tracking", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun openingDate(rows: List<Balance>) = rows.firstOrNull()?.let {
    Instant.ofEpochMilli(it.account.openingAt).atZone(india).toLocalDate()
} ?: today()

@Composable
fun Heading(text: String) {
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold, color = ink)
    }
}

@Composable
fun Amount(label: String, value: String, modifier: Modifier = Modifier, change: (String) -> Unit) {
    val invalid = value.isNotEmpty() && paise(value) == null
    SoftField(
        value, change, modifier.fillMaxWidth(), label = { Text(label) }, prefix = { Text("₹ ") },
        isError = invalid,
        supportingText = if (invalid) ({ Text("Use a positive amount or zero, with up to two decimals.") }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

@Composable
private fun OpeningForm(rows: List<Balance>, saving: Boolean, restart: Boolean = false, save: (Long, Long, LocalDate) -> Unit) {
    fun initial(id: Wallet) = rows.find { it.account.id == id }?.let { rupees(it.account.openingBalancePaise) }.orEmpty()
    var bank by rememberSaveable { mutableStateOf(initial(Wallet.BANK)) }
    var cash by rememberSaveable { mutableStateOf(initial(Wallet.CASH)) }
    var date by rememberSaveable { mutableStateOf(openingDate(rows)) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (restart) Text("This permanently deletes all transactions and transfers. Your categories stay saved.",
        color = MaterialTheme.colorScheme.error)
    Text("Enter what you had at the start of the selected day, before any transactions. Both accounts use the same date.")
    GlassButton({ choosing = true }, Modifier.fillMaxWidth()) {
        Glyph(Mark.DATE, actionColor, 19.dp)
        Spacer(Modifier.width(10.dp))
        Text("Start date", Modifier.weight(1f))
        Text(date.format(dateFormat))
    }
    if (choosing) CalendarPrompt(date, LocalDate.of(1900, 1, 1), { choosing = false }) { date = it }
    Amount("Indian Bank", bank) { bank = it }
    Amount("Cash in hand", cash) { cash = it }
    val b = paise(bank)
    val c = paise(cash)
    PrimaryButton({
        if (restart) confirm = true else save(requireNotNull(b), requireNotNull(c), date)
    }, Modifier.fillMaxWidth(), enabled = !saving && b != null && c != null) {
        Glyph(if (restart) Mark.TRASH else Mark.CHECK, LocalContentColor.current, 19.dp)
        Spacer(Modifier.width(8.dp))
        Text(if (restart) "Review reset" else "Save opening balances")
    }
    if (confirm && b != null && c != null) Prompt(
        onDismissRequest = { confirm = false },
        title = { Text("Delete all transactions?") },
        text = { Text("Start on ${date.format(dateFormat)} with ${money(b)} in Indian Bank and ${money(c)} in cash. This cannot be undone.") },
        confirmButton = { HoldToConfirm("reset") { confirm = false; save(b, c, date) } },
        dismissButton = { CancelAction({ confirm = false }) }
    )
}

@Composable
private fun TransferForm(rows: List<Balance>, saving: Boolean, save: (Wallet, Wallet, Long) -> Unit) {
    var from by rememberSaveable { mutableStateOf(Wallet.BANK) }
    val to = if (from == Wallet.BANK) Wallet.CASH else Wallet.BANK
    var amount by rememberSaveable { mutableStateOf("") }
    Text("Record a withdrawal or deposit you already made. This only updates your tracker.")
    GlassPanel(Modifier.fillMaxWidth(), shape = controlPanelShape) {
        Column(Modifier.padding(panelInset), verticalArrangement = Arrangement.spacedBy(sectionGap)) {
            listOf("From" to from, "To" to to).forEach { (label, wallet) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.width(48.dp), color = muted)
                    Text(wallet.label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(money(rows.first { it.account.id == wallet }.current))
                }
            }
            Action({ from = to }, Modifier.fillMaxWidth(), mark = Mark.MOVE) { Text("Swap accounts") }
        }
    }
    Amount("Amount", amount) { amount = it }
    val value = paise(amount)
    PrimaryButton({ save(from, to, requireNotNull(value)) }, Modifier.fillMaxWidth(),
        enabled = !saving && value != null && value > 0) { Text("Record transfer") }
}

@Composable
private fun SettingsRow(title: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().touch(action = action).padding(panelInset),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Glyph(Mark.NEXT, muted, 16.dp)
    }
}
