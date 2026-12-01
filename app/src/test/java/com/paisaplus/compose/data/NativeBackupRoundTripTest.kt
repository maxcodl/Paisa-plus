package com.paisaplus.compose.data

import com.paisaplus.compose.messages.MessageInboxEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeBackupRoundTripTest {
    @Test fun loanLabelChargedAndSeenAlertsSurviveBackup() {
        val loan = LoanEntity(7, "Amazon EMI", LoanKind.EMI, "SBI Mastercard", 896.71, 12, 3, 9857.96, 1_800_000_000_000, false, 5, label = "Airfryer", charged = true, remindDays = 2, accountNo = "9692")
        val alert = MessageInboxEntity("fp1", "SMS", "", 1_793_644_047_000, 261_664, TransactionType.INCOME, "0324", null, "REF1", false, 0.9, "IMPORTED")
        val back = NativeBackup.decode(NativeBackup.encode(Snapshot(loans = listOf(loan), inbox = listOf(alert)), "test", 0))
        assertEquals(loan, back.loans.single())
        assertEquals(alert, back.inbox.single())
    }

    @Test fun olderBackupWithoutNewFieldsStillRestores() {
        val loan = LoanEntity(1, "Axis Loan", LoanKind.LOAN, "ICICI Bank", 4917.0, 49, 20, 0.0, 1, false, 5)
        val text = NativeBackup.encode(Snapshot(loans = listOf(loan)), "test", 0)
            .replace(",\"label\":\"\"", "").replace(",\"charged\":false", "").replace(",\"message_inbox\":[]", "")
        assertTrue("label" !in text.substringAfter("\"loans\""))
        val back = NativeBackup.decode(text)
        assertEquals("", back.loans.single().label)
        assertEquals(false, back.loans.single().charged)
        assertTrue(back.inbox.isEmpty())
    }
}
