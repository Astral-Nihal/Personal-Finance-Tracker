package com.astralnihal.financetracker

import androidx.compose.animation.animateContentSize
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun TransactionEditor(ledger: Ledger, original: Entry?, categories: List<Category>, opening: Long,
                      draft: SmsDraft? = null, onSuccess: (String) -> Unit = {}, close: () -> Unit) {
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
    fun submit(message: String = if (draft != null) "Payment confirmed" else "Saved", action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
                onSuccess(message)
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                busy = false
                error = true
            }
        }
    }
    val value = paise(amount)
    val firstDay = Instant.ofEpochMilli(opening).atZone(india).toLocalDate()
    val valid = value != null && value > 0 && category != null && date in firstDay..today()
    val motion = LocalMotion.current
    EditorFrame(original != null, busy, close) {
            FormHeader(when {
                draft != null -> "Review payment"
                transfer -> "Edit transfer"
                original == null -> "Add transaction"
                else -> "Edit transaction"
            }) { CancelAction(close, enabled = !busy) }
            val large = MaterialTheme.typography.headlineLarge.copy(
                fontSize = if (amount.length > 10) 30.sp else 43.sp, lineHeight = 50.sp,
                color = ink, fontWeight = FontWeight.Medium)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                Text("₹", style = large, color = muted)
                BasicTextField(value = amount, onValueChange = { amount = it },
                    modifier = Modifier.focusRequester(focus).width(IntrinsicSize.Min)
                        .semantics { contentDescription = "Amount" },
                    singleLine = true, textStyle = large, cursorBrush = SolidColor(actionColor),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    decorationBox = { field ->
                        Box {
                            if (amount.isEmpty()) Text("0.00", style = large, color = muted)
                            field()
                        }
                    })
            }
            if (amount.isNotBlank() && (value == null || value <= 0))
                Text("Enter a positive amount with up to two decimal places.", color = MaterialTheme.colorScheme.error)
            if (original == null && draft == null) LaunchedEffect(Unit) {
                if (motion) kotlinx.coroutines.delay(140)
                focus.requestFocus()
            }
            if (sms) Text("Indian Bank SMS · RRN ${draft?.ref ?: original?.upiRef ?: "unavailable"}")
            draft?.reason?.let { Text(it.explanation(), color = MaterialTheme.colorScheme.error) }
            if (!transfer) {
                val kinds = listOf(Kind.EXPENSE, Kind.INCOME)
                SliderTabs(listOf("Expense", "Income"), kinds.indexOf(kind), {
                    if (kind != kinds[it]) { kind = kinds[it]; category = null }
                })
            }
            if (!sms) {
                Text(if (transfer) "Transfer from" else "Account", style = MaterialTheme.typography.labelLarge, color = muted)
                SliderTabs(Wallet.entries.map { it.label }, account.ordinal, { account = Wallet.entries[it] })
            }
            if (transfer) Text("To ${account.other().label} · Both balances will update.")
            GlassPanel(Modifier.fillMaxWidth(), tint = ink.copy(alpha = .05f)) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (!transfer) {
                        val options = categories.filter { it.type == kind && !it.excludeFromTotals }
                        var choosing by remember { mutableStateOf(false) }
                        Column(if (motion) Modifier.animateContentSize(Motion.expand()) else Modifier) {
                            BackHandler(choosing) { choosing = false }
                            Row(Modifier.fillMaxWidth().touch { choosing = !choosing }.heightIn(min = 54.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("Category", Modifier.weight(1f))
                                Text(options.find { it.id == category }?.name ?: "Choose category", color = muted)
                                Spacer(Modifier.width(8.dp))
                                MorphGlyph(if (choosing) Mark.UP else Mark.DOWN, muted)
                            }
                            if (choosing) Column {
                                options.forEach { choice ->
                                    Option({ Text(choice.name) }, { category = choice.id; choosing = false })
                                }
                            }
                        }
                        Hairline()
                    }
                    Row(Modifier.fillMaxWidth().touch { picking = true }.heightIn(min = 54.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("Date", Modifier.weight(1f))
                        Text(date.format(dateFormat), color = muted)
                        Spacer(Modifier.width(8.dp))
                        Glyph(Mark.NEXT, muted, 18.dp)
                    }
                    if (!transfer) {
                        DetailField(if (kind == Kind.EXPENSE) "Paid to" else "Received from", payee) { payee = it }
                        DetailField("Note", note, single = false) { note = it }
                    }
                }
            }
            if (error) Text("Could not save this change. Check the amount and date.", color = MaterialTheme.colorScheme.error)
            PrimaryButton({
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
                Glyph(Mark.CHECK, LocalContentColor.current, 19.dp)
                Spacer(Modifier.width(8.dp))
                Text(if (draft != null) "Confirm payment" else if (original == null) "Save transaction" else "Save changes")
            }
            if (busy) ActivityStrip(Modifier.fillMaxWidth())
            if (original != null) Action({ confirm = true }, Modifier.fillMaxWidth(), enabled = !busy, mark = Mark.TRASH, destructive = true) {
                Text(if (transfer) "Delete transfer" else "Delete transaction", color = MaterialTheme.colorScheme.error)
            }
    }
    if (picking) CalendarPrompt(date, firstDay, { picking = false }) { date = it }
    if (confirm && original != null) Prompt(
        onDismissRequest = { confirm = false },
        title = { Text(if (transfer) "Delete both sides of this transfer?" else "Delete this transaction?") },
        text = { Text("${money(original.amountPaise)} · ${original.day().format(dateFormat)}. This cannot be undone.") },
        confirmButton = { Action({ confirm = false; submit("Deleted") { ledger.remove(original.id) } }, mark = Mark.TRASH, destructive = true) {
            Text("Delete", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { CancelAction({ confirm = false }) }
    )
}

@Composable
private fun EditorFrame(popup: Boolean, busy: Boolean, close: () -> Unit, form: @Composable ColumnScope.() -> Unit) {
    val motion = LocalMotion.current
    val spacing = Arrangement.spacedBy(sectionGap)
    if (popup) {
        Dialog(onDismissRequest = { if (!busy) close() },
            properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val back = rememberBackPreview(true, busy, close)
            val scale = remember(motion) { Animatable(if (motion) .94f else 1f) }
            LaunchedEffect(scale) { if (motion) scale.animateTo(1f, Motion.settle) }
            val maxHeight = LocalConfiguration.current.screenHeightDp.dp * .86f
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(.93f).heightIn(max = maxHeight)
                .backTransform(back).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                .clip(modalShape).background(MaterialTheme.colorScheme.surface)
                .verticalScroll(rememberScrollState()).padding(pageInset),
                verticalArrangement = spacing, content = form)
        }
        return
    }

    val scope = rememberCoroutineScope()
    val back = rememberBackPreview(true, busy, close)
    val threshold = with(LocalDensity.current) { 110.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Keep the hit target fixed while translating the sheet underneath the finger.
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer {
                translationY = drag + size.height * .36f * back.progress
                scaleX = 1f - back.progress * .05f
            }
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(topStart = fieldRadius + panelInset, topEnd = fieldRadius + panelInset))
            .imePadding()) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp).size(40.dp, 5.dp)
                .background(ink.copy(alpha = .21f), CircleShape))
            Column(Modifier.fillMaxSize().rubberBand().padding(top = 42.dp).verticalScroll(rememberScrollState())
                .navigationBarsPadding().padding(horizontal = pageInset).padding(bottom = pageInset),
            verticalArrangement = spacing, content = form)
        }
        fun settle() {
            if (motion) settling = scope.launch {
                animate(drag, 0f, animationSpec = spring(.92f, 560f)) { y, _ -> drag = y.coerceAtLeast(0f) }
            } else drag = 0f
        }
        Box(Modifier.fillMaxWidth().height(42.dp).semantics { contentDescription = "Drag down to dismiss" }
            .pointerInput(busy, threshold, motion) {
                if (!busy) detectVerticalDragGestures(
                    onDragStart = { settling?.cancel() },
                    onDragCancel = { settle() },
                    onDragEnd = {
                        if (drag > threshold) close() else settle()
                    }
                ) { change, dy ->
                    change.consume()
                    drag = (drag + dy).coerceAtLeast(0f)
                }
            })
    }
}

@Composable
private fun DetailField(label: String, value: String, single: Boolean = true, change: (String) -> Unit) {
    Hairline()
    Row(Modifier.heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Spacer(Modifier.width(14.dp))
        BasicTextField(value, change, Modifier.weight(1f).semantics { contentDescription = label },
            singleLine = single, textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink,
                textAlign = androidx.compose.ui.text.style.TextAlign.End),
            cursorBrush = SolidColor(actionColor), decorationBox = { field ->
                Box(Modifier.fillMaxWidth().padding(end = 26.dp).padding(vertical = 14.dp), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) Text("Optional", color = muted)
                    field()
                }
            })
    }
}
