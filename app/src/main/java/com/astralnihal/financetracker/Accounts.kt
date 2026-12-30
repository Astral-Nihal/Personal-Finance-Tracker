package com.astralnihal.financetracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
val green = Color(0xFF064F42)

fun money(value: Long) = money(value.toBigInteger())

fun money(value: java.math.BigInteger): String {
    val (whole, fraction) = value.abs().toBigDecimal(2).toPlainString().split('.')
    val prefix = whole.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
    val grouped = if (prefix.isEmpty()) whole else "$prefix,${whole.takeLast(3)}"
    return (if (value.signum() < 0) "−₹" else "₹") + "$grouped.$fraction"
}

@Composable
fun Accounts(ledger: Ledger, smsTest: @Composable () -> Unit) {
    val rows by remember(ledger) { ledger.balances() }.collectAsStateWithLifecycle(null)
    val accounts = rows ?: return
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    var page by rememberSaveable { mutableStateOf("accounts") }
    var saving by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    fun navigate(target: String) {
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
    BackHandler(page != "accounts") { if (!saving) navigate("accounts") }
    if (page == "files") {
        DataFiles(ledger, accounts.firstOrNull()?.account?.openingAt) { navigate("accounts") }
        return
    }
    if (page == "sms") {
        Column(Modifier.safeDrawingPadding()) {
            TextButton({ navigate("accounts") }) { Text("‹  Back to accounts") }
            smsTest()
        }
        return
    }
    Scaffold(containerColor = Color(0xFFF5F8F5), snackbarHost = { SnackbarHost(messages) }) { inset ->
        Column(
            Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).imePadding().verticalScroll(key(page) { rememberScrollState() })
                .padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("FINANCE TRACKER", Modifier.weight(1f), color = green,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                if (page != "accounts") TextButton({ navigate("accounts") }, enabled = !saving) { Text("Cancel") }
            }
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
                    accounts.forEach { row ->
                        val bank = row.account.id == Wallet.BANK
                        Surface(
                            Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
                            color = if (bank) green else Color(0xFFDDEDE3),
                            contentColor = if (bank) Color.White else green
                        ) {
                            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(row.account.id.label, fontWeight = FontWeight.Medium)
                                Text(money(row.current), style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold)
                                Text("Opening balance   ${money(row.account.openingBalancePaise)}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    Text("Tracking since ${openingDate(accounts).format(dateFormat)}", color = green)
                    Button({ navigate("transfer") }, Modifier.fillMaxWidth()) { Text("Transfer money") }
                    OutlinedButton({ navigate("edit") }, Modifier.fillMaxWidth()) { Text("Edit opening balances") }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (page == "accounts") {
                OutlinedButton({ navigate("files") }, Modifier.fillMaxWidth()) {
                    Text(if (accounts.isEmpty()) "Restore from backup" else "Export and backup")
                }
                TextButton({ navigate("sms") }) { Text("Test SMS reception") }
            }
            if (page == "accounts" && accounts.isNotEmpty()) {
                TextButton({ navigate("restart") }) {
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
    Text(text, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = green)
}

@Composable
fun Amount(label: String, value: String, modifier: Modifier = Modifier, change: (String) -> Unit) {
    val invalid = value.isNotEmpty() && paise(value) == null
    OutlinedTextField(
        value, change, modifier.fillMaxWidth(), label = { Text(label) }, prefix = { Text("₹ ") },
        singleLine = true, isError = invalid, shape = RoundedCornerShape(14.dp),
        supportingText = if (invalid) ({ Text("Use a positive amount or zero, with up to two decimals.") }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpeningForm(rows: List<Balance>, saving: Boolean, restart: Boolean = false, save: (Long, Long, LocalDate) -> Unit) {
    fun initial(id: Wallet) = rows.find { it.account.id == id }?.let { rupees(it.account.openingBalancePaise) }.orEmpty()
    var bank by rememberSaveable { mutableStateOf(initial(Wallet.BANK)) }
    var cash by rememberSaveable { mutableStateOf(initial(Wallet.CASH)) }
    var date by rememberSaveable { mutableStateOf(openingDate(rows)) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    Heading(if (restart) "Reset tracking" else "Opening balances")
    if (restart) Text("This permanently deletes all transactions and transfers. Your categories stay saved.",
        color = MaterialTheme.colorScheme.error)
    Text("Enter what you had at the start of the selected day, before any transactions. Both accounts use the same date.")
    OutlinedButton({ choosing = true }, Modifier.fillMaxWidth()) { Text("Start date   ·   ${date.format(dateFormat)}") }
    if (choosing) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        val chosen = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
        DatePickerDialog(onDismissRequest = { choosing = false }, confirmButton = {
            TextButton({ date = requireNotNull(chosen); choosing = false }, enabled = chosen != null && chosen <= today()) { Text("Set date") }
        }, dismissButton = { TextButton({ choosing = false }) { Text("Cancel") } }) {
            DatePicker(picker)
        }
    }
    Amount("Indian Bank", bank) { bank = it }
    Amount("Cash in hand", cash) { cash = it }
    val b = paise(bank)
    val c = paise(cash)
    Button({
        if (restart) confirm = true else save(requireNotNull(b), requireNotNull(c), date)
    }, Modifier.fillMaxWidth(), enabled = !saving && b != null && c != null) {
        Text(if (restart) "Review reset" else "Save opening balances")
    }
    if (confirm && b != null && c != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete all transactions?") },
        text = { Text("Start on ${date.format(dateFormat)} with ${money(b)} in Indian Bank and ${money(c)} in cash. This cannot be undone.") },
        confirmButton = { TextButton({ confirm = false; save(b, c, date) }) {
            Text("Delete and reset", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } }
    )
}

@Composable
private fun TransferForm(rows: List<Balance>, saving: Boolean, save: (Wallet, Wallet, Long) -> Unit) {
    var from by rememberSaveable { mutableStateOf(Wallet.BANK) }
    val to = if (from == Wallet.BANK) Wallet.CASH else Wallet.BANK
    var amount by rememberSaveable { mutableStateOf("") }
    Heading("Transfer money")
    Text("Record a withdrawal or deposit you already made. This only updates your tracker.")
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Text("From   ${from.label}   ·   ${money(rows.first { it.account.id == from }.current)}")
            TextButton({ from = to }) { Text("⇅  Swap accounts") }
            Text("To        ${to.label}")
        }
    }
    Amount("Amount", amount) { amount = it }
    val value = paise(amount)
    Button({ save(from, to, requireNotNull(value)) }, Modifier.fillMaxWidth(),
        enabled = !saving && value != null && value > 0) { Text("Record transfer") }
}
