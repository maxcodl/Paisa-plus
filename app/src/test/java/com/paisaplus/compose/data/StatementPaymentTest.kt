package com.paisaplus.compose.data

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementPaymentTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 11, 1)
    private fun at(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    private fun card(id: Long, group: String? = "G") = AccountEntity(id, "C$id", 0, "B", cardType = CardType.CREDIT, limitGroup = group, statementDay = 20, dueDay = 7)
    private fun stmt(acc: Long, total: Double, min: Double) =
        StatementEntity(accountId = acc, statementDate = at(LocalDate.of(2026, 10, 20)), dueDate = at(LocalDate.of(2026, 11, 7)), total = total, minDue = min, source = "MANUAL")
    private fun pay(acc: Long, amt: Double, d: LocalDate) =
        ExpenseEntity(name = "p", amount = amt, time = at(d), type = TransactionType.INCOME, accountId = acc, categoryId = 1)

    @Test fun partPaymentLowersBillAndMinimum() {
        val a = card(1, null)
        val b = nextBill(a, listOf(pay(1, 770.0, LocalDate.of(2026, 10, 30))), emptyList(), today, zone, listOf(stmt(1, 15_393.60, 770.0)), listOf(a))!!
        assertTrue(b.actual); assertEquals(14_623.60, b.total, 0.001); assertEquals(0.0, b.minDue, 0.0)
    }

    @Test fun groupPaymentOnEitherCardCountsOnce() {
        val a = card(1); val c = card(2)
        val st = listOf(stmt(1, 15_393.60, 770.0), stmt(2, 0.0, 0.0))
        val full = listOf(pay(2, 15_393.60, LocalDate.of(2026, 11, 1))) // paid on the other card
        val billA = nextBill(a, full, emptyList(), today, zone, st, listOf(a, c))!!
        assertTrue(!billA.actual) // settled: back to the next cycle's estimate
        val half = listOf(pay(2, 5_000.0, LocalDate.of(2026, 11, 1)))
        assertEquals(10_393.60, nextBill(a, half, emptyList(), today, zone, st, listOf(a, c))!!.total, 0.001)
    }

    private fun buy(acc: Long, amt: Double, d: LocalDate) =
        ExpenseEntity(name = "x", amount = amt, time = at(d), type = TransactionType.EXPENSE, accountId = acc, categoryId = 1)
    private fun emi(charged: Boolean, nextDue: LocalDate) =
        LoanEntity(1, "L", LoanKind.EMI, "C1", 2_179.77, 3, 0, 6_327.23, at(nextDue), true, 1, charged = charged)

    @Test fun purchaseOnCardIsBilledAsInstallmentsNotAsPurchase() {
        val a = card(1, null).copy(statementDay = null, dueDay = null)
        val buds = buy(1, 6_327.23, LocalDate.of(2026, 11, 1)); val tea = buy(1, 100.0, LocalDate.of(2026, 11, 2))
        // purchase month: first installment not due yet, so the cycle bills only the other usage
        assertEquals(100.0, nextBill(a, listOf(buds, tea), listOf(emi(true, LocalDate.of(2026, 12, 1))), today, zone)!!.total, 0.001)
        // a month later the installment is due and counted though nothing was posted for it
        val dec = LocalDate.of(2026, 12, 5)
        assertEquals(2_179.77, nextBill(a, listOf(buds), listOf(emi(true, LocalDate.of(2026, 12, 1))), dec, zone)!!.emi, 0.001)
    }

    @Test fun usageCountsUnbilledPrincipalOnly() {
        val a = card(1, null).copy(creditLimit = 50_000.0, amount = -40_000.0)
        assertEquals(6_327.23, creditUsage(a, listOf(a), listOf(emi(false, LocalDate.of(2026, 12, 1)).copy(principal = 6_327.23)))!!.emi, 0.001)
    }

    @Test fun enteredStatementBeatsAnSmsOne() {
        val a = card(1, null)
        val sms = stmt(1, 9_999.0, 0.0).copy(source = "SMS", statementDate = at(LocalDate.of(2026, 10, 25)))
        assertEquals(15_393.60, nextBill(a, emptyList(), emptyList(), today, zone, listOf(sms, stmt(1, 15_393.60, 770.0)), listOf(a))!!.total, 0.001)
    }

    @Test fun refundDoesNotPayTheBill() {
        val a = card(1, null)
        val refund = pay(1, 500.0, LocalDate.of(2026, 10, 30)).copy(name = "Amazon Refund")
        assertEquals(15_393.60, nextBill(a, listOf(refund), emptyList(), today, zone, listOf(stmt(1, 15_393.60, 770.0)), listOf(a))!!.total, 0.001)
    }

    /** Statement on the 5th, payment by the 25th: the card once showed "Next bill · 25 Jan". */
    @Test fun nextBillHasItsStatementDayAndItsPaymentDay() {
        val on24 = LocalDate.of(2026, 12, 24)
        fun bill(statementDay: Int, dueDay: Int) = nextBill(card(1, null).copy(statementDay = statementDay, dueDay = dueDay), emptyList(), emptyList(), on24, zone)!!.let { it.statementDate to it.due }
        assertEquals(LocalDate.of(2027, 1, 5) to LocalDate.of(2027, 1, 25), bill(5, 25))
        assertEquals(LocalDate.of(2027, 1, 1) to LocalDate.of(2027, 1, 5), bill(1, 5))
        assertEquals(LocalDate.of(2026, 12, 28) to LocalDate.of(2027, 1, 15), bill(28, 15))
    }
}
