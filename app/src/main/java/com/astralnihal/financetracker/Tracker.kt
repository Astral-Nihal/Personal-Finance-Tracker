package com.astralnihal.financetracker

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

private fun Filter.accepts(category: Category) = !category.excludeFromTotals && when (this) {
    Filter.ALL -> true
    Filter.SPENT -> category.type == Kind.EXPENSE
    Filter.RECEIVED -> category.type == Kind.INCOME
    Filter.MOVED -> false
}


internal val LocalTabActive = compositionLocalOf { true }

// Only Home can be placed behind the active page during predictive Back.
// Keep its controls out of the accessibility tree until the gesture commits.
@Composable
private fun TabSlot(active: Boolean, page: Skeleton, back: BackPreview, content: @Composable () -> Unit) {
    val preview = !active && page == Skeleton.Home && back.visible
    val layer = when {
        preview -> Modifier.clearAndSetSemantics {}.drawWithContent {
            val reveal = size.width * back.progress * .42f
            val left = if (back.edge > 0) 0f else size.width - reveal
            clipRect(left = left, right = left + reveal) { this@drawWithContent.drawContent() }
        }
        !active -> Modifier.clearAndSetSemantics {}
        back.visible -> Modifier.graphicsLayer {
            translationX = back.edge * size.width * back.progress * .42f
            scaleY = 1f - .05f * back.progress
        }
        else -> Modifier
    }
    Layout(
        modifier = layer,
        content = {
            CompositionLocalProvider(LocalTabActive provides active) {
                Box(Modifier.fillMaxSize().rubberBand()) {
                    if (page == Skeleton.Review || page == Skeleton.Reports) content()
                    else LazyPage(page, content)
                }
            }
        }
    ) { children, constraints ->
        if (!active && !preview) layout(0, 0) {}
        else {
            val child = children.single().measure(constraints)
            layout(child.width, child.height) { child.place(0, 0) }
        }
    }
}

@Composable
fun Tracker(ledger: Ledger, smsTest: @Composable () -> Unit) {
    val balances by remember(ledger) { ledger.balances() }.collectAsStateWithLifecycle(null)
    val entries by remember(ledger) {
        ledger.history().distinctUntilChanged().map(::HistorySnapshot).flowOn(Dispatchers.Default)
    }.collectAsStateWithLifecycle(null)
    val drafts by remember(ledger) { ledger.drafts() }.collectAsStateWithLifecycle(null)
    val categories by remember(ledger) { ledger.categories() }.collectAsStateWithLifecycle(null)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val ready = balances != null && entries != null && categories != null && drafts != null
    if (!ready) {
        // The selected tab takes over the handoff once the scaffold is mounted.
        PageSkeleton(Skeleton.entries[tab], hasPayments = !drafts.isNullOrEmpty())
        return
    }
    val pending = drafts ?: return
    val accounts = balances ?: return
    val history = entries ?: return
    val names = remember(categories) { categories?.associateBy { it.id } } ?: return
    if (accounts.isEmpty()) {
        Accounts(ledger, accounts, smsTest)
        return
    }
    val focus = LocalFocusManager.current
    var day by remember { mutableStateOf(today()) }
    // Drop hidden screens on ledger changes so they don't process new data offscreen.
    var visited by remember(history, accounts, names, day) { mutableIntStateOf(1 shl tab) }
    val page = rememberSaveable { mutableStateOf("accounts") }
    var historyReset by rememberSaveable { mutableIntStateOf(0) }
    var reportReset by rememberSaveable { mutableIntStateOf(0) }
    var arrival by remember { mutableIntStateOf(0) }
    fun navigate(destination: Int) {
        if (tab == destination) return
        focus.clearFocus(force = true)
        visited = visited or (1 shl destination)
        arrival = destination.compareTo(tab)
        tab = destination
    }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val states = rememberSaveableStateHolder()
    LaunchedEffect(Unit) {
        while (true) {
            day = today()
            delay(30_000)
        }
    }
    val openingAt = accounts.first().account.openingAt
    val reports = remember(history, names, openingAt, day) { ReportStore(history, names, openingAt, day) }
    var reviewing by rememberSaveable { mutableStateOf<String?>(null) }
    val popupId = editing?.takeIf { it != 0L }
    val sheet = editing == 0L || reviewing != null
    val presenting = popupId != null || sheet
    val back = rememberBackPreview(tab != 0 && !presenting) { navigate(0) }
    val motion = LocalMotion.current
    var requestedWallet by rememberSaveable { mutableStateOf<Wallet?>(null) }
    val depth by animateFloatAsState(if (!sheet || !motion) 1f else .955f, spring(.9f, 420f), label = "Sheet depth")
    val base = if (!presenting) Modifier else Modifier.clearAndSetSemantics {}
    Scaffold(modifier = base.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .imePadding().graphicsLayer { scaleX = depth; scaleY = depth },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top),
        containerColor = Color.Transparent, bottomBar = {
        Row(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = pageInset, vertical = controlGap).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SliderTabs(listOf("Home", "History", "Reports", "Review", "Accounts"), tab, { navigate(it) },
                    listOf(Mark.HOME, Mark.HISTORY, Mark.REPORT, Mark.REVIEW, Mark.WALLET), pending.size)
            }
            // Keep the same hit targets and layout throughout a tab change.
            val fill = if (night) palette.accent else palette.dark
            Box(Modifier.padding(start = sectionGap).size(60.dp).semantics { contentDescription = "Add transaction" }
                    .touch { editing = 0L }.shadow(7.dp, CircleShape).background(fill),
                    contentAlignment = Alignment.Center) { Glyph(Mark.PLUS, onFill(fill), 29.dp) }
        }
    }) { insets ->
        PageViewport(insets) {
            Box(Modifier.fillMaxSize()
                .swipeTabs(tab, Skeleton.entries.lastIndex, enabled = !presenting && !back.visible, navigate = ::navigate)
                .arrive(tab, arrival)) {
                for (section in 0..4) {
                    val active = tab == section
                    if (visited and (1 shl section) == 0 && !(section == 0 && back.visible)) continue
                    // Screens with permission launchers, file operations or live
                    // collectors must still be disposed when the user leaves.
                    if (!active && (section == 3 || (section == 4 && page.value != "accounts"))) continue
                    key(section) {
                        TabSlot(active, Skeleton.entries[section], back) {
                            states.SaveableStateProvider(section) {
                                when (section) {
                                    4 -> Accounts(ledger, accounts, smsTest, page)
                                    3 -> ReviewScreen(ledger, accounts.first { it.account.id == Wallet.BANK }.account,
                                        pending, history.entries) { reviewing = it }
                                    2 -> key(reportReset) {
                                        Reports(reports, day, openingAt) { editing = it }
                                    }
                                    else -> key(if (section == 1) historyReset else 0) {
                                        Feed(section == 0, accounts, history, names, day,
                                            if (section == 1) requestedWallet else null,
                                            { reportReset++; navigate(2) },
                                            { requestedWallet = null },
                                            { wallet -> historyReset++; requestedWallet = wallet; navigate(1) }
                                        ) { editing = it }
                                    }
                                }
                            }
                        }
                    }
                }
                if (back.visible) {
                    // A second finger must not activate the destination during preview.
                    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { } })
                }
            }
        }
    }
    var confirmation by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(confirmation) {
        if (confirmation != null) { delay(1150); confirmation = null }
    }
    if (popupId != null) key(popupId) {
        // Keep the original stable while a save or deletion updates the Room flow.
        val original = remember { history.byId[popupId] }
        if (original == null) LaunchedEffect(Unit) { editing = null }
        else TransactionEditor(ledger, original, names.values.toList(), openingAt,
            onSuccess = { confirmation = it }) { editing = null }
    }
    AnimatedVisibility(sheet, enter = if (motion) fadeIn(Motion.focus(true)) else EnterTransition.None,
        exit = if (motion) fadeOut(Motion.focus(true)) else ExitTransition.None) {
        val token = remember { reviewing }
        val draft = remember { pending.find { it.token == token } }
        if (token != null && draft == null) {
            LaunchedEffect(Unit) { editing = null; reviewing = null }
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .34f))
                .pointerInput(Unit) { detectTapGestures { } }) {
                Box(Modifier.animateEnterExit(
                    enter = if (motion) slideInVertically(spring(.94f, 460f)) { it } else EnterTransition.None,
                    exit = if (motion) slideOutVertically(Motion.expand()) { it } else ExitTransition.None
                ).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(top = panelInset).fillMaxSize()
                ) {
                    TransactionEditor(ledger, null, names.values.toList(), openingAt, draft,
                        onSuccess = { confirmation = it }) {
                        editing = null
                        reviewing = null
                    }
                }
            }
        }
    }
    confirmation?.let {
        Box(Modifier.fillMaxSize().navigationBarsPadding().imePadding().padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
            Confirmation(it)
        }
    }
}

@Composable
private fun Feed(home: Boolean, accounts: List<Balance>, history: HistorySnapshot,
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
    val filter = HistoryFilter(search, type, requestedWallet ?: wallet, category, month)
    val shown = when {
        home -> history.recent
        filter == HistoryFilter() -> history.entries
        else -> key(history, names) {
            // Keep the last complete result while the next query runs. Reset only
            // when the underlying ledger changes, so deleted rows cannot linger.
            produceState<List<Entry>?>(null, filter) {
                value = history.matching(filter, names)
            }.value
        }
    }
    val months = history.months
    LazyColumn(Modifier.fillMaxSize(), contentPadding = pagePadding(),
        verticalArrangement = Arrangement.spacedBy(sectionGap)) {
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
            item { Summary(accounts, history.summary(day), day, seeAll, reports) }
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
                SliderTabs(Filter.entries.map { it.label }, type.ordinal, {
                    type = Filter.entries[it]
                    if (names.values.none { it.name == category && type.accepts(it) }) category = null
                })
                Spacer(Modifier.height(8.dp))
                val accountMenu = MenuChoice(wallet?.label ?: "Account", listOf(null) + Wallet.entries, wallet,
                    { it?.label ?: "All accounts" }) { wallet = it }
                val monthMenu = MenuChoice(month?.format(monthFormat) ?: "Month", listOf(null) + months, month,
                    { it?.format(monthFormat) ?: "All months" }) { month = it }
                if (type == Filter.MOVED) {
                    InlineMenus(accountMenu, monthMenu)
                } else {
                    val options = remember(names, type) {
                        names.values.filter(type::accepts).map { it.name }.distinct()
                    }
                    InlineMenus(accountMenu, monthMenu,
                        MenuChoice(category ?: "Category", listOf(null) + options, category,
                            { it ?: "All categories" }) { category = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (shown == null) "" else if (shown.size == 1) "1 transaction" else "${shown.size} transactions",
                        Modifier.weight(1f), color = muted)
                    if (filter != HistoryFilter()) Action({
                        search = ""; type = Filter.ALL; wallet = null; category = null; month = null
                    }) { Text("Clear filters") } else Spacer(Modifier.height(48.dp))
                }
            }
        }
        if (shown == null) {
            item { SkeletonRows() }
            return@LazyColumn
        }
        if (shown.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(if (history.entries.isEmpty()) Mark.WALLET else Mark.SEARCH, muted, 30.dp)
                Text(if (history.entries.isEmpty()) "No transactions yet" else "No matching transactions.",
                    style = MaterialTheme.typography.titleMedium)
                Text(if (history.entries.isEmpty()) "Tap + to record income or an expense." else "Try another search or clear your filters.",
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
    val motion = LocalMotion.current
    val width by animateFloatAsState(if (expanded) 1f else .46f,
        if (motion) Motion.expand() else snap(), label = "Search width")
    val fullHint by remember { derivedStateOf { width > .90f } }
    val showTitle by remember { derivedStateOf { width < .59f } }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        if (showTitle) Box(Modifier.fillMaxWidth(.50f).graphicsLayer {
            alpha = ((.59f - width) / .13f).coerceIn(0f, 1f)
            translationX = (alpha - 1f) * 10.dp.toPx()
        }) { Heading("History") }
        Row(Modifier.align(Alignment.CenterEnd).layout { child, bounds ->
            val w = (bounds.maxWidth * width.coerceIn(.46f, 1f)).roundToInt()
            val field = child.measure(bounds.copy(minWidth = w, maxWidth = w))
            layout(w, field.height) { field.place(0, 0) }
        }
            .glass(CircleShape).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.touch("Focus search") { request.requestFocus() }) { Glyph(Mark.SEARCH, muted, 19.dp) }
            BasicTextField(search, change, Modifier.focusRequester(request).weight(1f).padding(horizontal = 8.dp)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = "Search history" }, singleLine = true,
                cursorBrush = SolidColor(actionColor), textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        if (search.isEmpty()) Text(if (fullHint) "Payee, note or amount" else "Search",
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
private fun Summary(accounts: List<Balance>, totals: Totals, day: LocalDate, view: (Wallet?) -> Unit, reports: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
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
    val (received, spent) = totals
    Row(horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
        listOf(Kind.EXPENSE, Kind.INCOME).forEach { kind ->
            val spending = kind == Kind.EXPENSE
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).background((if (spending) expenseText else incomeText)
                    .copy(alpha = .23f), CircleShape), contentAlignment = Alignment.Center) {
                    Glyph(if (spending) Mark.OUT else Mark.IN, sizeDp = 17.dp)
                }
                Column(Modifier.padding(start = 9.dp)) {
                    Text(if (spending) "Spent" else "Received", style = MaterialTheme.typography.bodySmall, color = muted)
                    ChangingAmount(money(if (spending) spent else received), MaterialTheme.typography.titleMedium,
                        if (spending) expenseText else incomeText)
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
    val shape = glassShape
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
        Column(Modifier.fillMaxWidth().padding(panelInset)) {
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
    val tint = if (transfer) ink else if (expense) expenseText else incomeText
    Row(Modifier.fillMaxWidth().transactionPress(edit).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sectionGap)) {
        Box(Modifier.size(46.dp).background(tint.copy(alpha = if (night) .24f else .14f), CircleShape),
            contentAlignment = Alignment.Center) { Glyph(mark) }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(if (transfer) null else e.accountId.label, category.takeIf { it != title })
                .joinToString(" · "), color = muted, style = MaterialTheme.typography.bodySmall)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text((if (transfer) "" else if (expense) "−" else "+") + money(e.amountPaise),
                color = tint, fontWeight = FontWeight.SemiBold)
            Text(e.day().format(dateFormat), color = muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}
