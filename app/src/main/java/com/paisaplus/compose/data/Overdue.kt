package com.paisaplus.compose.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Installments posted for [l]: auto-posted ones are named "<name> <Loan|EMI> n/N"; imports may carry the bare name.
 * A renamed installment still counts: under a name in [aliases] that was the loan's bank name, or, on a bank loan, under the loan's own label.
 */
fun installmentsOf(l: LoanEntity, expenses: List<ExpenseEntity>, accountId: Long?, aliases: List<com.paisaplus.compose.messages.PayeeAliasEntity> = emptyList()): List<ExpenseEntity> {
    // Bank texts often drop the account digits ("ICICI Personal Loan EMI" for "ICICI Personal Loan 25863").
    val base = l.name.replace(Regex("""[\s\d*]+$"""), "").trim()
    val shortened = Regex("^" + Regex.escape(base) + """\s+(EMI|Loan)""", RegexOption.IGNORE_CASE)
    // A loan named after its own card: the bare name is just every spend on that card, not an installment.
    fun bankName(name: String) = name.equals(l.name, true) && !l.name.equals(l.account, true) || name.startsWith("${l.name} ${l.category} ", true) || base.length >= 4 && shortened.containsMatchIn(name)
    val renamed = aliases.filter { bankName(it.alias) }.map { it.name.lowercase() } + listOfNotNull(l.label.takeIf { l.kind == LoanKind.LOAN && it.isNotBlank() }?.lowercase())
    return expenses.filter {
        // Only on the loan's own card/account: a card named like the loan would otherwise pull in every bill payment made to it.
        (accountId == null || it.accountId == accountId) && it.type == TransactionType.EXPENSE && (bankName(it.name) || it.name.lowercase() in renamed)
    }
}

/**
 * Display only: a card EMI is settled by bill payments that may also cover other spends, so which one paid it is a best guess.
 * Payments must be big enough for one installment. Installments billed as their own charge get the first payment after each charge;
 * a charged EMI has no such rows, so it gets the newest payments, at most one per installment marked paid.
 */
fun billPaymentsOf(l: LoanEntity, expenses: List<ExpenseEntity>, cardId: Long, aliases: List<com.paisaplus.compose.messages.PayeeAliasEntity> = emptyList()): List<ExpenseEntity> {
    val payments = expenses.filter { it.accountId == cardId && it.type == TransactionType.INCOME && it.amount >= l.emi && !refundLike.containsMatchIn(it.name) }
        .sortedByDescending { it.time }
    if (l.charged) return payments.take(l.paid)
    return installmentsOf(l, expenses, cardId, aliases).mapNotNull { c -> payments.lastOrNull { it.time > c.time } }.distinctBy { it.id }.sortedByDescending { it.time }
}

/** Days after a due date that a missed payment is still flagged. */
const val OVERDUE_DAYS = 3

/** A card bill that was due in the last [OVERDUE_DAYS] days and isn't covered by payments (usage and EMI are one bill, so one payment settles it). */
fun overdueCards(accounts: List<AccountEntity>, expenses: List<ExpenseEntity>, loans: List<LoanEntity>, statements: List<StatementEntity>, today: LocalDate, zone: ZoneId): List<Pair<AccountEntity, NextBill>> =
    accounts.filter { it.cardType == CardType.CREDIT }.mapNotNull { c ->
        val due = statements.filter { it.accountId == c.id && !it.paid }.maxOfOrNull { it.dueDate }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: return@mapNotNull null
        if (today <= due || today > due.plusDays(OVERDUE_DAYS.toLong())) return@mapNotNull null
        nextBill(c, expenses, loans, due, zone, statements, accounts)?.takeIf { it.actual && it.total > 0 && !it.minPaid }?.let { c to it }
    }

/** Bank loans whose bank debit isn't in the ledger: due in the last [OVERDUE_DAYS] days with no installment within 5 days of the date. Loans the app posts itself, and card EMIs, are not checked. */
fun missedLoans(loans: List<LoanEntity>, accounts: List<AccountEntity>, expenses: List<ExpenseEntity>, today: LocalDate, zone: ZoneId, aliases: List<com.paisaplus.compose.messages.PayeeAliasEntity> = emptyList()): List<Pair<LoanEntity, LocalDate>> =
    loans.filter { !it.closed && !it.charged && !it.autoPost && it.kind == LoanKind.LOAN }.mapNotNull { l ->
        val due = Instant.ofEpochMilli(l.nextDue).atZone(zone).toLocalDate()
        if (today <= due || today > due.plusDays(OVERDUE_DAYS.toLong())) return@mapNotNull null
        val acc = accounts.firstOrNull { it.name.equals(l.account, true) }?.id
        val lo = due.minusDays(5).atStartOfDay(zone).toInstant().toEpochMilli(); val hi = due.plusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        if (installmentsOf(l, expenses, acc, aliases).any { it.time in lo until hi }) null else l to due
    }

/**
 * Card EMIs marked "purchase already on the card", advanced by every installment whose statement has been paid enough:
 * payments into the card (or its limit group) since that statement's date must reach its minimum due and the installments in it.
 * A smaller payment, like a top-up to free some limit, leaves the installment unpaid.
 */
fun paidCardEmis(accounts: List<AccountEntity>, expenses: List<ExpenseEntity>, loans: List<LoanEntity>, statements: List<StatementEntity>, zone: ZoneId): List<LoanEntity> {
    fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val out = mutableListOf<LoanEntity>()
    for (c in accounts.filter { it.cardType == CardType.CREDIT }) {
        val peers = (groupKey(c)?.let { k -> accounts.filter { it.cardType == CardType.CREDIT && groupKey(it) == k } } ?: emptyList()).ifEmpty { listOf(c) }
        val mine = loans.filter { it.kind == LoanKind.EMI && it.charged && it.autoPost && !it.closed && it.account.equals(c.name, ignoreCase = true) }
        for (loan in mine) {
            var cur = loan
            var guard = 0
            while (!cur.closed && guard++ < 12) {
                val due = date(cur.nextDue)
                val st = statements.filter { it.accountId == c.id && date(it.statementDate) >= due }.minByOrNull { it.statementDate } ?: break
                val inBill = mine.filter { date(it.nextDue) <= date(st.statementDate) }.sumOf { it.emi }
                val need = maxOf(st.minDue, inBill)
                val paid = expenses.filter { e -> e.type == TransactionType.INCOME && e.time >= st.statementDate && peers.any { it.id == e.accountId } && !refundLike.containsMatchIn(e.name) }.sumOf { it.amount }
                if (need <= 0.0 || paid + 0.5 < need) break
                cur = cur.afterInstallment(zone)
            }
            if (cur != loan) out += cur
        }
    }
    return out
}

/** Saves [paidCardEmis]. */
suspend fun PaisaDatabase.settleCardEmis(zone: ZoneId = ZoneId.systemDefault()) {
    paidCardEmis(accounts().list(), expenses().list(), loans().list(), statements().list(), zone).forEach { loans().upsert(it) }
}
