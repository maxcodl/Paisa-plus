package com.paisaplus.compose.ui.accounts

import androidx.compose.runtime.saveable.rememberSaveable
import com.paisaplus.compose.ui.components.GroupHeroCard
import com.paisaplus.compose.ui.components.NetworkBadge
import com.paisaplus.compose.ui.components.BadgeText
import com.paisaplus.compose.data.cardNetwork
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import com.paisaplus.compose.ui.components.last4Label
import com.paisaplus.compose.ui.AppData
import com.paisaplus.compose.data.transferIds
import com.paisaplus.compose.data.groupByDay
import com.paisaplus.compose.ui.transactions.DayHeader
import com.paisaplus.compose.data.isGroupPayment
import com.paisaplus.compose.data.groupTransactions
import com.paisaplus.compose.data.cardGroup
import com.paisaplus.compose.data.CardGroup
import com.paisaplus.compose.data.AccountEntity
import com.paisaplus.compose.ui.components.segmented
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import com.paisaplus.compose.R
import com.paisaplus.compose.str

import com.paisaplus.compose.ui.theme.LocalMonthStart
import com.paisaplus.compose.data.currentPeriod
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.paisaplus.compose.data.CardType
import com.paisaplus.compose.data.monthTotals
import com.paisaplus.compose.ui.AppViewModel
import com.paisaplus.compose.ui.components.AccountHeroCard
import com.paisaplus.compose.ui.components.AmountText
import com.paisaplus.compose.ui.components.BackTopBar
import com.paisaplus.compose.ui.components.EmptyState
import com.paisaplus.compose.ui.components.PillButton
import com.paisaplus.compose.ui.components.SectionTitle
import com.paisaplus.compose.ui.components.TintCard
import com.paisaplus.compose.ui.components.TransactionRow
import com.paisaplus.compose.ui.components.WavyProgress
import com.paisaplus.compose.ui.label
import com.paisaplus.compose.ui.money
import com.paisaplus.compose.data.LoanEntity
import com.paisaplus.compose.data.LoanKind
import androidx.compose.foundation.lazy.items
import com.paisaplus.compose.ui.dayFmt
import com.paisaplus.compose.ui.moneyOrHidden
import com.paisaplus.compose.ui.theme.LocalPaisaColors

/** One account or card: the card, actions, details, this month, and its transactions. */
@Composable
fun AccountDetailScreen(vm: AppViewModel, id: Long, onBack: () -> Unit, onAdd: (accountId: Long) -> Unit, onPayBill: (cardId: Long) -> Unit, onOpenTx: (Long) -> Unit, onStatement: (cardId: Long) -> Unit = {}, onOpenLoan: (Long) -> Unit = {}) {
    val d by vm.data.collectAsStateWithLifecycle()
    val hidden by vm.hideBalance.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val row = d.accounts.firstOrNull { it.account.id == id }
    // Deleted from the edit sheet (or by a restore): leave.
    LaunchedEffect(row == null, d.loading) { if (row == null && !d.loading) onBack() }
    if (row == null) return
    val a = row.account
    val group = remember(d.accounts, d.loans, id) { cardGroup(a, d.accounts.map { it.account }, d.loans) }
    if (group != null) { GroupDetail(vm, d, group, hidden, onBack, onAdd, onPayBill, onOpenTx, onStatement, onOpenLoan); return }
    val txs = remember(d.expenses, id) { d.expenses.filter { it.accountId == id } }
    val groups = remember(txs) { groupByDay(txs) }
    val start = LocalMonthStart.current
    val month = remember(txs, start) { monthTotals(txs, currentPeriod(start), start = start) }
    val p = LocalPaisaColors.current
    val c = MaterialTheme.colorScheme

    Scaffold(
        topBar = {
            BackTopBar(a.name, onBack) {
                IconButton({ editing = true }) { Icon(Icons.Rounded.Edit, str(R.string.edit_x, a.name)) }
            }
        },
    ) { pad ->
        LazyColumn(contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, pad.calculateBottomPadding() + 24.dp)) {
            item { AccountHeroCard(row, hidden) }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionTile(Icons.Rounded.Add, str(R.string.add), { onAdd(id) }, Modifier.weight(1f), primary = true)
                    if (a.cardType == CardType.CREDIT) {
                        ActionTile(Icons.Rounded.SwapHoriz, str(R.string.pay_bill), { onPayBill(id) }, Modifier.weight(1f))
                        ActionTile(Icons.AutoMirrored.Rounded.ReceiptLong, str(R.string.statement), { onStatement(id) }, Modifier.weight(1f))
                    } else ActionTile(Icons.Rounded.Edit, str(R.string.edit), { editing = true }, Modifier.weight(1f))
                }
            }
            if (a.cardType == CardType.CREDIT) item { StatementBlock(listOf(a), listOfNotNull(row.nextBill), d, hidden) }
            item {
                TintCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (a.cardType == CardType.CREDIT) Line(str(R.string.total_outstanding), moneyOrHidden(row.totalOutstanding, hidden))
                        else Line(str(R.string.balance), moneyOrHidden(a.amount, hidden))
                        val u = row.credit
                        if (u != null) {
                            Line(str(R.string.credit_limit), money(u.limit))
                            if (u.shared.isNotEmpty()) {
                                Line(str(R.string.shared_with), u.shared.joinToString { it.name })
                                Line(str(R.string.group_total_outstanding), moneyOrHidden(u.used, hidden))
                            }
                            Line(str(R.string.available), moneyOrHidden(u.available, hidden))
                            WavyProgress((u.used / u.limit).toFloat())
                        }
                        Line(str(R.string.type), a.cardType.label)
                        if (a.bankName.isNotBlank()) Line(str(R.string.bank), a.bankName)
                        if (a.number.isNotBlank()) Line(str(R.string.number), "•••• ${a.number.takeLast(4)}")
                        a.limitGroup?.let { Line(str(R.string.limit_group), it) }
                    }
                }
            }
            item { SectionTitle(str(R.string.this_month)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stat(str(R.string.income), month.income, p.income, hidden, Modifier.weight(1f))
                    Stat(str(R.string.expense), month.expense, p.expense, hidden, Modifier.weight(1f))
                }
            }
            cardEmis(d.loans, setOf(a.name.lowercase()), onOpenLoan)
            item { SectionTitle(str(R.string.transactions)) }
            if (txs.isEmpty()) item { EmptyState(Icons.AutoMirrored.Rounded.ReceiptLong, str(R.string.no_transactions_yet)) }
            groups.forEach { (day, list) ->
                stickyHeader(key = "h$day") { DayHeader(day, list, inset = 4.dp) }
                itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                    Box(Modifier.segmented(i, list.size).clickable { onOpenTx(e.id) }) {
                        TransactionRow(e, d.categoryById[e.categoryId], null, transfer = d.transferEnds(e))
                    }
                }
            }
        }
    }
    if (editing) AccountSheet(
        a,
        txCount = txs.size,
        onDismiss = { editing = false },
        onSave = { vm.saveAccount(it); editing = false },
        onDelete = { vm.deleteAccount(a); editing = false },
    )
}

/**
 * A limitGroup: the combined card, then chips "All cards" | each card filtering one merged list, newest first. Rows keep their own account: open / edit / delete act on it.
 * The list shows every transaction ("Exclude transfers" only affects totals).
 */
@Composable
private fun GroupDetail(vm: AppViewModel, d: AppData, g: CardGroup, hidden: Boolean, onBack: () -> Unit, onAdd: (Long) -> Unit, onPayBill: (Long) -> Unit, onOpenTx: (Long) -> Unit, onStatement: (Long) -> Unit, onOpenLoan: (Long) -> Unit) {
    // Swipe the card to switch between the combined card (page 0) and each member; the chips below follow.
    val pager = androidx.compose.foundation.pager.rememberPagerState { g.members.size + 1 }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val card = g.members.getOrNull(pager.currentPage - 1)
    val transfers = remember(d.categories) { transferIds(d.categories) }
    val txs = remember(d.expenses, g, card) { if (card == null) groupTransactions(d.expenses, g) else d.expenses.filter { it.accountId == card.id } }
    val groups = remember(txs) { groupByDay(txs) }
    var editing by remember { mutableStateOf<AccountEntity?>(null) }
    Scaffold(
        topBar = {
            BackTopBar(g.name, onBack) {
                IconButton({ editing = card ?: g.members.first() }) { Icon(Icons.Rounded.Edit, str(R.string.edit_x, (card ?: g.members.first()).name)) }
            }
        },
    ) { pad ->
        LazyColumn(contentPadding = PaddingValues(16.dp, pad.calculateTopPadding() + 8.dp, 16.dp, pad.calculateBottomPadding() + 24.dp)) {
            item {
                androidx.compose.foundation.pager.HorizontalPager(pager, pageSpacing = 12.dp, verticalAlignment = Alignment.Top) { p ->
                    if (p == 0) GroupHeroCard(g, hidden, bill = com.paisaplus.compose.data.combineBills(d.accounts.filter { it.account.id in g.ids }.mapNotNull { it.nextBill }))
                    else d.accounts.firstOrNull { it.account.id == g.members[p - 1].id }?.let { AccountHeroCard(it, hidden) }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(card == null, { scope.launch { pager.animateScrollToPage(0) } }, { Text(str(R.string.all_cards)) })
                    g.members.forEachIndexed { i, m ->
                        FilterChip(card?.id == m.id, { scope.launch { pager.animateScrollToPage(i + 1) } }, { Text(m.last4Label()) })
                    }
                }
            }
            item {
                val target = (card ?: g.members.first()).id
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionTile(Icons.Rounded.Add, str(R.string.add), { onAdd(target) }, Modifier.weight(1f), primary = true)
                    ActionTile(Icons.Rounded.SwapHoriz, str(R.string.pay_bill), { onPayBill(target) }, Modifier.weight(1f))
                    ActionTile(Icons.AutoMirrored.Rounded.ReceiptLong, str(R.string.statement), { onStatement(target) }, Modifier.weight(1f))
                }
            }
            item {
                val cards = card?.let { listOf(it) } ?: g.members
                StatementBlock(cards, d.accounts.filter { r -> cards.any { it.id == r.account.id } }.mapNotNull { it.nextBill }, d, hidden, Modifier.padding(top = 16.dp))
            }
            cardEmis(d.loans, setOf(*g.members.map { it.name.lowercase() }.toTypedArray()), onOpenLoan)
            item { SectionTitle(str(R.string.transactions)) }
            if (txs.isEmpty()) item { EmptyState(Icons.AutoMirrored.Rounded.ReceiptLong, str(R.string.no_transactions_yet)) }
            groups.forEach { (day, list) ->
                stickyHeader(key = "h$day") { DayHeader(day, list, inset = 4.dp) }
                itemsIndexed(list, key = { _, e -> e.id }) { i, e ->
                    // "All cards": the card's network logo; last 4 only when its name names no network.
                    val acc = d.accountById[e.accountId]
                    val network = acc?.let(::cardNetwork)
                    val badge: (@Composable () -> Unit)? = when {
                        isGroupPayment(e, g, transfers) -> { { BadgeText(str(R.string.group_payment)) } }
                        card != null || acc == null -> null
                        network != null -> { { NetworkBadge(network) } }
                        else -> { { BadgeText(acc.last4Label()) } }
                    }
                    Box(Modifier.segmented(i, list.size).clickable { onOpenTx(e.id) }) {
                        TransactionRow(e, d.categoryById[e.categoryId], null, badge = badge, transfer = d.transferEnds(e))
                    }
                }
            }
        }
    }
    editing?.let { acc ->
        AccountSheet(
            acc,
            txCount = d.expenses.count { it.accountId == acc.id },
            onDismiss = { editing = null },
            onSave = { vm.saveAccount(it); editing = null },
            onDelete = { vm.deleteAccount(acc); editing = null },
        )
    }
}

private val shortFmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")

/** The last statement at a glance, as the bank app shows it: what's left to pay and by when, then spends and payments since. */
@Composable
private fun StatementBlock(cards: List<AccountEntity>, bills: List<com.paisaplus.compose.data.NextBill>, d: AppData, hidden: Boolean, modifier: Modifier = Modifier) {
    val zone = remember { java.time.ZoneId.systemDefault() }
    val today = java.time.LocalDate.now(zone)
    val s = remember(cards, bills, d.expenses, d.statements, d.loans) {
        com.paisaplus.compose.data.statementSummary(cards, bills, d.expenses, d.statements, d.loans, today, zone)
    } ?: return
    val c = MaterialTheme.colorScheme
    Column(modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(str(R.string.statement), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("${s.from.format(shortFmt)} – ${s.to.format(shortFmt)}", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        }
        TintCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(str(R.string.still_to_pay), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                    val due = s.due
                    if (s.stillToPay > 0.5 && due != null) {
                        val days = java.time.temporal.ChronoUnit.DAYS.between(today, due).toInt()
                        val minPaid = s.minDue <= 0.5
                        val urgent = days <= 1 && !minPaid
                        val whenText = when { minPaid -> str(R.string.minimum_paid); days < 0 -> str(R.string.overdue); days == 0 -> str(R.string.today); days == 1 -> str(R.string.tomorrow); else -> str(R.string.in_x_days, days) }
                        Text(
                            "${str(R.string.due_x, due.format(shortFmt))} · $whenText",
                            Modifier.background(if (urgent) c.errorContainer else c.secondaryContainer, androidx.compose.foundation.shape.CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = if (urgent) c.onErrorContainer else c.onSecondaryContainer,
                        )
                    }
                }
                if (s.stillToPay > 0.5) {
                    com.paisaplus.compose.ui.components.AmountText(s.stillToPay, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.headlineSmall, hidden = hidden, animate = true)
                    if (s.minDue > 0.5) Text(str(R.string.minimum_x, moneyOrHidden(s.minDue, hidden)), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                } else Text(str(R.string.bill_paid_off), style = MaterialTheme.typography.titleMedium, color = com.paisaplus.compose.ui.incomeColor(), modifier = Modifier.padding(top = 4.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MiniTile(str(R.string.not_billed_yet), moneyOrHidden(s.notBilled, hidden), str(R.string.closes_x, s.closes.format(shortFmt)), Modifier.weight(1f))
            MiniTile(str(R.string.paid_since_statement), moneyOrHidden(s.paidSince, hidden), str(R.string.since_x, s.to.format(shortFmt)), Modifier.weight(1f))
        }
    }
}

@Composable
private fun MiniTile(label: String, value: String, caption: String, modifier: Modifier) {
    TintCard(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.padding(vertical = 2.dp))
            Text(caption, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Stat(label: String, v: Double, color: Color, hidden: Boolean, modifier: Modifier) {
    TintCard(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            AmountText(v, style = MaterialTheme.typography.titleLarge, color = color, hidden = hidden)
        }
    }
}

/** Square-ish tile: icon over a short label. [primary] fills with the accent colour. */
@Composable
private fun ActionTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier, primary: Boolean = false) {
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick, modifier.heightIn(min = 76.dp), shape = MaterialTheme.shapes.large,
        color = if (primary) c.primary else c.surfaceContainerHigh, contentColor = if (primary) c.onPrimary else c.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The EMIs booked on these cards (matched by card name): open ones as cards with progress, closed ones folded away. Each opens its loan page. */
private fun androidx.compose.foundation.lazy.LazyListScope.cardEmis(loans: List<LoanEntity>, cards: Set<String>, onOpen: (Long) -> Unit) {
    val emis = loans.filter { it.kind == LoanKind.EMI && it.account.lowercase() in cards }.sortedWith(compareBy({ it.closed }, { it.nextDue }))
    if (emis.isEmpty()) return
    item { SectionTitle(str(R.string.emi)) }
    item {
        var showClosed by rememberSaveable { mutableStateOf(false) }
        val (closed, open) = emis.partition { it.closed }
        val shown = open + if (showClosed) closed else emptyList()
        val rows = shown.size + if (closed.isNotEmpty()) 1 else 0
        val c = MaterialTheme.colorScheme
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { i, l ->
                val next = java.time.Instant.ofEpochMilli(l.nextDue).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(dayFmt)
                Column(Modifier.segmented(i, rows).clickable { onOpen(l.id) }.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.label.ifBlank { l.name }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (l.closed) c.onSurfaceVariant else c.onSurface)
                        if (!l.closed) Text(money(l.remaining), style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        money(l.emi) + " · " + (if (l.tenure > 0) str(R.string.x_of_x_paid, l.paid, l.tenure) else l.paid.toString()) + if (l.closed) "" else " · $next",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    )
                    if (!l.closed && l.tenure > 0) WavyProgress(l.paid.toFloat() / l.tenure, Modifier.padding(top = 10.dp))
                }
            }
            if (closed.isNotEmpty()) Row(
                Modifier.segmented(rows - 1, rows).clickable { showClosed = !showClosed }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(str(R.string.closed) + " · ${closed.size}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Icon(if (showClosed) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = c.onSurfaceVariant)
            }
        }
    }
}
