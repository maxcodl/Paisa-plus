package com.paisaplus.compose.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StatementSummaryTest {
    private val zone = ZoneId.of("UTC")
    private fun at(d: LocalDate, hour: Int = 0) = d.atStartOfDay(zone).toInstant().toEpochMilli() + hour * 3_600_000L
    private val card = AccountEntity(7, "Federal RuPay", 0, "Federal", cardType = CardType.CREDIT, creditLimit = 13_000.0, statementDay = 21, dueDay = 9)
    private val nov21 = LocalDate.of(2026, 11, 21)
    private val stmt = StatementEntity(18, 7, at(nov21), at(LocalDate.of(2026, 12, 9)), 13_465.53, 1_826.90, "MANUAL", false)
    private fun spend(d: LocalDate, amount: Double, name: String = "Shop") = ExpenseEntity(name = name, amount = amount, time = at(d, 12), type = TransactionType.EXPENSE, accountId = 7, categoryId = 1)
    private fun credit(d: LocalDate, amount: Double, name: String) = ExpenseEntity(name = name, amount = amount, time = at(d, 12), type = TransactionType.INCOME, accountId = 7, categoryId = 3)

    @Test fun showsWhatIsLeftOfTheBillAndWhatCameAfterIt() {
        val today = LocalDate.of(2026, 12, 18)
        val expenses = listOf(
            spend(nov21, 403.48, "Finance charges"), // on the statement itself
            spend(LocalDate.of(2026, 12, 4), 603.0),
            spend(LocalDate.of(2026, 12, 9), 450.0),
            credit(LocalDate.of(2026, 12, 3), 6_000.0, "Federal Bank"),
            credit(LocalDate.of(2026, 12, 5), 2.0, "Refund"), // not a payment
        )
        val bill = NextBill(LocalDate.of(2026, 12, 9), 7_465.53, 0.0, due = LocalDate.of(2026, 12, 9), minDue = 0.0, actual = true)
        val s = statementSummary(listOf(card), listOf(bill), expenses, listOf(stmt), emptyList(), today, zone)!!
        assertEquals(LocalDate.of(2026, 10, 22), s.from)
        assertEquals(nov21, s.to)
        assertEquals(7_465.53, s.stillToPay, 0.001)
        assertEquals(LocalDate.of(2026, 12, 9), s.due)
        assertEquals(1_053.0, s.notBilled, 0.001)
        assertEquals(LocalDate.of(2026, 12, 21), s.closes)
        assertEquals(6_000.0, s.paidSince, 0.001)
    }

    @Test fun aPaidBillLeavesNothingToPayAndAnEmiPurchaseIsNotUnbilledSpend() {
        val watch = LoanEntity(12, "Casio Watch EMI", LoanKind.EMI, "Federal RuPay", 918.5, 9, 0, 7_710.09, at(LocalDate.of(2027, 1, 5)), autoPost = true, dueDay = 5, charged = true)
        val s = statementSummary(listOf(card), listOf(NextBill(LocalDate.of(2026, 12, 21), 900.0, 0.0)), listOf(spend(LocalDate.of(2026, 12, 8), 7_710.12)), listOf(stmt), listOf(watch), LocalDate.of(2026, 12, 18), zone)!!
        assertEquals(0.0, s.stillToPay, 0.001)
        assertEquals(0.0, s.notBilled, 0.001)
    }

    @Test fun noStatementYetMeansNoBlock() {
        assertNull(statementSummary(listOf(card), emptyList(), emptyList(), emptyList(), emptyList(), LocalDate.of(2026, 12, 18), zone))
    }
}
