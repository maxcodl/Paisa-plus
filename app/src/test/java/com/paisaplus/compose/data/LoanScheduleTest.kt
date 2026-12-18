package com.paisaplus.compose.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoanScheduleTest {
    private val zone = ZoneId.of("UTC")
    private fun at(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    private val bank = AccountEntity(3, "ICICI Bank", 0, "ICICI", cardType = CardType.BANK)
    private val loan = LoanEntity(1, "Axis Loan", LoanKind.LOAN, "ICICI Bank", 4_917.0, 49, 21, 0.0, at(LocalDate.of(2026, 12, 5)), autoPost = false, dueDay = 5)
    private val parsed = parseScheduleCsv(BIKE, zone)
    private val bike = loan.withSchedule(parsed.rows, zone)

    @Test fun theBikeLoanScheduleAddsUpAndGivesTheLendersFigures() {
        assertEquals(null, parsed.badRow)
        assertEquals(48, bike.tenure)
        assertEquals(20, bike.paid)
        assertEquals(163_000.0, bike.principal, 0.001)
        assertEquals(98_958.0, bike.paidAmount, 0.001)
        assertEquals(137_666.0, bike.remaining, 0.001)
        assertEquals(109_900.0, bike.principalLeft!!, 0.001)
        assertEquals(4_917.0, bike.nextEmi, 0.001)
    }

    @Test fun theSavedScheduleReadsBackTheSame() {
        assertEquals(parsed.rows, bike.rows)
    }

    @Test fun aRowThatDoesNotAddUpOrACutOffPasteIsRefused() {
        assertEquals(22, parseScheduleCsv(BIKE.replace("\"3,131.00\"", "\"3,931.00\""), zone).badRow)
        val cutOff = BIKE.lines().filterNot { it.startsWith("49,") }.joinToString("\n")
        assertEquals(48, parseScheduleCsv(cutOff, zone).badRow)
        val missing = BIKE.lines().filterNot { it.startsWith("30,") }.joinToString("\n")
        assertEquals(31, parseScheduleCsv(missing, zone).badRow)
        assertEquals(7, parseScheduleCsv("7,not a date,1,1,0,0", zone).badRow)
        assertTrue(parseScheduleCsv("nothing here", zone).rows.isEmpty())
    }

    @Test fun aMatchingDebitMovesTheLoanToItsNextInstallment() {
        fun debit(d: LocalDate) = ExpenseEntity(name = "Axis Loan EMI", amount = 4_917.0, time = at(d), type = TransactionType.EXPENSE, accountId = 3, categoryId = 1)
        assertEquals(0, ledgerPaid(listOf(bike), listOf(bank), listOf(debit(LocalDate.of(2026, 11, 5))), zone).size)
        val moved = ledgerPaid(listOf(bike), listOf(bank), listOf(debit(LocalDate.of(2026, 12, 5))), zone).single()
        assertEquals(21, moved.paid)
        assertEquals(at(LocalDate.of(2027, 1, 5)), moved.nextDue)
    }

    @Test fun aBankAlertForALoanWithoutScheduleStopsAutoPostAddingItAgain() {
        val personal = LoanEntity(6, "ICICI Personal Loan 25863", LoanKind.LOAN, "ICICI Bank", 4_401.0, 36, 3, 0.0, at(LocalDate.of(2026, 12, 5)), autoPost = true, dueDay = 5)
        val alert = ExpenseEntity(name = "ICICI Personal Loan EMI", amount = 4_401.0, time = at(LocalDate.of(2026, 12, 5)) + 8 * 3_600_000L, type = TransactionType.EXPENSE, accountId = 3, categoryId = 6)
        val moved = ledgerPaid(listOf(personal), listOf(bank), listOf(alert), zone).single()
        assertEquals(4, moved.paid)
        assertEquals(at(LocalDate.of(2027, 1, 5)), moved.nextDue)
        assertTrue(dueLoans(listOf(moved), LocalDate.of(2026, 12, 5).atTime(9, 0), zone).first.isEmpty())
        assertEquals(0, ledgerPaid(listOf(personal), listOf(bank), emptyList(), zone).size)
    }

    @Test fun autoPostUsesTheScheduledAmount() {
        val last = bike.copy(paid = 47, nextDue = at(LocalDate.of(2029, 3, 5)), autoPost = true)
        val (rows, _) = dueLoans(listOf(last), LocalDateTime.of(2029, 3, 5, 12, 0), zone)
        assertEquals(4_907.0, rows.single().amount, 0.001)
    }

    private companion object {
        val BIKE = """
```csv
installment_no,due_date,emi,principal,interest,closing_principal
1,2025-03-05,0.00,0.00,0.00,"1,63,000.00"
2,2025-04-05,"5,535.00","2,268.00","3,267.00","1,60,732.00"
3,2025-05-05,"4,917.00","2,305.00","2,612.00","1,58,427.00"
4,2025-06-05,"4,917.00","2,343.00","2,574.00","1,56,084.00"
5,2025-07-05,"4,917.00","2,381.00","2,536.00","1,53,703.00"
6,2025-08-05,"4,917.00","2,419.00","2,498.00","1,51,284.00"
7,2025-09-05,"4,917.00","2,459.00","2,458.00","1,48,825.00"
8,2025-10-05,"4,917.00","2,499.00","2,418.00","1,46,326.00"
9,2025-11-05,"4,917.00","2,539.00","2,378.00","1,43,787.00"
10,2025-12-05,"4,917.00","2,580.00","2,337.00","1,41,207.00"
11,2026-01-05,"4,917.00","2,622.00","2,295.00","1,38,585.00"
12,2026-02-05,"4,917.00","2,665.00","2,252.00","1,35,920.00"
13,2026-03-05,"4,917.00","2,708.00","2,209.00","1,33,212.00"
14,2026-04-05,"4,917.00","2,752.00","2,165.00","1,30,460.00"
15,2026-05-05,"4,917.00","2,797.00","2,120.00","1,27,663.00"
16,2026-06-05,"4,917.00","2,842.00","2,075.00","1,24,821.00"
17,2026-07-05,"4,917.00","2,889.00","2,028.00","1,21,932.00"
18,2026-08-05,"4,917.00","2,936.00","1,981.00","1,18,996.00"
19,2026-09-05,"4,917.00","2,983.00","1,934.00","1,16,013.00"
20,2026-10-05,"4,917.00","3,032.00","1,885.00","1,12,981.00"
21,2026-11-05,"4,917.00","3,081.00","1,836.00","1,09,900.00"
22,2026-12-05,"4,917.00","3,131.00","1,786.00","1,06,769.00"
23,2027-01-05,"4,917.00","3,182.00","1,735.00","1,03,587.00"
24,2027-02-05,"4,917.00","3,234.00","1,683.00","1,00,353.00"
25,2027-03-05,"4,917.00","3,286.00","1,631.00","97,067.00"
26,2027-04-05,"4,917.00","3,340.00","1,577.00","93,727.00"
27,2027-05-05,"4,917.00","3,394.00","1,523.00","90,333.00"
28,2027-06-05,"4,917.00","3,449.00","1,468.00","86,884.00"
29,2027-07-05,"4,917.00","3,505.00","1,412.00","83,379.00"
30,2027-08-05,"4,917.00","3,562.00","1,355.00","79,817.00"
31,2027-09-05,"4,917.00","3,620.00","1,297.00","76,197.00"
32,2027-10-05,"4,917.00","3,679.00","1,238.00","72,518.00"
33,2027-11-05,"4,917.00","3,739.00","1,178.00","68,779.00"
34,2027-12-05,"4,917.00","3,799.00","1,118.00","64,980.00"
35,2028-01-05,"4,917.00","3,861.00","1,056.00","61,119.00"
36,2028-02-05,"4,917.00","3,924.00",993.00,"57,195.00"
37,2028-03-05,"4,917.00","3,988.00",929.00,"53,207.00"
38,2028-04-05,"4,917.00","4,052.00",865.00,"49,155.00"
39,2028-05-05,"4,917.00","4,118.00",799.00,"45,037.00"
40,2028-06-05,"4,917.00","4,185.00",732.00,"40,852.00"
41,2028-07-05,"4,917.00","4,253.00",664.00,"36,599.00"
42,2028-08-05,"4,917.00","4,322.00",595.00,"32,277.00"
43,2028-09-05,"4,917.00","4,392.00",525.00,"27,885.00"
44,2028-10-05,"4,917.00","4,464.00",453.00,"23,421.00"
45,2028-11-05,"4,917.00","4,536.00",381.00,"18,885.00"
46,2028-12-05,"4,917.00","4,610.00",307.00,"14,275.00"
47,2029-01-05,"4,917.00","4,685.00",232.00,"9,590.00"
48,2029-02-05,"4,917.00","4,761.00",156.00,"4,829.00"
49,2029-03-05,"4,907.00","4,829.00",78.00,0.00
```
""".trim()
    }
}
