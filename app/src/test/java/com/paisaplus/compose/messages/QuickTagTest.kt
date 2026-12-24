package com.paisaplus.compose.messages

import com.paisaplus.compose.data.CategoryEntity
import com.paisaplus.compose.data.ExpenseEntity
import com.paisaplus.compose.data.TransactionType
import com.paisaplus.compose.data.UpiApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickTagTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val categories = listOf("Other", "Food", "Travel", "Rent", "Transfer", "Bills", "Salary").mapIndexed { i, n -> CategoryEntity(i + 1L, n, icon = 0, color = 0) }
    private fun paid(id: Long, category: Long, amount: Double = 80.0, daysAgo: Int = 1, type: TransactionType = TransactionType.EXPENSE, app: UpiApp? = null) =
        ExpenseEntity(id, "Example $id", amount, now - daysAgo * day, type, 1, category, "Auto-added from SMS", if (type == TransactionType.EXPENSE) "UPI" else null, app?.name)
    private fun ask(e: ExpenseEntity, history: List<ExpenseEntity>, apps: Set<String> = emptySet()) = QuickTag.of(e, categories, history + e, apps)
    private fun names(q: QuickTag?) = (q as QuickTag.Category).options.map { it.name }

    @Test fun categoryIsAskedFirstThenTheApp() {
        val history = listOf(paid(1, 2, app = UpiApp.GPAY), paid(2, 3, app = UpiApp.SUPERMONEY), paid(3, 3, app = UpiApp.SUPERMONEY))
        val new = paid(9, 1, daysAgo = 0)
        assertEquals(listOf("Travel", "Food"), names(ask(new, history)))
        assertEquals(QuickTag.App(listOf(UpiApp.SUPERMONEY, UpiApp.GPAY)), ask(new.copy(categoryId = 3), history))
        assertNull(ask(new.copy(categoryId = 3, upiApp = "GPAY"), history))
    }

    @Test fun similarAmountsWeighMoreAndOnlyThreeAreOffered() {
        val history = listOf(paid(1, 4, 9_000.0), paid(2, 4, 9_000.0), paid(3, 3, 70.0), paid(4, 2, 900.0), paid(5, 6, 900.0), paid(6, 6, 900.0), paid(7, 6, 900.0), paid(8, 6, 900.0))
        assertEquals(listOf("Bills", "Travel", "Rent"), names(ask(paid(9, 1, daysAgo = 0), history)))
    }

    @Test fun neverSuggestsTransferOtherOldOrIncomeCategories() {
        val history = listOf(paid(1, 5), paid(2, 1), paid(3, 3, daysAgo = 120), paid(4, 7, type = TransactionType.INCOME), paid(5, 2))
        assertEquals(listOf("Food"), names(ask(paid(9, 1, daysAgo = 0), history)))
    }

    @Test fun appsTickedInSettingsAreOfferedBeforeAnyWasUsed() {
        val new = paid(9, 1, daysAgo = 0)
        assertEquals(QuickTag.App(listOf(UpiApp.GPAY, UpiApp.SUPERMONEY)), ask(new, emptyList(), setOf("money.super.payments", "com.google.android.apps.nbu.paisa.user")))
        assertNull(ask(new, emptyList()))
        assertNull(ask(new.copy(type = TransactionType.INCOME, method = null), emptyList(), setOf("money.super.payments")))
    }
}
