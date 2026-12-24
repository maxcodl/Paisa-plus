package com.paisaplus.compose.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmartRulesTest {
    private val small = SmartRuleEntity(1, type = TransactionType.EXPENSE, maxAmount = 200.0, categoryId = 10)
    private val metro = SmartRuleEntity(2, payee = "metro", categoryId = 20)
    private fun match(vararg r: SmartRuleEntity, name: String = "City Metro Rail", amount: Double = 50.0, type: TransactionType = TransactionType.EXPENSE, account: Long = 1) =
        SmartRules.match(r.toList(), name, amount, type, account)?.categoryId

    @Test fun payeeRulesGoFirst() {
        assertEquals(20L, match(small, metro))
        assertEquals(10L, match(small, metro, name = "Asha"))
        assertEquals(10L, match(small, metro.copy(enabled = false)))
    }

    @Test fun everyConditionMustHold() {
        assertEquals(10L, match(small, name = "X", amount = 200.0))
        assertNull(match(small, name = "X", amount = 200.01))
        assertNull(match(small, name = "X", type = TransactionType.INCOME))
        assertNull(match(metro.copy(minAmount = 60.0)))
        assertNull(match(metro.copy(accountId = 2)))
        assertEquals(20L, match(metro.copy(accountId = 1)))
    }

    @Test fun pastOnlyTouchesTheFallbackCategory() {
        fun e(id: Long, category: Long) = ExpenseEntity(id, "City Metro", 50.0, 0, TransactionType.EXPENSE, 1, category)
        assertEquals(mapOf(20L to listOf(1L)), SmartRules.forPast(listOf(metro), listOf(e(1, 99), e(2, 5)), setOf(99)))
    }

    @Test fun backupKeepsRules() {
        val s = Snapshot(smartRules = listOf(small, metro.copy(accountId = 3, minAmount = 1.5, enabled = false)))
        assertEquals(s, NativeBackup.decode(NativeBackup.encode(s, "test", 0)))
    }
}
