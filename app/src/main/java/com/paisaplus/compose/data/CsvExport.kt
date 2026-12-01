package com.paisaplus.compose.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val csvWhen = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

private fun csvCell(s: String?): String {
    val t = s.orEmpty()
    return if (t.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + t.replace("\"", "\"\"") + "\"" else t
}

private fun num(d: Double) = d.toBigDecimal().stripTrailingZeros().toPlainString()

/**
 * Every transaction, oldest first, in the import format ([CSV_HEADER], so the file can be imported again) plus a
 * trailing note column the importer ignores. The date carries the time of day. Installments of [loans] carry the
 * loan's name, type and "n/N" (found the way the app finds them: by name, on the loan's own card or account).
 */
fun csvExport(expenses: List<ExpenseEntity>, accounts: List<AccountEntity>, categories: List<CategoryEntity>, loans: List<LoanEntity> = emptyList(), zone: ZoneId = ZoneId.systemDefault(), aliases: List<com.paisaplus.compose.messages.PayeeAliasEntity> = emptyList()): String {
    val acc = accounts.associateBy { it.id }
    val cat = categories.associate { it.id to it.name }
    val byName = accounts.associateBy { it.name.lowercase() }
    // expense id -> (loan, installment number or null)
    val ofLoan = HashMap<Long, Pair<LoanEntity, Int?>>()
    for (l in loans) {
        val rows = installmentsOf(l, expenses, byName[l.account.lowercase()]?.id, aliases).sortedWith(compareBy({ it.time }, { it.id }))
        // Installments before the app tracked this loan aren't in the list: number from what's been paid.
        val first = if (l.tenure > 0) maxOf(1, l.paid - rows.size + 1) else 0
        rows.forEachIndexed { i, e -> ofLoan.putIfAbsent(e.id, l to (if (l.tenure > 0) first + i else null)) }
    }
    val sb = StringBuilder("$CSV_HEADER,note\n")
    for (e in expenses.sortedWith(compareBy({ it.time }, { it.id }))) {
        val a = acc[e.accountId]
        val credit = a?.cardType == CardType.CREDIT
        val loan = ofLoan[e.id]
        val cells = listOf(
            Instant.ofEpochMilli(e.time).atZone(zone).format(csvWhen),
            e.name,
            num(e.amount),
            e.type.name.lowercase(),
            cat[e.categoryId].orEmpty(),
            a?.name.orEmpty(),
            a?.bankName.orEmpty(),
            a?.cardType?.name?.lowercase().orEmpty(),
            if (credit) a?.creditLimit?.let(::num).orEmpty() else "",
            if (credit) a?.limitGroup.orEmpty() else "",
            loan?.first?.name.orEmpty(),
            loan?.first?.kind?.name?.lowercase().orEmpty(),
            loan?.second?.let { n -> "$n/${loan.first.tenure}" }.orEmpty(),
            e.method?.let { if (it == PaymentMethod.BANK_APP.name) "bank app" else it.lowercase() }.orEmpty(),
            e.upiApp?.lowercase().orEmpty(),
            e.note.orEmpty(),
        )
        sb.append(cells.joinToString(",") { csvCell(it) }).append('\n')
    }
    return sb.toString()
}

const val LOANS_CSV_HEADER = "name,label,kind,account,emi,tenure,paid,principal,next_due,due_day,auto_post,charged,remind_days,account_no"

/** Every loan and card EMI with all its settings, one row each: [parseLoansCsv] reads it back exactly. */
fun loansCsv(loans: List<LoanEntity>, zone: ZoneId = ZoneId.systemDefault()): String {
    val sb = StringBuilder("$LOANS_CSV_HEADER\n")
    for (l in loans.sortedBy { it.id }) {
        val cells = listOf(
            l.name, l.label, l.kind.name.lowercase(), l.account, num(l.emi), l.tenure.toString(), l.paid.toString(), num(l.principal),
            Instant.ofEpochMilli(l.nextDue).atZone(zone).format(csvWhen), l.dueDay.toString(), l.autoPost.toString(), l.charged.toString(),
            l.remindDays.toString(), l.accountNo,
        )
        sb.append(cells.joinToString(",") { csvCell(it) }).append('\n')
    }
    return sb.toString()
}

data class ParsedLoans(val loans: List<LoanEntity>, val errors: List<String>)

/** Reads [loansCsv]. Only name, kind, account and emi are required; the rest default (auto-post off, 3 reminder days). */
fun parseLoansCsv(text: String, zone: ZoneId = ZoneId.systemDefault()): ParsedLoans {
    val table = csvTable(text)
    if (table.isEmpty()) return ParsedLoans(emptyList(), listOf("File is empty"))
    val index = HashMap<String, Int>()
    table.first().forEachIndexed { i, h -> index.putIfAbsent(h.trim().lowercase().replace(' ', '_'), i) }
    val missing = listOf("name", "kind", "account", "emi").filter { it !in index }
    if (missing.isNotEmpty()) return ParsedLoans(emptyList(), listOf("Missing columns: ${missing.joinToString(", ")}"))
    fun cell(row: List<String>, col: String) = index[col]?.let { row.getOrNull(it) }?.trim().orEmpty()
    fun flag(s: String, default: Boolean) = when (s.lowercase()) { "true", "1", "yes" -> true; "false", "0", "no" -> false; else -> default }
    val loans = mutableListOf<LoanEntity>()
    val errors = mutableListOf<String>()
    for (r in 1 until table.size) {
        val row = table[r]
        if (row.all { it.isBlank() }) continue
        val line = r + 1
        val emi = cell(row, "emi").replace(",", "").toDoubleOrNull()
        val kind = when (cell(row, "kind").lowercase()) { "loan" -> LoanKind.LOAN; "emi" -> LoanKind.EMI; else -> null }
        when {
            cell(row, "name").isEmpty() || cell(row, "account").isEmpty() -> errors += "Line $line: name/account required"
            kind == null -> errors += "Line $line: kind must be loan or emi"
            emi == null || emi <= 0 -> errors += "Line $line: bad emi \"${cell(row, "emi")}\""
            else -> loans += LoanEntity(
                name = cell(row, "name"), kind = kind, account = cell(row, "account"), emi = emi,
                tenure = cell(row, "tenure").toIntOrNull()?.coerceAtLeast(0) ?: 0,
                paid = cell(row, "paid").toIntOrNull()?.coerceAtLeast(0) ?: 0,
                principal = cell(row, "principal").replace(",", "").toDoubleOrNull() ?: 0.0,
                nextDue = (parseCsvDate(cell(row, "next_due"), zone) ?: java.time.LocalDateTime.now()).atZone(zone).toInstant().toEpochMilli(),
                autoPost = flag(cell(row, "auto_post"), false),
                dueDay = cell(row, "due_day").toIntOrNull()?.coerceIn(0, 31) ?: 0,
                label = cell(row, "label"),
                charged = flag(cell(row, "charged"), false),
                remindDays = cell(row, "remind_days").toIntOrNull()?.coerceIn(0, 30) ?: 3,
                accountNo = cell(row, "account_no"),
            )
        }
    }
    return ParsedLoans(loans, errors)
}
