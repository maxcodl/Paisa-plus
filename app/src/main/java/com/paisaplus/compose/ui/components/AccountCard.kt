package com.paisaplus.compose.ui.components

import com.paisaplus.compose.data.cardNetwork
import com.paisaplus.compose.R
import com.paisaplus.compose.str

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.paisaplus.compose.data.CardType
import com.paisaplus.compose.data.AccountEntity
import com.paisaplus.compose.data.CardGroup
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.graphics.Color
import com.paisaplus.compose.ui.AccountRow
import com.paisaplus.compose.ui.icon
import com.paisaplus.compose.ui.label
import com.paisaplus.compose.ui.money
import com.paisaplus.compose.ui.moneyOrHidden
import com.paisaplus.compose.ui.theme.LocalGlass
import com.paisaplus.compose.ui.theme.glass

/**
 * Account drawn as a physical card (Flutter AccountHeroCard): gradient from primary (credit) or
 * secondary (others) toward tertiary, two faint rings, bank + type icon, balance, holder + masked number.
 */
@Composable
fun AccountHeroCard(row: AccountRow, hidden: Boolean, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val a = row.account
    val c = MaterialTheme.colorScheme
    val credit = a.cardType == CardType.CREDIT
    val bg = if (credit) c.primary else c.tertiary // secondary is a muted grey-blue: bank cards read washed out
    val fg = if (credit) c.onPrimary else c.onTertiary
    val last4 = a.number.takeLast(4)
    val masked = if (credit) "•••• ${last4.ifBlank { "----" }}" else if (last4.isNotBlank()) "·· $last4" else a.cardType.label
    val owed = if (credit) row.totalOutstanding else a.amount
    val u = row.credit
    val spoken = buildString {
        append("${a.name}, ${a.cardType.label}")
        if (a.bankName.isNotBlank()) append(", ${a.bankName}")
        append(if (credit) str(R.string.total_outstanding_2) else str(R.string.balance_2))
        append(if (hidden) str(R.string.amount_hidden) else money(owed))
        if (u != null && !hidden) append(str(R.string.available_x_of_x, money(u.available), money(u.limit)))
    }
    HeroFrame(bg, fg, spoken, modifier, onClick) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    a.bankName.ifBlank { a.cardType.label }, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = fg,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // A credit card shows its network (picked or named) where the generic card icon sits.
                val network = if (credit) cardNetwork(a) else null
                if (network != null) NetworkBadge(network, fg.copy(alpha = 0.9f), 16.dp)
                else Icon(a.cardType.icon, null, tint = fg.copy(alpha = 0.9f), modifier = Modifier.size(28.dp))
            }
            Column(Modifier.padding(vertical = 12.dp)) {
            Text(if (credit) str(R.string.you_owe) else str(R.string.balance), style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.75f))
            AmountText(owed, style = MaterialTheme.typography.headlineLargeEmphasized, color = fg, hidden = hidden)
            if (credit) {
                val bill = row.nextBill
                // The bill just paid stays visible until a week past its due date, so "nothing due" reads as settled, not unknown.
                val paid = row.lastBill?.takeIf { bill?.actual != true && it.dueDate >= System.currentTimeMillis() - 7 * 86_400_000L }
                if (paid != null) InfoRow(str(R.string.last_bill_paid), moneyOrHidden(paid.total, hidden), fg)
                bill?.let { BillRow(it, hidden, fg) }
                val emi = row.emiRemaining + row.emiIncluded
                if (emi > 0) InfoRow(str(R.string.emis_left), moneyOrHidden(emi, hidden), fg)
            }
            if (u != null) LimitBar(u.used, u.available, u.limit, hidden, fg, u.shared.takeIf { it.isNotEmpty() }?.let { s -> str(R.string.shared_with_x, s.joinToString { it.name }) } ?: "")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Text(masked, style = MaterialTheme.typography.bodyMedium.copy(letterSpacing = 1.2.sp), color = fg.copy(alpha = 0.85f), maxLines = 1)
            }
    }
}

/** Card-shaped frame shared by the account, group and member cards: gradient (or glass tint), two faint rings. */
@Composable
private fun HeroFrame(bg: Color, fg: Color, spoken: String, modifier: Modifier, onClick: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    val fill = Brush.linearGradient(listOf(bg, lerp(bg, if (bg == c.tertiary) c.primary else c.tertiary, 0.7f)), start = Offset.Zero, end = Offset.Infinite)
    val glass = LocalGlass.current
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier
            .then(if (onClick != null) Modifier.pressScale(src, 0.975f) else Modifier)
            .fillMaxWidth()
            .heightIn(min = 200.dp)
            // Glass: the gradient becomes a strong tint so the card still reads as the account's colour.
            .then(if (glass != null) Modifier.glass(glass, shape, fill, alpha = 0.72f, lens = 24.dp).clip(shape) else Modifier.clip(shape).background(fill))
            .drawBehind {
                val ring = Stroke(28.dp.toPx())
                drawCircle(fg.copy(alpha = 0.10f), 100.dp.toPx(), Offset(size.width + 40.dp.toPx() - 100.dp.toPx(), -60.dp.toPx() + 100.dp.toPx()), style = ring)
                drawCircle(fg.copy(alpha = 0.07f), 90.dp.toPx(), Offset(size.width - 40.dp.toPx() - 90.dp.toPx(), size.height + 90.dp.toPx() - 90.dp.toPx()), style = ring)
            }
            .then(if (onClick != null) Modifier.clickable(src, androidx.compose.foundation.LocalIndication.current, onClick = onClick) else Modifier)
            .clearAndSetSemantics { contentDescription = spoken; if (onClick != null) role = Role.Button }
            .padding(22.dp),
    ) {
        // 200dp card minus 2×22dp padding; grows at large font scales instead of clipping.
        Column(Modifier.fillMaxWidth().heightIn(min = 156.dp), verticalArrangement = Arrangement.SpaceBetween, content = content)
    }
}

fun AccountEntity.last4Label() = number.takeLast(4).ifBlank { null }?.let { "•••• $it" } ?: name

/** A joint card (limitGroup): combined outstanding, owed + EMI, available of the shared limit, and its cards. */
/** A bank bill reads "Pay by <due>"; the app's own estimate reads "Next bill <statement day> · pay by <due>" with "≈". */
@Composable
fun BillRow(b: com.paisaplus.compose.data.NextBill, hidden: Boolean, fg: Color) {
    val dayFmt = java.time.format.DateTimeFormatter.ofPattern("d MMM")
    val day = (b.due ?: b.date).format(dayFmt)
    val amount = moneyOrHidden(b.total.coerceAtLeast(0.0), hidden)
    val pastDue = b.actual && (b.due ?: b.date) < java.time.LocalDate.now()
    if (pastDue && b.minPaid) InfoRow(str(R.string.left_from_x, day), amount, fg, bold = true)
    else if (pastDue) InfoRow(str(R.string.overdue_since_x, day), amount, fg, bold = true)
    else if (b.actual) InfoRow(str(R.string.pay_by_x, day), amount, fg, bold = true)
    else InfoRow(str(R.string.next_bill_x_pay_by_x, b.statementDate.format(dayFmt), day), "≈ $amount", fg)
}

/** One fact on the card: label left, amount right. */
@Composable
private fun InfoRow(label: String, value: String, fg: Color, bold: Boolean = false) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.width(8.dp))
    Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, color = fg, maxLines = 1)
}

/** Limit used as a bar, "available of limit" under it. */
@Composable
private fun LimitBar(used: Double, available: Double, limit: Double, hidden: Boolean, fg: Color, extra: String = "") {
    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(6.dp).clip(CircleShape).background(fg.copy(alpha = 0.22f))) {
        if (!hidden) Box(Modifier.fillMaxWidth((used / limit).toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(fg))
    }
    Text(
        str(R.string.can_spend_x_of_x, moneyOrHidden(available, hidden), money(limit)) + extra, Modifier.padding(top = 6.dp),
        style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun GroupHeroCard(g: CardGroup, hidden: Boolean, modifier: Modifier = Modifier, bill: com.paisaplus.compose.data.NextBill? = null, onClick: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val fg = c.onPrimary
    val u = g.usage
    val spoken = "${g.name}, " + str(R.string.total_outstanding_2) + (if (hidden) str(R.string.amount_hidden) else money(u.used)) +
        (if (hidden) "" else str(R.string.available_x_of_x, money(u.available), money(u.limit)))
    HeroFrame(c.primary, fg, spoken, modifier, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(CardType.CREDIT.icon, null, tint = fg.copy(alpha = 0.9f), modifier = Modifier.size(28.dp))
        }
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(str(R.string.you_owe), style = MaterialTheme.typography.labelLarge, color = fg.copy(alpha = 0.75f))
            AmountText(u.used, style = MaterialTheme.typography.headlineLargeEmphasized, color = fg, hidden = hidden)
            bill?.let { BillRow(it, hidden, fg) }
            if (u.emi > 0) InfoRow(str(R.string.emis_left), moneyOrHidden(u.emi, hidden), fg)
            LimitBar(u.used, u.available, u.limit, hidden, fg)
        }
        // Each card of the group: its network logo (when known) and last 4.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            g.members.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    cardNetwork(m)?.let { NetworkBadge(it, fg.copy(alpha = 0.85f), 10.dp); Spacer(Modifier.width(8.dp)) }
                    Text(m.last4Label(), style = MaterialTheme.typography.bodyMedium.copy(letterSpacing = 1.2.sp), color = fg.copy(alpha = 0.85f), maxLines = 1)
                }
            }
        }
    }
}
