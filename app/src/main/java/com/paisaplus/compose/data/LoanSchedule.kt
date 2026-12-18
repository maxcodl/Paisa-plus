package com.paisaplus.compose.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** One payment in a lender's repayment schedule, saved in [LoanEntity.schedule]. */
data class ScheduleRow(val no: Int, val due: LocalDate, val emi: Double, val principal: Double, val interest: Double, val closing: Double)

fun decodeSchedule(s: String): List<ScheduleRow> = if (s.isBlank()) emptyList() else s.lines().map { line ->
    val c = line.split(',')
    ScheduleRow(c[0].toInt(), LocalDate.parse(c[1]), c[2].toDouble(), c[3].toDouble(), c[4].toDouble(), c[5].toDouble())
}

private fun encodeSchedule(rows: List<ScheduleRow>) = rows.joinToString("\n") { "${it.no},${it.due},${it.emi},${it.principal},${it.interest},${it.closing}" }

/** [badRow]: the first row that can't be read or doesn't add up; nothing should be saved then. */
data class ParsedSchedule(val rows: List<ScheduleRow>, val badRow: Int? = null)

/**
 * Pasted CSV: installment_no,due_date,emi,principal,interest,closing_principal. Lines not starting with a number (header, code fence) are skipped,
 * and so are zero rows, which aren't payments. Each row must add up and follow the last, and the last must clear the loan, so a misread or cut-off paste is refused.
 */
fun parseScheduleCsv(text: String, zone: ZoneId = ZoneId.systemDefault()): ParsedSchedule {
    val rows = mutableListOf<ScheduleRow>()
    for (cells in csvTable(text)) {
        val no = cells[0].trim().toIntOrNull() ?: continue
        val amounts = cells.drop(2).map { it.replace(",", "").trim().toDoubleOrNull() }
        val due = cells.getOrNull(1)?.let { parseCsvDate(it, zone) }?.toLocalDate()
        if (due == null || amounts.size != 4 || amounts.any { it == null }) return ParsedSchedule(emptyList(), no)
        if (amounts[0]!! > 0) rows += ScheduleRow(no, due, amounts[0]!!, amounts[1]!!, amounts[2]!!, amounts[3]!!)
    }
    val bad = rows.indices.firstOrNull { i ->
        val r = rows[i]
        abs(r.principal + r.interest - r.emi) > 1 || i > 0 && (r.due <= rows[i - 1].due || abs(rows[i - 1].closing - r.principal - r.closing) > 1) || i == rows.lastIndex && r.closing > 1
    }
    return ParsedSchedule(rows, bad?.let { rows[it].no })
}

/** The loan following [rows]: every row due before [LoanEntity.nextDue] counts as paid. */
fun LoanEntity.withSchedule(rows: List<ScheduleRow>, zone: ZoneId = ZoneId.systemDefault()): LoanEntity {
    val next = Instant.ofEpochMilli(nextDue).atZone(zone).toLocalDate()
    return copy(schedule = encodeSchedule(rows), tenure = rows.size, paid = rows.count { it.due < next }, principal = rows.first().closing + rows.first().principal)
}

/**
 * Loans whose next installments have a matching debit in the ledger, moved past them. Without this, a bank-debited loan's
 * position never advances, and auto-post adds the installment again next to the bank alert's entry.
 * Without a schedule, the installment is due on [LoanEntity.nextDue].
 */
fun ledgerPaid(loans: List<LoanEntity>, accounts: List<AccountEntity>, expenses: List<ExpenseEntity>, zone: ZoneId, aliases: List<com.paisaplus.compose.messages.PayeeAliasEntity> = emptyList()): List<LoanEntity> =
    loans.filter { !it.charged }.mapNotNull { l ->
        val acc = accounts.firstOrNull { it.name.equals(l.account, true) }?.id
        val debits = installmentsOf(l, expenses, acc, aliases)
        var cur = l
        while (!cur.closed) {
            val due = if (cur.schedule.isBlank()) Instant.ofEpochMilli(cur.nextDue).atZone(zone).toLocalDate() else cur.rows.getOrNull(cur.paid)?.due ?: break
            val lo = due.minusDays(5).atStartOfDay(zone).toInstant().toEpochMilli(); val hi = due.plusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
            if (debits.none { it.time in lo until hi }) break
            cur = cur.afterInstallment(zone)
        }
        cur.takeIf { it != l }
    }
