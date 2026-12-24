package com.paisaplus.compose.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** "Payee contains metro, up to ₹200 → Transport". Every condition that is set must match; at least one is. */
@Entity(tableName = "smart_rules")
data class SmartRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val payee: String = "",
    val type: TransactionType? = null,
    val minAmount: Double? = null,
    val maxAmount: Double? = null,
    val accountId: Long? = null,
    val categoryId: Long,
    val enabled: Boolean = true,
)

@Dao
interface SmartRuleDao {
    @Query("SELECT * FROM smart_rules ORDER BY id") fun all(): Flow<List<SmartRuleEntity>>
    @Query("SELECT * FROM smart_rules ORDER BY id") suspend fun list(): List<SmartRuleEntity>
    @Upsert suspend fun upsert(r: SmartRuleEntity): Long
    @Insert suspend fun insertAll(r: List<SmartRuleEntity>)
    @Delete suspend fun delete(r: SmartRuleEntity)
    @Query("DELETE FROM smart_rules WHERE categoryId = :id") suspend fun deleteByCategory(id: Long)
    @Query("DELETE FROM smart_rules WHERE accountId = :id") suspend fun deleteByAccount(id: Long)
    @Query("DELETE FROM smart_rules") suspend fun clear()
}

object SmartRules {
    /** The order rules are tried in: those naming a payee first, so "under ₹200 → Food" can't override "metro → Transport"; then oldest first. */
    fun ordered(rules: List<SmartRuleEntity>) = rules.sortedWith(compareBy({ it.payee.isBlank() }, { it.id }))

    /** The first enabled rule whose conditions all hold; amounts are inclusive. */
    fun match(rules: List<SmartRuleEntity>, name: String, amount: Double, type: TransactionType, accountId: Long): SmartRuleEntity? =
        ordered(rules).firstOrNull { r ->
            r.enabled && name.contains(r.payee.trim(), ignoreCase = true) && (r.type == null || r.type == type) &&
                (r.minAmount == null || amount >= r.minAmount) && (r.maxAmount == null || amount <= r.maxAmount) &&
                (r.accountId == null || r.accountId == accountId)
        }

    /** Category id → transactions the rules would move there. Only those still in a [fallback] ("Other") category: a category you chose is never replaced. */
    fun forPast(rules: List<SmartRuleEntity>, expenses: List<ExpenseEntity>, fallback: Set<Long>): Map<Long, List<Long>> =
        expenses.filter { it.categoryId in fallback }
            .mapNotNull { e -> match(rules, e.name, e.amount, e.type, e.accountId)?.takeIf { it.categoryId != e.categoryId }?.let { it.categoryId to e.id } }
            .groupBy({ it.first }, { it.second })
}
