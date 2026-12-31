package com.astralnihal.financetracker

import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.clip
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)


@Composable
fun Tracker(ledger: Ledger, smsTest: @Composable () -> Unit) {
    val balances by remember(ledger) { ledger.balances() }.collectAsStateWithLifecycle(null)
    val entries by remember(ledger) { ledger.history() }.collectAsStateWithLifecycle(null)
    val pending by remember(ledger) { ledger.drafts() }.collectAsStateWithLifecycle(emptyList())
    val categories by remember(ledger) { ledger.categories() }.collectAsStateWithLifecycle(null)
    val ready = balances != null && entries != null && categories != null
    AnimatedVisibility(!ready, exit = if (LocalMotion.current) fadeOut(tween(160)) else ExitTransition.None) {
        LoadingLedger()
    }
    val accounts = balances ?: return
    val history = entries ?: return
    val names = remember(categories) { categories?.associateBy { it.id } } ?: return
    if (accounts.isEmpty()) {
        Accounts(ledger, accounts, smsTest)
        return
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val states = rememberSaveableStateHolder()
    var day by remember { mutableStateOf(today()) }
    LaunchedEffect(Unit) {
        while (true) {
            day = today()
            delay(30_000)
        }
    }
    var reviewing by rememberSaveable { mutableStateOf<String?>(null) }
    val presenting = editing != null || reviewing != null
    BackHandler(tab != 0 && !presenting) { tab = 0 }
    val motion = LocalMotion.current
    var requestedWallet by rememberSaveable { mutableStateOf<Wallet?>(null) }
    val depth by animateFloatAsState(if (!presenting || !motion) 1f else .955f, spring(.9f, 420f), label = "Sheet depth")
    val base = if (!presenting) Modifier else Modifier.clearAndSetSemantics {}
    Scaffold(modifier = base.graphicsLayer { scaleX = depth; scaleY = depth },
        containerColor = Color.Transparent, bottomBar = {
        Row(Modifier.navigationBarsPadding().padding(horizontal = pageInset, vertical = 9.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SliderTabs(listOf("Home", "History", "Reports", "Review", "Accounts"), tab, { tab = it },
                    listOf(Mark.HOME, Mark.HISTORY, Mark.REPORT, Mark.REVIEW, Mark.WALLET), pending.size)
            }
            // Keep the same hit targets and layout throughout a tab change.
            val fill = if (night) palette.accent else palette.dark
            Box(Modifier.padding(start = 10.dp).size(60.dp).semantics { contentDescription = "Add transaction" }
                    .touch { editing = 0L }.shadow(7.dp, CircleShape).background(fill),
                    contentAlignment = Alignment.Center) { Glyph(Mark.PLUS, onFill(fill), 29.dp) }
        }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            // Only one section owns collectors, layout and touch events at a time.
            key(tab) {
                Box(Modifier.fillMaxSize().rubberBand()) {
                    states.SaveableStateProvider(tab) {
                        when (tab) {
                            4 -> Accounts(ledger, accounts, smsTest)
                            2 -> Reports(history, names, day, accounts.first().account.openingAt) { editing = it }
                            3 -> ReviewScreen(ledger, accounts.first { it.account.id == Wallet.BANK }.account,
                                pending, history) { reviewing = it }
                            else -> Feed(tab == 0, accounts, history, names, day, requestedWallet, { states.removeState(2); tab = 2 },
                                { requestedWallet = null }, { wallet -> states.removeState(1); requestedWallet = wallet; tab = 1 }) { editing = it }
                        }
                    }
                }
            }
        }
    }
    var confirmation by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(confirmation) {
        if (confirmation != null) { delay(1150); confirmation = null }
    }
    val id = editing
    AnimatedVisibility(presenting, enter = if (motion) fadeIn(tween(150)) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(230)) else ExitTransition.None) {
        val key = remember { id }
        val entry = remember { history.find { it.id == key } }
        val draft = remember { pending.find { it.token == reviewing } }
        if (key != 0L && entry == null && draft == null) {
            LaunchedEffect(Unit) { editing = null; reviewing = null }
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .34f))
                .pointerInput(Unit) { detectTapGestures { } }) {
                Box(Modifier.animateEnterExit(
                    enter = if (motion) slideInVertically(spring(.94f, 460f)) { it } else EnterTransition.None,
                    exit = if (motion) slideOutVertically(tween(230)) { it } else ExitTransition.None
                ).statusBarsPadding().padding(top = 16.dp).fillMaxSize()
                ) {
                    TransactionEditor(ledger, entry, names.values.toList(), accounts.first().account.openingAt, draft,
                        onSuccess = { confirmation = it }) {
                        editing = null
                        reviewing = null
                    }
                }
            }
        }
    }
    confirmation?.let {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
            Confirmation(it)
        }
    }
}

@Composable
private fun Feed(home: Boolean, accounts: List<Balance>, history: List<Entry>,
                 names: Map<String, Category>, day: LocalDate, requestedWallet: Wallet?, reports: () -> Unit,
                 consumed: () -> Unit, seeAll: (Wallet?) -> Unit, open: (Long) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(Filter.ALL) }
    var wallet by rememberSaveable { mutableStateOf<Wallet?>(null) }
    var month by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(requestedWallet) {
        if (!home && requestedWallet != null) {
            wallet = requestedWallet
            search = ""; type = Filter.ALL; month = null; category = null
            consumed()
        }
    }
    val filter = HistoryFilter(search, type, wallet, category, month)
    val shown = remember(history, names, filter, home) {
        if (home) history.take(5) else if (filter == HistoryFilter()) history else filter.apply(history, names)
    }
    val months = remember(history, home) { if (home) emptyList() else history.map { it.day().withDayOfMonth(1) }.distinct() }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(pageInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (home) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Total balance", style = MaterialTheme.typography.titleMedium, color = muted)
                        val total = money(accounts.sumOf { it.current.toBigInteger() })
                        ChangingAmount(total, MaterialTheme.typography.headlineLarge.copy(
                            fontSize = when { total.length > 14 -> 24.sp; total.length > 11 -> 33.sp; else -> 42.sp },
                            lineHeight = 50.sp, letterSpacing = (-1.5).sp))
                    }
                    PalettePicker(compact = true)
                }
            }
            item { Summary(accounts, history, day, seeAll, reports) }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent activity", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Action({ seeAll(null) }, mark = Mark.HISTORY) { Text("View all") }
                }
            }
        } else {
            item {
                HistorySearch(search) { search = it }
                Spacer(Modifier.height(12.dp))
                SliderTabs(Filter.entries.map { it.label }, type.ordinal, { type = Filter.entries[it] })
                Spacer(Modifier.height(8.dp))
                val options = names.values.filterNot { it.excludeFromTotals }
                InlineMenus(
                    MenuChoice(wallet?.label ?: "Account", listOf(null) + Wallet.entries, wallet,
                        { it?.label ?: "All accounts" }) { wallet = it },
                    MenuChoice(month?.format(monthFormat) ?: "Month", listOf(null) + months, month,
                        { it?.format(monthFormat) ?: "All months" }) { month = it },
                    MenuChoice(names[category]?.name ?: "Category", listOf(null) + options, names[category],
                        { if (it == null) "All categories" else "${it.name} · ${it.type.name.lowercase()}" }) { category = it?.id }
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (shown.size == 1) "1 transaction" else "${shown.size} transactions",
                        Modifier.weight(1f), color = muted)
                    if (filter != HistoryFilter()) Action({
                        search = ""; type = Filter.ALL; wallet = null; category = null; month = null
                    }) { Text("Clear filters") } else Spacer(Modifier.height(48.dp))
                }
            }
        }
        if (shown.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(if (history.isEmpty()) Mark.WALLET else Mark.SEARCH, muted, 30.dp)
                Text(if (history.isEmpty()) "No transactions yet" else "No matching transactions.",
                    style = MaterialTheme.typography.titleMedium)
                Text(if (history.isEmpty()) "Tap + to record income or an expense." else "Try another search or clear your filters.",
                    style = MaterialTheme.typography.bodyMedium, color = muted)
            }
        }
        items(shown, key = { it.id }) { e ->
            Box(if (LocalMotion.current) Modifier.animateItem() else Modifier) {
                TransactionRow(e, names[e.categoryId]?.name.orEmpty()) { open(e.id) }
            }
        }
    }
}

@Composable
private fun HistorySearch(search: String, change: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val request = remember { FocusRequester() }
    val expanded = focused || search.isNotEmpty()
    val width by animateFloatAsState(if (expanded) 1f else .46f,
        if (LocalMotion.current) spring(.93f, 540f) else snap(), label = "Search width")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        if (!expanded && width < .54f) Box(Modifier.fillMaxWidth(.50f)) { Heading("History") }
        Row(Modifier.align(Alignment.CenterEnd).fillMaxWidth(width.coerceIn(.46f, 1f))
            .glass(CircleShape).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.touch("Focus search") { request.requestFocus() }) { Glyph(Mark.SEARCH, muted, 19.dp) }
            BasicTextField(search, change, Modifier.focusRequester(request).weight(1f).padding(horizontal = 8.dp)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = "Search history" }, singleLine = true,
                cursorBrush = SolidColor(actionColor), textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        if (search.isEmpty()) Text(if (width > .90f) "Payee, note or amount" else "Search",
                            maxLines = 1, color = muted)
                        field()
                    }
                })
            if (expanded) BareAction({ change(""); focus.clearFocus() },
                Modifier.semantics { contentDescription = "Clear search" }) {
                MorphGlyph(if (search.isEmpty()) Mark.DOWN else Mark.CLOSE, muted)
            }
        }
    }
}

@Composable
private fun Summary(accounts: List<Balance>, history: List<Entry>, day: LocalDate, view: (Wallet?) -> Unit, reports: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        accounts.forEach { row ->
            AccountPass(row, Modifier.weight(1f).fillMaxHeight()) { view(row.account.id) }
        }
    }
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth().touch("View reports", reports).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(day.format(monthFormat), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        Glyph(Mark.NEXT, muted, 16.dp)

    }
    Spacer(Modifier.height(8.dp))
    val spent = remember(history, day) { monthlyTotal(history, Kind.EXPENSE, day) }
    val received = remember(history, day) { monthlyTotal(history, Kind.INCOME, day) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(Kind.EXPENSE, Kind.INCOME).forEach { kind ->
            val spending = kind == Kind.EXPENSE
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).background((if (spending) palette.main else palette.accent)
                    .copy(alpha = .23f), CircleShape), contentAlignment = Alignment.Center) {
                    Glyph(if (spending) Mark.OUT else Mark.IN, sizeDp = 17.dp)
                }
                Column(Modifier.padding(start = 9.dp)) {
                    Text(if (spending) "Spent" else "Received", style = MaterialTheme.typography.bodySmall, color = muted)
                    ChangingAmount(money(if (spending) spent else received), MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    Spacer(Modifier.height(17.dp))
    Hairline(color = ink.copy(alpha = .09f))
}

@Composable
internal fun AccountPass(row: Balance, modifier: Modifier = Modifier, open: (() -> Unit)? = null) {
    val bank = row.account.id == Wallet.BANK
    val p = palette
    val fill = if (bank) p.main else lerp(p.light, p.accent, .66f)
    val text = onFill(fill)
    val shape = RoundedCornerShape(23.dp)
    val touch = if (open == null) Modifier else Modifier.touch("See account history", open)
    Box(modifier.then(touch).heightIn(min = 144.dp).shadow(4.dp, shape, ambientColor = p.dark,
        spotColor = p.dark).background(Brush.linearGradient(listOf(fill, lerp(fill, if (bank) p.dark else p.light, .24f))))
        .border(1.dp, Color.White.copy(alpha = .23f), shape)) {
        Spacer(Modifier.matchParentSize().drawWithCache {
            val w = size.width
            val h = size.height
            val lines = Path()
            repeat(23) { i ->
                val t = i / 22f
                lines.apply {
                    if (bank) {
                        moveTo(w*(.15f+t*.70f), -h*.1f)
                        cubicTo(w*(.62f+t*.24f), h*.37f, w*(.8f-t*.6f), h*(.5f+t*.1f), w*1.1f, h*(.20f+t*.52f))
                    } else {
                        moveTo(w*(.12f+t*.95f), -h*.12f)
                        cubicTo(w*1.15f, h*(.18f+t*.2f), w*.18f, h*(.15f+t*.22f), w*1.15f, h*(.70f-t*.20f))
                    }
                }
            }
            val stroke = Stroke(.85.dp.toPx())
            val tint = text.copy(alpha = if (text == Color.White) .26f else .18f)
            onDrawBehind { drawPath(lines, tint, style = stroke) }
        })
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Glyph(if (bank) Mark.BANK else Mark.CASH, text, 25.dp)
            Spacer(Modifier.height(31.dp))
            Text(row.account.id.label, style = MaterialTheme.typography.labelLarge, color = text)
            val amount = money(row.current)
            ChangingAmount(amount, MaterialTheme.typography.titleLarge.copy(
                fontSize = if (amount.length > 12) 16.sp else 20.sp, letterSpacing = (-.45).sp), text)
        }
    }
}

@Composable
internal fun TransactionRow(e: Entry, category: String, edit: () -> Unit) {
    val transfer = e.transferKey != null
    val expense = e.type == Kind.EXPENSE
    val title = if (transfer) "${e.accountId.label} → ${e.accountId.other().label}" else e.payee ?: e.note ?: category
    val mark = if (transfer) Mark.MOVE else when (category) {
        "Food" -> Mark.FOOD
        "Bills" -> Mark.BILLS
        "Travel" -> Mark.TRAVEL
        "Shopping" -> Mark.SHOP
        "Health" -> Mark.HEALTH
        "Salary" -> Mark.WORK
        else -> if (expense) Mark.OUT else Mark.IN
    }
    val tint = if (transfer) palette.light else if (expense) palette.main else palette.accent
    Row(Modifier.fillMaxWidth().touch(action = edit).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(46.dp).background(tint.copy(alpha = if (night) .24f else .14f), CircleShape),
            contentAlignment = Alignment.Center) { Glyph(mark) }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(if (transfer) null else e.accountId.label, category.takeIf { it != title })
                .joinToString(" · "), color = muted, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text((if (transfer) "" else if (expense) "−" else "+") + money(e.amountPaise),
                color = if (!expense && !transfer) actionColor else ink, fontWeight = FontWeight.SemiBold)
            Text(e.day().format(dateFormat), color = muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
