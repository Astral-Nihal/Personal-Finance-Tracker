package com.astralnihal.financetracker

import android.Manifest.permission.READ_SMS
import android.Manifest.permission.RECEIVE_SMS
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

fun SmsResult.Reason.explanation() = when (this) {
    SmsResult.Reason.FORMAT -> "Unrecognised format. Check the original SMS before entering details."
    SmsResult.Reason.DATE -> "Check the transaction date. The arrival date is shown."
    SmsResult.Reason.AMOUNT -> "Enter the amount from your bank statement."
    SmsResult.Reason.REFERENCE -> "Missing or invalid RRN. Check History for duplicates."
    SmsResult.Reason.BALANCE -> "The available balance could not be verified."
}

// History contains just the source leg for each transfer.
fun SmsDraft.expectedBalance(bank: Account, history: List<Entry>): java.math.BigInteger? {
    if (amount == null) return null
    var total = bank.openingBalancePaise.toBigInteger()
    for (e in history) {
        if (e.timestamp !in bank.openingAt..timestamp || e.needsReview) continue
        if (e.accountId == Wallet.BANK) {
            total += if (e.type == Kind.INCOME) e.amountPaise.toBigInteger() else -e.amountPaise.toBigInteger()
        } else if (e.transferKey != null) total += e.amountPaise.toBigInteger()
    }
    return total + if (type == Kind.INCOME) amount.toBigInteger() else -amount.toBigInteger()
}

@Composable
fun ReviewScreen(ledger: Ledger, bank: Account, pending: List<SmsDraft>,
                 history: List<Entry>, categories: List<Category>) {
    val settings by remember(ledger) { ledger.settings() }.collectAsStateWithLifecycle(null)
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf<SmsDraft?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var scanStatus by remember { mutableStateOf("") }
    // Keep the scan alive when LazyColumn recycles the controls above the payments.
    fun scan(config: SmsSettings) {
        if (scanning) return
        scanning = true
        scanStatus = ""
        scope.launch {
            try {
                val count = scanBankInbox(context, ledger, config, bank.openingAt)
                scanStatus = "Scan complete. Added $count to Review."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                scanStatus = "Scan interrupted. Check SMS permissions and retry."
            } finally {
                scanning = false
            }
        }
    }
    val item = pending.find { it.token == selected }
    if (item != null) {
        TransactionEditor(ledger, null, categories, bank.openingAt, item) { selected = null }
        return
    }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Heading("Review") }
        item { ImportControls(ledger, settings, bank.openingAt, scanning, scanStatus, ::scan) }
        item {
            Text("Pending payments · ${pending.size}", style = MaterialTheme.typography.titleLarge)
            Text(if (pending.isEmpty()) "No payments waiting for review."
                else "Review oldest first. Only confirmed payments affect your balance.")
        }
        items(pending, key = { it.token }) { draft ->
            Surface(shape = RoundedCornerShape(20.dp), color = Color.White) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val received = draft.type == Kind.INCOME
                    Text(if (received) "Received from" else "Sent to", color = green)
                    Text(draft.payee ?: "Unknown party", style = MaterialTheme.typography.titleMedium)
                    Text(draft.amount?.let { money(it) } ?: "Check amount", style = MaterialTheme.typography.headlineSmall)
                    val date = Instant.ofEpochMilli(draft.timestamp).atZone(india)
                    Text(date.format(DateTimeFormatter.ofPattern("d MMM yyyy · h:mm a", Locale.ENGLISH)))
                    draft.ref?.let { Text("RRN $it") }
                    draft.reason?.let { Text(it.explanation(), color = MaterialTheme.colorScheme.error) }
                    if (draft.balance != null) {
                        Text("SMS balance  ${money(draft.balance)}")
                        val expected = remember(history, bank, draft) { draft.expectedBalance(bank, history) }
                        if (expected != null && expected != draft.balance.toBigInteger()) {
                            Text("Balance mismatch. Confirmed entries plus this payment give ${money(expected)}. Check earlier payments.",
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ selected = draft.token }) { Text("Review payment") }
                        TextButton({ discard = draft }) { Text("Dismiss") }
                    }
                }
            }
        }
    }
    discard?.let { draft ->
        AlertDialog(onDismissRequest = { discard = null }, title = { Text("Dismiss this payment?") },
            text = { Text("Your balance stays the same. Scanning again will skip this message.") },
            confirmButton = { TextButton({
                discard = null
                scope.launch { ledger.dismiss(draft.token) }
            }) { Text("Dismiss payment") } },
            dismissButton = { TextButton({ discard = null }) { Text("Cancel") } })
    }
}

@Composable
private fun ImportControls(ledger: Ledger, settings: SmsSettings?, opening: Long,
                           scanning: Boolean, scanStatus: String, scan: (SmsSettings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var suffix by rememberSaveable(settings?.suffix) { mutableStateOf(settings?.suffix.orEmpty()) }
    var permission by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        permission = context.checkSelfPermission(RECEIVE_SMS) == PERMISSION_GRANTED
        onPauseOrDispose {}
    }
    var feedback by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val active = settings?.enabled == true && permission
    fun runTask(task: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                feedback = task()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                feedback = "Could not finish. Check SMS permissions and retry."
            } finally {
                busy = false
            }
        }
    }
    val enable = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        permission = allowed
        if (allowed && suffix.length == 4) runTask {
            ledger.saveSettings(SmsSettings(suffix, true))
            "Listening for new Indian Bank payments."
        } else feedback = "SMS access is off. Check Finance Tracker permissions in Android settings."
    }
    val read = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        if (allowed && settings != null) {
            feedback = ""
            scan(settings)
        } else feedback = "Inbox scan skipped."
    }
    Surface(color = Color.White, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Indian Bank SMS", style = MaterialTheme.typography.titleLarge, color = green)
            if (active && settings != null) {
                Text("New messages · On for account ending ${settings.suffix}")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ ask = true }, enabled = !busy && !scanning) { Text("Scan inbox") }
                    TextButton({ runTask {
                        ledger.saveSettings(settings.copy(enabled = false))
                        "Imports paused. Pending items are still available."
                    } }, enabled = !busy && !scanning) { Text("Turn off") }
                }
            } else {
                Text("Import matching payments for review on this phone. Only payment details are saved. Past messages require a separate scan.")
                OutlinedTextField(suffix, { if (it.matches(Regex("[0-9]{0,4}"))) suffix = it },
                    Modifier.fillMaxWidth(), singleLine = true, label = { Text("Last four account digits") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Button({ enable.launch(RECEIVE_SMS) }, enabled = suffix.length == 4 && !busy) { Text("Enable SMS import") }
            }
            if (busy || scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (active && scanStatus.isNotBlank()) Text(scanStatus, color = green)
            if (feedback.isNotBlank()) Text(feedback, color = green)
        }
    }
    if (ask) {
        val date = Instant.ofEpochMilli(opening).atZone(india).format(dateFormat)
        AlertDialog(onDismissRequest = { ask = false }, title = { Text("Scan past bank messages?") },
            text = { Text("Android grants access to the SMS inbox. This scan requests Indian Bank messages from $date onward. Stay on this tab until it finishes. Check for payments already recorded manually.") },
            confirmButton = { TextButton({ ask = false; read.launch(READ_SMS) }) { Text("Scan messages") } },
            dismissButton = { TextButton({ ask = false }) { Text("Cancel") } })
    }
}
