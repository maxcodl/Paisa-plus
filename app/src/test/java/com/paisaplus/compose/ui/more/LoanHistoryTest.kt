package com.paisaplus.compose.ui.more

import com.paisaplus.compose.data.ExpenseEntity
import com.paisaplus.compose.data.LoanEntity
import com.paisaplus.compose.data.LoanKind
import com.paisaplus.compose.data.TransactionType
import com.paisaplus.compose.data.afterInstallment
import com.paisaplus.compose.data.billPaymentsOf
import com.paisaplus.compose.data.dueThisMonth
import com.paisaplus.compose.data.installmentsOf
import org.junit.Assert.assertEquals
import org.junit.Test

class LoanHistoryTest {
    private fun tx(id: Long, name: String, acc: Long = 3, type: TransactionType = TransactionType.EXPENSE) =
        ExpenseEntity(id, name, 4401.0, 0L, type, acc, 1)
    private fun loan(name: String) = LoanEntity(1, name, LoanKind.LOAN, "ICICI Savings", 4401.0, 36, 2, 0.0, 0L)

    @Test fun renamedInstallmentsStayInTheHistory() {
        val bike = loan("Axis Loan").copy(label = "Bike loan")
        val other = com.paisaplus.compose.messages.PayeeAliasEntity("axis", "Axis Loan EMI", "My Bike")
        val all = listOf(tx(1, "Bike Loan"), tx(2, "My Bike"), tx(3, "Bike loan", acc = 9), tx(4, "Zepto"))
        assertEquals(listOf(1L), installmentsOf(bike, all, 3).map { it.id })
        assertEquals(listOf(1L, 2L), installmentsOf(bike, all, 3, listOf(other)).map { it.id })
        // An alias of something else, or a card EMI's label (its purchase has the same name), doesn't count.
        assertEquals(listOf(1L), installmentsOf(bike, all, 3, listOf(other.copy(alias = "Zomato"))).map { it.id })
        assertEquals(emptyList<Long>(), installmentsOf(bike.copy(kind = LoanKind.EMI), all, 3).map { it.id })
    }

    @Test fun bankTextWithoutAccountDigitsMatches() {
        val all = listOf(tx(1, "ICICI Personal Loan EMI"), tx(2, "ICICI Personal Loan Disbursal", type = TransactionType.INCOME), tx(3, "ICICI Personal Loan EMI", acc = 9), tx(4, "Zepto"))
        assertEquals(listOf(1L), installmentsOf(loan("ICICI Personal Loan 25863"), all, 3).map { it.id })
        assertEquals(listOf(5L), installmentsOf(loan("Axis Loan"), listOf(tx(5, "Axis Loan EMI")), 3).map { it.id })
    }

    @Test fun chargedEmiShowsBillPaymentsThatCoverAnInstallment() {
        fun pay(id: Long, amount: Double, time: Long, name: String = "ICICI Bank") = ExpenseEntity(id, name, amount, time, TransactionType.INCOME, 3, 1)
        val all = listOf(pay(1, 16559.42, 100), pay(2, 16000.0, 50), pay(3, 100.0, 200), pay(4, 9000.0, 300, "Amazon refund"), pay(5, 9000.0, 60).copy(accountId = 9), tx(6, "Zepto"))
        val emi = loan("Amazon Pay Later").copy(kind = LoanKind.EMI, charged = true, emi = 5368.29)
        assertEquals(listOf(1L), billPaymentsOf(emi.copy(paid = 1), all, 3).map { it.id })
        assertEquals(listOf(1L, 2L), billPaymentsOf(emi.copy(paid = 6), all, 3).map { it.id })
        assertEquals(emptyList<Long>(), billPaymentsOf(emi.copy(paid = 0), all, 3).map { it.id })
        assertEquals(emptyList<Long>(), billPaymentsOf(emi.copy(paid = 1, charged = false), all, 3).map { it.id })
    }

    @Test fun billedEmiShowsFirstPaymentAfterEachCharge() {
        fun charge(id: Long, time: Long) = tx(id, "Amazon EMI").copy(amount = 879.0, time = time)
        fun pay(id: Long, amount: Double, time: Long) = ExpenseEntity(id, "ICICI Bank", amount, time, TransactionType.INCOME, 3, 1)
        val emi = loan("Amazon EMI").copy(kind = LoanKind.EMI, emi = 896.71, account = "SBI Mastercard")
        val all = listOf(charge(1, 100), pay(2, 16342.0, 107), charge(3, 200), pay(4, 3301.0, 207), pay(5, 3301.0, 214), charge(6, 300))
        // 5 is a second payment in the same cycle; the charge at 300 has no payment yet.
        assertEquals(listOf(4L, 2L), billPaymentsOf(emi, all, 3).map { it.id })
    }

    @Test fun markPaidOffersOnlyUntilThisMonthIsMarked() {
        val zone = java.time.ZoneOffset.UTC
        val today = java.time.LocalDate.of(2026, 12, 15)
        fun dueOn(y: Int, m: Int) = loan("Card").copy(nextDue = java.time.LocalDate.of(y, m, 1).atStartOfDay(zone).toInstant().toEpochMilli())
        assertEquals(true, dueOn(2026, 11).dueThisMonth(today, zone)) // overdue
        val thisMonth = dueOn(2026, 12)
        assertEquals(true, thisMonth.dueThisMonth(today, zone))
        assertEquals(false, thisMonth.afterInstallment(zone).dueThisMonth(today, zone)) // marked: button gone
    }

    @Test fun loanNamedAfterItsCardSkipsPlainCardSpends() {
        val card = loan("Amazon Pay Later").copy(kind = LoanKind.EMI, account = "Amazon Pay Later")
        val all = listOf(tx(1, "Amazon Pay Later"), tx(2, "Amazon Pay Later EMI 1/6"))
        assertEquals(listOf(2L), installmentsOf(card, all, 3).map { it.id })
        // Named differently from the account, a bare-name import still counts.
        assertEquals(listOf(1L), installmentsOf(loan("Axis Loan"), listOf(tx(1, "Axis Loan")), 3).map { it.id })
    }
}
