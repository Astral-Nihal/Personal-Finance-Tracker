package com.astralnihal.financetracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditor(ledger: Ledger, original: Entry?, categories: List<Category>, opening: Long,
                      draft: SmsDraft? = null, close: () -> Unit) {
    val transfer = original?.transferKey != null
    val focus = remember { FocusRequester() }
    val sms = draft != null || original?.source == Source.SMS
    var amount by rememberSaveable { mutableStateOf((original?.amountPaise ?: draft?.amount)?.let(::rupees).orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(original?.type ?: draft?.type ?: Kind.EXPENSE) }
    var account by rememberSaveable { mutableStateOf(original?.accountId ?: if (sms) Wallet.BANK else Wallet.CASH) }
    var category by rememberSaveable { mutableStateOf(original?.categoryId) }
    var payee by rememberSaveable { mutableStateOf((original?.payee ?: draft?.payee).orEmpty()) }
    var note by rememberSaveable { mutableStateOf(original?.note.orEmpty()) }
    val initialTime = (original?.timestamp ?: draft?.timestamp)?.let { Instant.ofEpochMilli(it).atZone(india) }
    var date by rememberSaveable { mutableStateOf(initialTime?.toLocalDate() ?: today()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                busy = false
                error = true
            }
        }
    }
    BackHandler { if (!busy) close() }
    val value = paise(amount)
    val firstDay = Instant.ofEpochMilli(opening).atZone(india).toLocalDate()
    val valid = value != null && value > 0 && category != null && date in firstDay..today()
    Scaffold(containerColor = androidx.compose.ui.graphics.Color(0xFFF4F7F5)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (draft != null) "Review payment" else if (transfer) "Edit transfer" else if (original == null) "Add transaction" else "Edit transaction",
                    style = MaterialTheme.typography.titleLarge, color = green)
                TextButton(close, enabled = !busy) { Text("Cancel") }
            }
            Amount("Amount", amount, Modifier.focusRequester(focus)) { amount = it }
            if (original == null && draft == null) LaunchedEffect(Unit) { focus.requestFocus() }
            if (sms) Text("Indian Bank SMS · RRN ${draft?.ref ?: original?.upiRef ?: "unavailable"}")
            draft?.reason?.let { Text(it.explanation(), color = MaterialTheme.colorScheme.error) }
            if (!transfer) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(Kind.EXPENSE, Kind.INCOME).forEach { type ->
                        FilterChip(kind == type, { if (kind != type) { kind = type; category = null } },
                            { Text(if (type == Kind.EXPENSE) "Expense" else "Income") })
                    }
                }
            }
            if (!sms) Text(if (transfer) "Transfer from" else "Account", style = MaterialTheme.typography.labelLarge)
            if (!sms) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Wallet.entries.forEach { wallet ->
                    FilterChip(account == wallet, { account = wallet }, { Text(wallet.label) })
                }
            }
            if (transfer) Text("To ${account.other().label} · Both balances will update.")
            else {
                val options = categories.filter { it.type == kind && !it.excludeFromTotals }
                MenuChoice(options.find { it.id == category }?.name ?: "Choose category",
                    options, { it.name }) { category = it.id }
            }
            OutlinedButton({ picking = true }) { Text("Date   ·   ${date.format(dateFormat)}") }
            if (!transfer) {
                OutlinedTextField(payee, { payee = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (kind == Kind.EXPENSE) "Paid to (optional)" else "Received from (optional)") })
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("Note (optional)") })
            }
            if (error) Text("Could not save this change. Check the amount and date.", color = MaterialTheme.colorScheme.error)
            Button({
                val time = initialTime?.toLocalTime() ?: LocalTime.now(india)
                val timestamp = date.atTime(time).atZone(india).toInstant().toEpochMilli()
                val entry = Entry(id = original?.id ?: 0, accountId = account, type = kind,
                    amountPaise = requireNotNull(value), categoryId = category, timestamp = timestamp,
                    payee = payee.trim().ifBlank { null }, note = note.trim().ifBlank { null },
                    source = if (sms) Source.SMS else Source.MANUAL, upiRef = draft?.ref ?: original?.upiRef,
                    transferKey = original?.transferKey)
                submit {
                    when {
                        draft != null -> ledger.confirm(draft.token, entry)
                        original == null -> ledger.record(entry)
                        else -> ledger.edit(entry)
                    }
                }
            }, Modifier.fillMaxWidth(), enabled = valid && !busy) {
                Text(if (draft != null) "Confirm payment" else if (original == null) "Save transaction" else "Save changes")
            }
            if (original != null) TextButton({ confirm = true }, enabled = !busy) {
                Text(if (transfer) "Delete transfer" else "Delete transaction", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (picking) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() in firstDay..today()
            }
        )
        DatePickerDialog(onDismissRequest = { picking = false }, confirmButton = {
            TextButton({
                date = Instant.ofEpochMilli(requireNotNull(picker.selectedDateMillis)).atZone(ZoneOffset.UTC).toLocalDate()
                picking = false
            }, enabled = picker.selectedDateMillis != null) { Text("Set date") }
        }, dismissButton = { TextButton({ picking = false }) { Text("Cancel") } }) { DatePicker(picker) }
    }
    if (confirm && original != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(if (transfer) "Delete both sides of this transfer?" else "Delete this transaction?") },
        text = { Text("${money(original.amountPaise)} · ${original.day().format(dateFormat)}. This cannot be undone.") },
        confirmButton = { TextButton({ confirm = false; submit { ledger.remove(original.id) } }) {
            Text("Delete", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } }
    )
}
