package com.paisaplus.compose.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class CsvExportTest {
    private val zone = ZoneId.of("UTC")
    private val bank = AccountEntity(1, "Federal Bank", 0, "Federal Bank", "XX6405", CardType.BANK)
    private val card = AccountEntity(2, "Federal Bank Visa Card", 0, "Federal Bank", "0324", CardType.CREDIT, creditLimit = 13000.0, limitGroup = "Federal Bank")
    private val food = CategoryEntity(1, "Food", icon = 0, color = 0)

    @Test fun exportsEveryRowAndImportsBack() {
        val rows = listOf(
            ExpenseEntity(1, "Cochin, \"Cafe\"", 157.0, 1_793_522_870_000, TransactionType.EXPENSE, 1, 1, "Ref 1", "UPI", "GPAY"),
            ExpenseEntity(2, "Federal Bank", 2616.64, 1_793_644_047_000, TransactionType.INCOME, 2, 1),
        )
        val text = csvExport(rows, listOf(bank, card), listOf(food), zone = zone)
        assertTrue(text.startsWith("$CSV_HEADER,note\n"))
        val parsed = parseStatementCsv(text, zone)
        assertEquals(emptyList<String>(), parsed.errors)
        assertEquals(2, parsed.rows.size)
        assertEquals("Cochin, \"Cafe\"", parsed.rows[0].name)
        assertEquals(157.0, parsed.rows[0].amount, 0.0)
        assertEquals(2616.64, parsed.rows[1].amount, 0.0)
        assertEquals("Federal Bank Visa Card", parsed.rows[1].account)
        assertEquals(TransactionType.INCOME, parsed.rows[1].type)
    }

    @Test fun installmentRowsCarryTheirLoan() {
        val loan = LoanEntity(5, "Amazon EMI", LoanKind.EMI, "Federal Bank Visa Card", 896.71, 12, 3, 9857.96, 1_800_000_000_000, false, 5, label = "Airfryer")
        val rows = (0..2).map { ExpenseEntity(it + 1L, "Amazon EMI", 896.71, 1_790_000_000_000 + it * 2_600_000_000L, TransactionType.EXPENSE, 2, 1) }
        val parsed = parseStatementCsv(csvExport(rows, listOf(card), listOf(food), listOf(loan), zone), zone)
        assertEquals(listOf(1, 2, 3), parsed.rows.map { it.installment })
        assertEquals(setOf("Amazon EMI"), parsed.rows.map { it.loan }.toSet())
        assertEquals(12, parsed.rows.first().tenure)
    }

    @Test fun loansRoundTripWithEveryField() {
        val a = LoanEntity(1, "Axis Loan, Bike", LoanKind.LOAN, "ICICI Bank", 4917.0, 49, 20, 0.0, 1_800_000_000_000, false, 5, label = "Bike loan", charged = false, remindDays = 2, accountNo = "9692")
        val b = LoanEntity(2, "Amazon Pay Later", LoanKind.EMI, "Amazon Pay Later", 2179.77, 3, 0, 6539.31, 1_800_100_000_000, true, 0, label = "Realme buds", charged = true)
        val parsed = parseLoansCsv(loansCsv(listOf(a, b), zone), zone)
        assertEquals(emptyList<String>(), parsed.errors)
        // ids are the database's; everything else comes back exactly
        assertEquals(listOf(a, b).map { it.copy(id = 0) }, parsed.loans.map { it.copy(id = 0) })
    }

    @Test fun badLoanRowsAreReported() {
        val parsed = parseLoansCsv("$LOANS_CSV_HEADER\n,x,loan,A,100,1,0,0,,0,false,false,3,\nok,,thing,A,100,1,0,0,,0,false,false,3,\nok,,emi,A,zero,1,0,0,,0,false,false,3,\n", zone)
        assertEquals(0, parsed.loans.size)
        assertEquals(3, parsed.errors.size)
    }
}
