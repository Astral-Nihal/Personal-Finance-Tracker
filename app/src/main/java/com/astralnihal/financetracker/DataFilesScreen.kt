package com.astralnihal.financetracker

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.*

private data class Preview(val backup: Backup, val previous: LedgerData)

@Composable
fun DataFiles(ledger: Ledger, opening: Long?, back: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val last = YearMonth.from(today())
    val first = opening?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(india)) } ?: last
    var range by rememberSaveable { mutableStateOf(ExportRange.ALL) }
    var period by rememberSaveable { mutableStateOf(last) }
    var busy by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var create by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf<Uri?>(null) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var encrypted by remember { mutableStateOf<ByteArray?>(null) }
    val snackbar = remember { SnackbarHostState() }

    fun task(failure: String, work: suspend () -> String) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                message = work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: LedgerChanged) {
                message = "Data changed during preview. Nothing was replaced. Open the backup again."
            } catch (_: Exception) {
                message = failure
            } finally {
                busy = false
            }
            if (message.isNotBlank()) {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(message)
            }
        }
    }

    val csv = rememberLauncherForActivityResult(CreateDocument("text/csv")) { uri ->
        if (uri != null) task("CSV export failed. Check available storage and retry.") {
            val count = withContext(Dispatchers.IO) {
                val data = ledger.exportData()
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { data.writeCsv(it, range, period) }
            }
            "CSV saved · $count rows"
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        val bytes = encrypted
        encrypted = null
        if (uri != null) task("Backup could not be saved. Please create it again.") {
            withContext(Dispatchers.IO) {
                requireNotNull(bytes)
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                requireNotNull(resolver.openInputStream(uri)).use { stream ->
                    val buffer = ByteArray(8192)
                    var position = 0
                    while (true) {
                        val n = stream.read(buffer)
                        if (n == -1) break
                        check(position + n <= bytes.size)
                        for (i in 0 until n) check(buffer[i] == bytes[position++])
                    }
                    check(position == bytes.size)
                }
            }
            "Encrypted backup saved and verified."
        }
    }
    val open = rememberLauncherForActivityResult(OpenDocument()) { input = it }
    BackHandler { if (!busy) back() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { inset ->
        Column(Modifier.fillMaxSize().padding(inset).consumeWindowInsets(inset).verticalScroll(rememberScrollState())
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(back, enabled = !busy) { Text("‹  Back") }
            Heading(if (opening == null) "Restore backup" else "Export and backup")
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message, color = green)
            if (opening != null) {
                Text("CSV spreadsheet", style = MaterialTheme.typography.titleLarge)
                Text("Includes confirmed transactions and both sides of transfers. CSV files are unencrypted. Choose a private location on your phone.")
                Text("In Excel, import upi_ref as Text to keep leading zeros.",
                    style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportRange.entries.forEach { choice ->
                        FilterChip(range == choice, { range = choice }, enabled = !busy,
                            label = { Text(when (choice) {
                                ExportRange.MONTH -> "Month"
                                ExportRange.YEAR -> "Year"
                                ExportRange.ALL -> "All time"
                            }) })
                    }
                }
                if (range != ExportRange.ALL && !busy) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MenuChoice(period.year.toString(), (last.year downTo first.year).toList(), { it.toString() }) {
                            period = period.withYear(it).coerceIn(first, last)
                        }
                        if (range == ExportRange.MONTH) {
                            fun label(m: Month) = m.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                            MenuChoice(label(period.month), Month.entries.filter {
                                YearMonth.of(period.year, it) in first..last
                            }, ::label) { period = YearMonth.of(period.year, it) }
                        }
                    }
                }
                Button({
                    val suffix = when (range) {
                        ExportRange.ALL -> "all"
                        ExportRange.YEAR -> period.year.toString()
                        ExportRange.MONTH -> period.toString()
                    }
                    csv.launch("transactions-$suffix.csv")
                }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Export CSV") }
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                Text("Encrypted backup", style = MaterialTheme.typography.titleLarge)
                Text("Save balances, categories, entries, pending reviews, SMS settings and duplicate keys. Keep the password safe. It cannot be recovered.")
                Button({ create = true }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Create backup") }
            }
            Text("Choose a .pft file to preview it before replacing your data. CSV files cannot be restored.")
            OutlinedButton({ open.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), enabled = !busy) {
                Text("Choose backup")
            }
        }
    }
    val uri = input
    if (create || uri != null) PasswordPrompt(create, { create = false; input = null }) { password ->
        create = false
        input = null
        val error = if (uri == null) "Could not prepare backup. Check your data and the 16 MiB file limit."
            else "Check the password and file. Only valid .pft backups up to 16 MiB can be opened."
        task(error) {
            try {
                if (uri == null) {
                    encrypted = withContext(Dispatchers.Default) { BackupFile.encode(ledger.exportData(), password) }
                    save.launch("finance-${today()}.pft")
                } else {
                    preview = withContext(Dispatchers.IO) {
                        val backup = requireNotNull(resolver.openInputStream(uri)).use { BackupFile.decode(it, password) }
                        Preview(backup, ledger.exportData())
                    }
                }
                ""
            } finally { password.fill('\u0000') }
        }
    }
    preview?.let { candidate ->
        val data = candidate.backup.data
        val time = Instant.ofEpochMilli(candidate.backup.createdAt).atZone(india)
            .format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH))
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("Replace all tracker data?") },
            text = {
                Text("Backup from $time IST\n${data.entries.size} ledger entries · ${data.pending.size} pending reviews\nSMS import setting · ${if (data.settings?.enabled == true) "On" else "Off"}\n\nThis replaces your current balances, transactions, reviews and SMS settings. Changes since the backup will be lost. This cannot be undone.")
            },
            confirmButton = {
                TextButton({
                    preview = null
                    task("Restore failed. Your current records were preserved.") {
                        ledger.restore(data, candidate.previous)
                        "Backup restored. Check SMS permissions in Review."
                    }
                }) { Text("Replace data", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ preview = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PasswordPrompt(create: Boolean, dismiss: () -> Unit, submit: (CharArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val options = KeyboardOptions(keyboardType = KeyboardType.Password)
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (create) "Set backup password" else "Unlock backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (create) Text("Use a unique passphrase of at least 12 characters.")
                OutlinedTextField(password, { password = it }, label = { Text("Password") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = options)
                if (create) OutlinedTextField(repeat, { repeat = it }, label = { Text("Repeat password") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = options,
                    isError = repeat.isNotEmpty() && repeat != password)
            }
        }, confirmButton = {
            TextButton({ submit(password.toCharArray()) },
                enabled = password.isNotBlank() && (!create || (password.length >= 12 && password == repeat))) {
                Text(if (create) "Choose location" else "Preview")
            }
        }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}
