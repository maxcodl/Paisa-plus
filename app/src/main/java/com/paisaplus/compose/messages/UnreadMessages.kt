package com.paisaplus.compose.messages

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest

/** A message that talks about a payment but couldn't be read. Dismissing keeps only [id], so a scan doesn't bring it back. */
@Entity(tableName = "unread_messages")
data class UnreadMessageEntity(
    @PrimaryKey val id: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val reason: String,
    val dismissed: Boolean = false,
)

@Dao
interface UnreadMessageDao {
    @Query("SELECT * FROM unread_messages WHERE dismissed = 0 ORDER BY receivedAt DESC") fun all(): Flow<List<UnreadMessageEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(m: UnreadMessageEntity): Long
    @Query("UPDATE unread_messages SET dismissed = 1, body = '' WHERE id = :id") suspend fun dismiss(id: String)
    @Query("DELETE FROM unread_messages WHERE id = :id") suspend fun delete(id: String)
    /** Only the newest 200 keep their text. */
    @Query("UPDATE unread_messages SET dismissed = 1, body = '' WHERE dismissed = 0 AND id NOT IN (SELECT id FROM unread_messages WHERE dismissed = 0 ORDER BY receivedAt DESC LIMIT 200)")
    suspend fun trim()
    @Query("DELETE FROM unread_messages") suspend fun clear()
}

fun unreadKey(body: String): String = MessageDigest.getInstance("SHA-256")
    .digest(body.lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ").trim().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** The message with every digit replaced, so its wording can be shared without amounts, account numbers or references. */
fun hideDigits(body: String) = body.replace(Regex("""\d"""), "0")

private val hasMoney = Regex("""(?:₹|rs\.?|inr)\s*[0-9]""", RegexOption.IGNORE_CASE)
/** Skipped messages worth showing: they talk about a payment but aren't ads, loans or offers. */
private val looksLikePayment = Regex("""\b(debited|credited|deposit(?:ed)?|withdr[ae]wn|paid|payment|received|spent|refund(?:ed)?)\b""", RegexOption.IGNORE_CASE)
private val looksLikeAd = Regex("""https?://|\b(loan|offer|cashback|apply|eligible|pre-?approved|bonus|reward|win|free|discount|coupon|upgrade|recharge now)\b""", RegexOption.IGNORE_CASE)

fun looksLikePaymentText(text: String) = hasMoney.containsMatchIn(text) && looksLikePayment.containsMatchIn(text) && !looksLikeAd.containsMatchIn(text)
