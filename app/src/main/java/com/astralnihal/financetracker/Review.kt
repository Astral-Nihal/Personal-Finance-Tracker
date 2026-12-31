package com.astralnihal.financetracker

import android.Manifest.permission.READ_SMS
import android.Manifest.permission.RECEIVE_SMS
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun SmsResult.Reason.explanation() = when (this) {
    SmsResult.Reason.FORMAT -> "Unrecognised format. Check the original SMS before entering details."
    SmsResult.Reason.DATE -> "Check the transaction date. The arrival date is shown."
    SmsResult.Reason.AMOUNT -> "Enter the amount from your bank statement."
    SmsResult.Reason.REFERENCE -> "Missing or invalid RRN. Check History for duplicates."
    SmsResult.Reason.BALANCE -> "The available balance could not be verified."
}

// No settings row is a valid result for a new account. Only a missing emission is loading.
private data class ImportSettings(val value: SmsSettings?)

// History contains just the source leg for each transfer.
fun SmsDraft.expectedBalance(bank: Account, history: List<Entry>) =
    reviewBalances(bank, history.sortedByDescending { it.timestamp }, listOf(this))[token]

@Composable
fun ReviewScreen(ledger: Ledger, bank: Account, pending: List<SmsDraft>,
                 history: List<Entry>, review: (String) -> Unit) {
    // Keep Compose from hashing the full ledger for a composition key.
    val request = remember(bank, history, pending) { Any() }
    val expectedByToken = key(request) {
        produceState<Map<String, java.math.BigInteger>>(emptyMap()) {
            if (pending.isNotEmpty()) value = withContext(Dispatchers.Default) {
                reviewBalances(bank, history, pending)
            }
        }
    }
    val settings by remember(ledger) { ledger.settings().map(::ImportSettings) }.collectAsStateWithLifecycle(null)
    LoadingHandoff(settings == null, Skeleton.Review, hasPayments = pending.isNotEmpty())
    val loaded = settings ?: return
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(),
        verticalArrangement = Arrangement.spacedBy(sectionGap)) {
        item { Heading("Review") }
        item { ImportControls(ledger, loaded.value, bank.openingAt, scanning, scanStatus, ::scan) }
        item {
            Text("Pending payments · ${pending.size}", style = MaterialTheme.typography.titleLarge)
            Text(if (pending.isEmpty()) "No payments waiting for review."
                else "Review oldest first. Only confirmed payments affect your balance.")
        }
        items(pending, key = { it.token }) { draft ->
            GlassPanel(shape = controlPanelShape) {
                Column(Modifier.fillMaxWidth().padding(panelInset), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val received = draft.type == Kind.INCOME
                    Text(if (received) "Received from" else "Sent to", color = ink)
                    Text(draft.payee ?: "Unknown party", style = MaterialTheme.typography.titleMedium)
                    Text(draft.amount?.let { (if (received) "+" else "−") + money(it) } ?: "Check amount",
                        color = if (draft.amount == null) ink else if (received) incomeText else expenseText,
                        style = MaterialTheme.typography.headlineSmall)
                    val date = Instant.ofEpochMilli(draft.timestamp).atZone(india)
                    Text(date.format(DateTimeFormatter.ofPattern("d MMM yyyy · h:mm a", Locale.ENGLISH)))
                    draft.ref?.let { Text("RRN $it") }
                    draft.reason?.let { Text(it.explanation(), color = MaterialTheme.colorScheme.error) }
                    if (draft.balance != null) {
                        Text("SMS balance  ${money(draft.balance)}")
                        val expected = expectedByToken.value[draft.token]
                        if (expected != null && expected != draft.balance.toBigInteger()) {
                            Text("Balance mismatch. Confirmed entries plus this payment give ${money(expected)}. Check earlier payments.",
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
                        PrimaryButton({ review(draft.token) }, Modifier.weight(1f)) { Text("Review payment") }
                        Action({ discard = draft }, Modifier.heightIn(min = 54.dp), mark = Mark.CLOSE) { Text("Dismiss") }
                    }
                }
            }
        }
    }
    discard?.let { draft ->
        Prompt(onDismissRequest = { discard = null }, title = { Text("Dismiss this payment?") },
            text = { Text("Your balance stays the same. Scanning again will skip this message.") },
            confirmButton = { Action({
                discard = null
                scope.launch { ledger.dismiss(draft.token) }
            }, destructive = true) { Text("Dismiss payment") } },
            dismissButton = { CancelAction({ discard = null }) })
    }
}

@Composable
private fun ImportControls(ledger: Ledger, settings: SmsSettings?, opening: Long,
                           scanning: Boolean, scanStatus: String, scan: (SmsSettings) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var suffix by rememberSaveable(settings?.suffix) { mutableStateOf(settings?.suffix.orEmpty()) }
    var permission by remember(context) {
        mutableStateOf(context.checkSelfPermission(RECEIVE_SMS) == PERMISSION_GRANTED)
    }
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
    GlassPanel(shape = controlPanelShape) {
        Column(Modifier.fillMaxWidth().padding(panelInset), verticalArrangement = Arrangement.spacedBy(sectionGap)) {
            Text("Indian Bank SMS", style = MaterialTheme.typography.titleLarge, color = ink)
            if (active) {
                Text("New messages · On for account ending ${settings.suffix}")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
                    GlassButton({ ask = true }, Modifier.weight(1f), enabled = !busy && !scanning) { Text("Scan inbox") }
                    Action({ runTask {
                        ledger.saveSettings(settings.copy(enabled = false))
                        "Imports paused. Pending items are still available."
                    } }, Modifier.weight(1f), enabled = !busy && !scanning) { Text("Turn off") }
                }
            } else {
                Text("Import matching payments for review on this phone. Only payment details are saved. Past messages require a separate scan.")
                SoftField(suffix, { if (it.matches(Regex("[0-9]{0,4}"))) suffix = it },
                    Modifier.fillMaxWidth(), label = { Text("Last four account digits") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                PrimaryButton({ enable.launch(RECEIVE_SMS) }, Modifier.fillMaxWidth(), enabled = suffix.length == 4 && !busy) { Text("Enable SMS import") }
            }
            if (busy || scanning) ActivityStrip(Modifier.fillMaxWidth())
            if (active && scanStatus.isNotBlank()) Text(scanStatus, color = ink)
            if (feedback.isNotBlank()) Text(feedback, color = ink)
        }
    }
    if (ask) {
        val date = Instant.ofEpochMilli(opening).atZone(india).format(dateFormat)
        Prompt(onDismissRequest = { ask = false }, title = { Text("Scan past bank messages?") },
            text = { Text("Android grants access to the SMS inbox. This scan requests Indian Bank messages from $date onward. Stay on this tab until it finishes. Check for payments already recorded manually.") },
            confirmButton = { Action({ ask = false; read.launch(READ_SMS) }) { Text("Scan messages") } },
            dismissButton = { CancelAction({ ask = false }) })
    }
}
