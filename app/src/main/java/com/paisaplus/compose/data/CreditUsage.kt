package com.paisaplus.compose.data

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class CreditUsage(val limit: Double, val owed: Double, val emi: Double, val shared: List<AccountEntity>) {
    val used get() = owed + emi // = total outstanding of the group
    val available get() = limit - used
}

/**
 * Cards sharing a limitGroup (case/space-insensitive) share one limit = max limit in the group.
 * Used = sum owed across the group + remaining installments of EMIs booked on any group card.
 */
fun creditUsage(a: AccountEntity, all: List<AccountEntity>, loans: List<LoanEntity>): CreditUsage? {
    if (a.cardType != CardType.CREDIT) return null
    val group = a.limitGroup?.trim()?.lowercase().orEmpty()
    val members = if (group.isEmpty()) listOf(a)
    else all.filter { it.cardType == CardType.CREDIT && it.limitGroup?.trim()?.lowercase() == group }
    val limit = members.maxOf { it.creditLimit ?: 0.0 }
    if (limit <= 0) return null
    val names = members.map { it.name.lowercase() }.toSet()
    val emi = loans.filter { it.kind == LoanKind.EMI && !it.charged && it.account.lowercase() in names }.sumOf { it.owedOnCard }
    return CreditUsage(limit, members.sumOf { -it.amount }, emi, members.filter { it.id != a.id })
}

/**
 * [date] = last day of the cycle (estimate) or due date (bank statement). [statementDate] = the day the bill comes out. [due] = payment due date when known.
 * [actual] = [charges] is the bank's statement total, not an estimate. [estimate] = what the app computed for the same cycle.
 */
data class NextBill(
    val date: LocalDate, val charges: Double, val emi: Double,
    val due: LocalDate? = null, val minDue: Double = 0.0, val actual: Boolean = false, val estimate: Double = charges + emi, val statementDate: LocalDate = date,
    val minPaid: Boolean = false, // payments reached the statement's minimum due, so the rest can carry over without being late
) {
    val total get() = charges + emi
}

/**
 * One bill for a group of cards sharing a limit: usage summed, earliest date and due date. A statement owed on any card is
 * the bill (the others' estimates are next cycle's), so then only those are combined; else every card's estimate.
 */
fun combineBills(all: List<NextBill>): NextBill? {
    val bills = all.filter { it.actual }.ifEmpty { all }
    val f = bills.minByOrNull { it.date } ?: return null
    return NextBill(f.date, bills.sumOf { it.total }, 0.0, bills.mapNotNull { it.due }.minOrNull(), bills.sumOf { it.minDue }, bills.all { it.actual }, bills.sumOf { it.estimate }, f.statementDate, bills.all { it.minPaid })
}

/** Credits that are not bill payments: refunds, cashback, waivers, reversals. */
internal val refundLike = Regex("refund|cashback|waiver|revers|adjustment|reward", RegexOption.IGNORE_CASE)

/** Day [day] of [ym], clamped to the month's length (31st in February = 28th/29th). */
fun clampDay(ym: YearMonth, day: Int): LocalDate = ym.atDay(day.coerceIn(1, ym.lengthOfMonth()))

/**
 * Next statement on [a]'s statement day (clamped to month length); null when no statement day and no open bank statement.
 * Statement day defaults to month end. charges = this cycle's full usage: every expense (EMI category included) after the last statement day, payments not netted.
 * emi = monthly emi of each open auto-post EMI loan on this card whose nextDue is on or before the next
 * statement date. AutoPoster advances nextDue past every installment it posts, so nextDue is always the
 * first unposted one: each installment counts once, as a charge or as upcoming EMI.
 * Imported loans (autoPost = false) are never posted or advanced here; their installments count only as charges.
 * An unpaid bank [statements] entry (not yet covered by payments after its date) replaces the estimate with the real amount.
 */
/** Last day of a card's cycle. A statement on the 1st bills the whole previous month (1st to month end), so it closes on the last day. */
fun cycleDay(a: AccountEntity): Int = a.statementDay?.takeIf { it != 1 } ?: 31

fun nextBill(
    a: AccountEntity, expenses: List<ExpenseEntity>, loans: List<LoanEntity>, today: LocalDate, zone: ZoneId,
    statements: List<StatementEntity> = emptyList(), all: List<AccountEntity> = emptyList(),
): NextBill? {
    fun millis(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    fun date(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    // No statement day set: the cycle is the calendar month (statement on its last day).
    val est = cycleDay(a).let { day ->
        fun on(ym: YearMonth) = clampDay(ym, day)
        val next = on(YearMonth.from(today)).takeIf { it >= today } ?: on(YearMonth.from(today).plusMonths(1))
        val after = millis(on(YearMonth.from(next).minusMonths(1)).plusDays(1))
        val dueBy = millis(next.plusDays(1))
        val cycle = expenses.filter { it.accountId == a.id && it.time >= after && it.type == TransactionType.EXPENSE }
        val inCycle = loans.filter { it.kind == LoanKind.EMI && it.autoPost && !it.closed && it.account.equals(a.name, ignoreCase = true) && it.nextDue < dueBy }
        // A purchase already on the card is billed as installments, not as the purchase itself: swap it for this cycle's installment.
        val charges = cycle.sumOf { it.amount } - chargedPurchases(loans, setOf(a.name), cycle)
        val emi = inCycle.sumOf { it.emi }
        val due = a.dueDay?.let { d -> clampDay(YearMonth.from(next).let { ym -> if (d > next.dayOfMonth) ym else ym.plusMonths(1) }, d) } ?: next.plusDays(20)
        // Billed on the statement day itself; a cycle closed at month end for a statement on the 1st is billed the day after.
        NextBill(next, charges, emi, due = due, statementDate = if (a.statementDay == 1) next.plusDays(1) else next)
    }
    // An unpaid statement stays open past its due date (overdue is still owed) until payments after it cover it.
    fun openOf(c: AccountEntity) = statements.filter { it.accountId == c.id && !it.paid }
        .maxWithOrNull(compareBy<StatementEntity>({ YearMonth.from(date(it.dueDate)) }, { it.source != "AUTO" }, { it.source == "MANUAL" }))
    val open = openOf(a)
    // Payments into any card of the limit group go toward the group's statements, handed out card by card (by id) so none is counted twice.
    val peers = (groupKey(a)?.let { k -> all.filter { it.cardType == CardType.CREDIT && groupKey(it) == k }.sortedBy { it.id } } ?: emptyList()).ifEmpty { listOf(a) }
    var paidOff = 0.0
    var groupPaid = 0.0
    var groupMin = 0.0
    if (open != null) {
        var used = 0.0
        for (p in peers) {
            val sp = openOf(p) ?: continue
            val pool = expenses.filter { e -> e.type == TransactionType.INCOME && e.time >= sp.statementDate && peers.any { it.id == e.accountId } && !refundLike.containsMatchIn(e.name) }.sumOf { it.amount }
            groupPaid = maxOf(groupPaid, pool)
            groupMin += sp.minDue
            val share = minOf(sp.total, maxOf(0.0, pool - used))
            used += share
            if (p.id == a.id) paidOff = share
        }
    }
    val left = open?.let { it.total - paidOff }
    // Settled (to within 1%): back to the next cycle's estimate. A part payment lowers the bill and its minimum.
    if (open == null || open.total > 0 && left!! <= maxOf(1.0, open.total * 0.01)) return est
    // The minimum is one for the whole shared limit: a payment on either card covers it.
    val minPaid = groupMin > 0 && groupPaid + 0.5 >= groupMin
    return NextBill(date(open.dueDate), left!!, 0.0, due = date(open.dueDate), minDue = if (minPaid) 0.0 else maxOf(0.0, open.minDue - paidOff), actual = true, estimate = est?.total ?: open.total, statementDate = date(open.statementDate), minPaid = minPaid)
}

/** The full purchases in [charges] that open card EMIs ("already on the card") on [cards] bill as installments instead. */
private fun chargedPurchases(loans: List<LoanEntity>, cards: Set<String>, charges: List<ExpenseEntity>): Double =
    loans.filter { l -> l.kind == LoanKind.EMI && l.charged && !l.closed && l.principal > 0 && cards.any { it.equals(l.account, ignoreCase = true) } }
        .sumOf { l -> charges.filter { it.amount in l.principal * 0.98..l.principal * 1.02 }.minByOrNull { kotlin.math.abs(it.amount - l.principal) }?.amount ?: 0.0 }

/**
 * A card's (or shared-limit group's) position against its last statement, as the bank app shows it.
 * [stillToPay]: what's left of the open bills after payments; [notBilled]: spends since the statement date, closing on [closes];
 * [paidSince]: payments in since the statement date (refunds and cashback aren't payments).
 */
data class StatementSummary(
    val from: LocalDate, val to: LocalDate, val stillToPay: Double, val due: LocalDate?, val minDue: Double,
    val notBilled: Double, val closes: LocalDate, val paidSince: Double,
)

/** [bills]: each card's [nextBill]; null when no card has a statement yet. */
fun statementSummary(
    cards: List<AccountEntity>, bills: List<NextBill>, expenses: List<ExpenseEntity>, statements: List<StatementEntity>,
    loans: List<LoanEntity>, today: LocalDate, zone: ZoneId,
): StatementSummary? {
    if (cards.isEmpty()) return null
    val ids = cards.map { it.id }.toSet()
    fun date(ms: Long) = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun millis(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    val last = statements.filter { it.accountId in ids && date(it.statementDate) <= today }.maxOfOrNull { date(it.statementDate) } ?: return null
    val day = cycleDay(cards.first())
    val closes = generateSequence(YearMonth.from(last)) { it.plusMonths(1) }.map { clampDay(it, day) }.first { it > last && it >= today }
    val unbilled = expenses.filter { it.accountId in ids && it.type == TransactionType.EXPENSE && it.time >= millis(last.plusDays(1)) }
    val open = bills.filter { it.actual }
    return StatementSummary(
        from = clampDay(YearMonth.from(last).minusMonths(1), day).plusDays(1), to = last,
        stillToPay = open.sumOf { it.total }, due = open.mapNotNull { it.due }.minOrNull(), minDue = open.sumOf { it.minDue },
        notBilled = unbilled.sumOf { it.amount } - chargedPurchases(loans, cards.map { it.name }.toSet(), unbilled),
        closes = closes,
        paidSince = expenses.filter { it.accountId in ids && it.type == TransactionType.INCOME && it.time >= millis(last) && !refundLike.containsMatchIn(it.name) }.sumOf { it.amount },
    )
}

/**
 * An EMI loan's installments are charged to the card month by month, so the purchase itself must not be on the card too.
 * Returns the charge that looks like the full purchase (about the loan's total, not one of its installments), else null.
 */
fun likelyPurchase(l: LoanEntity, accountId: Long, expenses: List<ExpenseEntity>): ExpenseEntity? {
    if (l.kind != LoanKind.EMI || l.charged || l.closed || l.tenure <= 0) return null
    val total = if (l.principal > 0) l.principal else l.emi * l.tenure
    // The purchase predates the first installment by weeks, not years.
    val since = l.nextDue - (l.paid + 4) * 31L * 86_400_000
    return expenses.filter {
        it.accountId == accountId && it.time >= since && it.type == TransactionType.EXPENSE && !it.name.startsWith("${l.name} ", true) && !it.name.equals(l.name, true) &&
            it.amount in total * 0.8..total * 1.05
    }.minByOrNull { kotlin.math.abs(it.amount - total) }
}
