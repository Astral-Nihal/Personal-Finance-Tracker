package com.astralnihal.financetracker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val muted = Color(0xFF526961)
private val coral = Color(0xFFAF442F)
private val mint = Color(0xFFD9F4E7)

@Composable
fun Tracker(ledger: Ledger, smsTest: @Composable () -> Unit) {
    val balances by remember(ledger) { ledger.balances() }.collectAsStateWithLifecycle(null)
    val entries by remember(ledger) { ledger.history() }.collectAsStateWithLifecycle(null)
    val pending by remember(ledger) { ledger.drafts() }.collectAsStateWithLifecycle(emptyList())
    val categories by remember(ledger) { ledger.categories() }.collectAsStateWithLifecycle(null)
    val accounts = balances ?: return
    val history = entries ?: return
    val names = remember(categories) { categories?.associateBy { it.id } } ?: return
    if (accounts.isEmpty()) {
        Accounts(ledger, smsTest)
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
    BackHandler(tab != 0) { tab = 0 }
    val id = editing
    if (id != null) {
        val entry = history.find { it.id == id }
        if (id == 0L || entry != null) {
            TransactionEditor(ledger, entry, names.values.toList(), accounts.first().account.openingAt) {
                editing = null
            }
        } else LaunchedEffect(id) { editing = null }
        return
    }
    Scaffold(containerColor = Color(0xFFF4F7F5), bottomBar = {
        NavigationBar(containerColor = Color.White) {
            val icons = listOf(Icons.Default.Home, Icons.Default.List, Icons.Default.DateRange,
                Icons.Default.Email, Icons.Default.Settings)
            listOf("Home", "History", "Reports", "Review", "Accounts").forEachIndexed { index, label ->
                NavigationBarItem(tab == index, { tab = index }, icon = {
                    BadgedBox(badge = {
                        if (label == "Review" && pending.isNotEmpty()) Badge { Text(pending.size.toString()) }
                    }) { Icon(icons[index], null) }
                },
                    label = { Text(label) })
            }
        }
    }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            states.SaveableStateProvider(tab) {
                if (tab == 4) Accounts(ledger, smsTest)
                else if (tab == 2) Reports(history, names, day, accounts.first().account.openingAt) { editing = it }
                else if (tab == 3) ReviewScreen(ledger, accounts.first { it.account.id == Wallet.BANK }.account,
                    pending, history, names.values.toList())
                else Feed(tab == 0, accounts, history, names, day, { tab = 1 }) { editing = it }
            }
        }
    }
}

@Composable
private fun Feed(home: Boolean, accounts: List<Balance>, history: List<Entry>,
                 names: Map<String, Category>, day: LocalDate, seeAll: () -> Unit, open: (Long) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(Filter.ALL) }
    var wallet by rememberSaveable { mutableStateOf<Wallet?>(null) }
    var month by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = HistoryFilter(search, type, wallet, category, month)
    val shown = remember(history, names, filter, home) {
        if (home) history.take(5) else filter.apply(history, names)
    }
    val months = remember(history) { history.map { it.day().withDayOfMonth(1) }.distinct() }
    LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("FINANCE TRACKER", style = MaterialTheme.typography.labelMedium, color = muted)
                    Heading(if (home) "Overview" else "History")
                }
                if (!home) FilledTonalButton({ open(0) }) { Text("+ Add") }
            }
        }
        if (home) {
            item { Summary(accounts, history, day) }
            item {
                Button({ open(0) }, Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add transaction")
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent activity", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(seeAll) { Text("View all") }
                }
            }
        } else {
            item {
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(18.dp),
                    placeholder = { Text("Search payees, notes or amounts") })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Filter.entries.forEach { f -> FilterChip(type == f, { type = f }, { Text(f.label) }) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MenuChoice(wallet?.label ?: "Account", listOf(null) + Wallet.entries, { it?.label ?: "All accounts" }) { wallet = it }
                    MenuChoice(month?.format(monthFormat) ?: "Month", listOf(null) + months, { it?.format(monthFormat) ?: "All months" }) { month = it }
                    val options = names.values.filterNot { it.excludeFromTotals }
                    MenuChoice(names[category]?.name ?: "Category", listOf(null) + options,
                        { if (it == null) "All categories" else "${it.name} · ${it.type.name.lowercase()}" }) { category = it?.id }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${shown.size} transactions", Modifier.weight(1f), color = muted)
                    TextButton({
                        search = ""; type = Filter.ALL; wallet = null; category = null; month = null
                    }) { Text("Clear filters") }
                }
            }
        }
        if (shown.isEmpty()) item {
            Text(if (history.isEmpty()) "Add your first expense or income to see it here." else "No matching transactions.",
                Modifier.padding(vertical = 16.dp), color = muted)
        }
        items(shown, key = { it.id }) { e -> TransactionRow(e, names[e.categoryId]?.name.orEmpty()) { open(e.id) } }
    }
}

@Composable
fun <T> MenuChoice(title: String, options: List<T>, label: (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(title)
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { item ->
                DropdownMenuItem({ Text(label(item)) }, { expanded = false; select(item) })
            }
        }
    }
}

@Composable
private fun Summary(accounts: List<Balance>, history: List<Entry>, day: LocalDate) {
    val total = accounts.sumOf { it.current.toBigInteger() }
    Surface(shape = RoundedCornerShape(26.dp), color = green, contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Total balance", color = mint)
            Text(money(total), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                accounts.forEach {
                    Column(Modifier.weight(1f)) {
                        Text(it.account.id.label, style = MaterialTheme.typography.labelMedium, color = mint)
                        Text(money(it.current), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.24f))
            Text(day.format(monthFormat), color = mint, style = MaterialTheme.typography.labelLarge)
            Row {
                listOf(Kind.EXPENSE, Kind.INCOME).forEach { kind ->
                    val spending = kind == Kind.EXPENSE
                    Column(Modifier.weight(1f)) {
                        Text(if (spending) "↗  Spent" else "↙  Received",
                            color = if (spending) Color(0xFFFFC4AD) else Color(0xFFA2EECB))
                        Text(money(remember(history, day, kind) { monthlyTotal(history, kind, day) }),
                            style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TransactionRow(e: Entry, category: String, edit: () -> Unit) {
    val transfer = e.transferKey != null
    val expense = e.type == Kind.EXPENSE
    val color = if (transfer) muted else if (expense) coral else green
    val title = if (transfer) "${e.accountId.label} → ${e.accountId.other().label}" else e.payee ?: e.note ?: category
    Surface(shape = RoundedCornerShape(18.dp), color = Color.White) {
        Row(Modifier.fillMaxWidth().clickable(onClick = edit).padding(13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(38.dp).background(color.copy(alpha = .09f), CircleShape), contentAlignment = Alignment.Center) {
                Text(if (transfer) "⇄" else if (expense) "↗" else "↙", color = color, style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(if (transfer) null else e.accountId.label, category.takeIf { it != title })
                    .joinToString(" · "), color = muted, style = MaterialTheme.typography.bodySmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text((if (transfer) "" else if (expense) "−" else "+") + money(e.amountPaise),
                    color = color, fontWeight = FontWeight.SemiBold)
                Text(e.day().format(dateFormat), color = muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
