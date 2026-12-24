package com.paisaplus.compose.messages

import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset

/**
 * Identity of an alert. One with a bank reference is identified by it. One without (a card's "payment received") by its
 * text and a 10-minute window, so a live copy and the same SMS found by a scan still match, but the same words hours
 * later (a second payment of the same amount) are a new alert. [legacy]: the old one-day window, to find rows saved earlier.
 */
fun messageFingerprint(body: String, p: ParsedBankMessage, receivedAt: Long, legacy: Boolean = false): String {
    val identity = p.reference?.let { "ref:$it:${p.accountSuffix}:${p.amountPaise}:${p.type}" }
        ?: "text:${if (legacy) Instant.ofEpochMilli(receivedAt).atOffset(ZoneOffset.UTC).toLocalDate() else receivedAt / 600_000L}:${body.lowercase(java.util.Locale.ROOT).replace(Regex("\\s+"), " ").trim()}"
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/**
 * The fingerprints alert [body] had if a version that couldn't read its reference saved it. The text holds the reference, so
 * the same words are the same alert; the neighbouring windows cover the gap between the live copy's time and the SMS's own.
 */
fun fingerprintsWithoutReference(body: String, p: ParsedBankMessage, receivedAt: Long): List<String> =
    listOf(0L, -600_000L, 600_000L).map { messageFingerprint(body, p.copy(reference = null), receivedAt + it) }
