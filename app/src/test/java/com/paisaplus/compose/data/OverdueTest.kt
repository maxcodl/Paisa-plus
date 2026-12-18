package com.paisaplus.compose.data

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class OverdueTest {
    private val zone = ZoneId.of("UTC")
    private fun at(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    private val card = AccountEntity(1, "C1", 0, "B", cardType = CardType.CREDIT, statementDay = 20, dueDay = 7)
    private val bank = AccountEntity(2, "Savings", 0, "B", cardType = CardType.BANK)
    private val stmt = StatementEntity(accountId = 1, statementDate = at(LocalDate.of(2026, 10, 20)), dueDate = at(LocalDate.of(2026, 11, 7)), total = 1_000.0, minDue = 50.0, source = "MANUAL")
    private fun pay(amt: Double, d: LocalDate) = ExpenseEntity(name = "Payment Received", amount = amt, time = at(d), type = TransactionType.INCOME, accountId = 1, categoryId = 1)

    private fun cards(today: LocalDate, e: List<ExpenseEntity> = emptyList()) = overdueCards(listOf(card), e, emptyList(), listOf(stmt), today, zone).size

    @Test fun unpaidBillIsFlaggedOnlyJustAfterItsDueDate() {
        assertEquals(0, cards(LocalDate.of(2026, 11, 7)))
        assertEquals(1, cards(LocalDate.of(2026, 11, 9)))
        assertEquals(0, cards(LocalDate.of(2026, 11, 12)))
    }

    @Test fun onePaymentSettlesUsageAndEmiTogether() {
        assertEquals(0, cards(LocalDate.of(2026, 11, 9), listOf(pay(1_000.0, LocalDate.of(2026, 11, 5)))))
        assertEquals(1, cards(LocalDate.of(2026, 11, 9), listOf(pay(40.0, LocalDate.of(2026, 11, 5)))))
    }

    @Test fun payingTheMinimumStopsTheOverdueAlert() {
        val day = LocalDate.of(2026, 11, 9)
        assertEquals(1, cards(day, listOf(pay(49.0, LocalDate.of(2026, 11, 5)))))
        assertEquals(0, cards(day, listOf(pay(50.0, LocalDate.of(2026, 11, 5)))))
        assertEquals(0, cards(day, listOf(pay(400.0, LocalDate.of(2026, 11, 5)))))
    }

    @Test fun minimumPaidKeepsWhatIsLeftOnTheBill() {
        fun bill(amt: Double) = nextBill(card, listOf(pay(amt, LocalDate.of(2026, 11, 5))), emptyList(), LocalDate.of(2026, 11, 6), zone, listOf(stmt), listOf(card))!!
        assertEquals(false, bill(20.0).minPaid); assertEquals(30.0, bill(20.0).minDue, 0.001)
        assertEquals(true, bill(50.0).minPaid); assertEquals(950.0, bill(50.0).total, 0.001); assertEquals(0.0, bill(50.0).minDue, 0.001)
    }

    @Test fun aStatementWithNoMinimumIsNeverMinimumPaid() {
        val noMin = stmt.copy(minDue = 0.0)
        val b = nextBill(card, listOf(pay(100.0, LocalDate.of(2026, 11, 5))), emptyList(), LocalDate.of(2026, 11, 6), zone, listOf(noMin), listOf(card))!!
        assertEquals(false, b.minPaid)
    }

    @Test fun aCardGroupIsMinimumPaidOnlyWhenEveryCardIs() {
        val paid = NextBill(LocalDate.of(2026, 11, 7), 900.0, 0.0, minPaid = true)
        val unpaid = paid.copy(minDue = 40.0, minPaid = false)
        assertEquals(true, combineBills(listOf(paid, paid))!!.minPaid)
        assertEquals(false, combineBills(listOf(paid, unpaid))!!.minPaid)
    }

    @Test fun onePaymentCoversTheMinimumOfEveryCardSharingTheLimit() {
        // ICICI case: two cards, one limit; ₹5,000 paid on card 2 covers both minimums (1,027.51 + 1,242.49).
        val c1 = card.copy(limitGroup = "MMT"); val c2 = card.copy(id = 2, name = "C2", limitGroup = "MMT")
        val s1 = stmt.copy(total = 18_598.41, minDue = 1_027.51); val s2 = stmt.copy(accountId = 2, total = 22_489.69, minDue = 1_242.49)
        val pays = listOf(pay(5_000.0, LocalDate.of(2026, 11, 3)).copy(accountId = 2))
        fun bill(c: AccountEntity, p: List<ExpenseEntity>) = nextBill(c, p, emptyList(), LocalDate.of(2026, 11, 18), zone, listOf(s1, s2), listOf(c1, c2))!!
        assertEquals(true, bill(c1, pays).minPaid); assertEquals(true, bill(c2, pays).minPaid)
        assertEquals(0.0, bill(c2, pays).minDue, 0.001)
        assertEquals(true, combineBills(listOf(bill(c1, pays), bill(c2, pays)))!!.minPaid)
        val short = listOf(pay(2_000.0, LocalDate.of(2026, 11, 3)))
        assertEquals(false, bill(c1, short).minPaid)
    }

    @Test fun onlyLoansOnAnExistingAccountArePosted() {
        val on = LoanEntity(1, "A", LoanKind.LOAN, "savings", 100.0, 10, 0, 0.0, 0L)
        val stale = on.copy(id = 2, account = "ICICI Savings")
        assertEquals(listOf(on), listOf(on, stale).onKnownAccount(listOf(bank)) { it.account })
    }

    @Test fun bankLoanIsMissedWithoutADebit() {
        val loan = LoanEntity(1, "Axis Loan", LoanKind.LOAN, "Savings", 4_917.0, 49, 20, 0.0, at(LocalDate.of(2026, 11, 5)), autoPost = false)
        val debit = ExpenseEntity(name = "Axis Loan EMI", amount = 4_917.0, time = at(LocalDate.of(2026, 11, 4)), type = TransactionType.EXPENSE, accountId = 2, categoryId = 1)
        val day = LocalDate.of(2026, 11, 6)
        assertEquals(1, missedLoans(listOf(loan), listOf(bank), emptyList(), day, zone).size)
        assertEquals(0, missedLoans(listOf(loan), listOf(bank), listOf(debit), day, zone).size)
        assertEquals(0, missedLoans(listOf(loan.copy(autoPost = true)), listOf(bank), emptyList(), day, zone).size)
    }

    @Test fun cardEmiIsMarkedPaidOnlyByAPaymentThatCoversItsBill() {
        val amazon = card.copy(statementDay = 20)
        val emi = LoanEntity(1, "Phone", LoanKind.EMI, "C1", 500.0, 6, 0, 3_000.0, at(LocalDate.of(2026, 12, 1)), charged = true, dueDay = 1)
        val st = StatementEntity(accountId = 1, statementDate = at(LocalDate.of(2026, 12, 20)), dueDate = at(LocalDate.of(2027, 1, 7)), total = 2_000.0, minDue = 600.0, source = "MANUAL")
        fun run(vararg pays: ExpenseEntity, statements: List<StatementEntity> = listOf(st)) = paidCardEmis(listOf(amazon), pays.toList(), listOf(emi), statements, zone)
        assertEquals(0, run(statements = emptyList()).size)                            // no statement yet
        assertEquals(0, run(pay(2_000.0, LocalDate.of(2026, 12, 10))).size)            // paid before the statement: a top-up
        assertEquals(0, run(pay(400.0, LocalDate.of(2026, 12, 22))).size)              // less than the minimum due
        val done = run(pay(600.0, LocalDate.of(2026, 12, 22)))
        assertEquals(1, done.size); assertEquals(1, done[0].paid)
    }
}
