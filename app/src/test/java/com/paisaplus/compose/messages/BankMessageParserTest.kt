package com.paisaplus.compose.messages

import com.paisaplus.compose.data.TransactionType
import org.junit.Assert.*
import org.junit.Test

class BankMessageParserTest {
    private fun parsed(text: String): ParsedBankMessage {
        val result = BankMessageParser.parse(text)
        assertTrue("Expected transaction for $text but got $result", result is MessageParseResult.Candidate)
        return (result as MessageParseResult.Candidate).transaction
    }
    private fun ignored(text: String) = assertTrue("Must ignore: $text", BankMessageParser.parse(text) is MessageParseResult.Ignored)

    @Test fun extractsUserExample() {
        val p = parsed("Your A/c XX4920 has been debited by INR 1,500.00 on 29-Oct-2026. Info: Amazon Pay.")
        assertEquals(150000L, p.amountPaise)
        assertEquals(TransactionType.EXPENSE, p.type)
        assertEquals("4920", p.accountSuffix)
        assertEquals("Amazon Pay", p.merchant)
    }
    @Test fun payeeNamedByPhoneNumber() {
        val p = parsed("ICICI Bank Acct XX002 debited for Rs 6000.00 on 02-Nov-26; 8606590308 supe credited. UPI:630684910021. Call 18002662 for dispute. SMS BLOCK 002 to 9215676766.")
        assertEquals(TransactionType.EXPENSE, p.type)
        assertEquals(600000L, p.amountPaise)
    }
    @Test fun iciciCardUpiPayeeIsNotDisputeFooter() {
        val p = parsed("ICICI Bank Credit Card XX4006 debited for INR 647.00 on 05-Nov-26 for UPI-630952039936-ZEPTONOW. To dispute call 18001080/SMS BLOCK 4006 to 9215676766")
        assertEquals(64700L, p.amountPaise)
        assertEquals("4006", p.accountSuffix)
        assertEquals("630952039936", p.reference)
        assertEquals("ZEPTONOW", p.merchant)
    }
    @Test fun disputeFooterIsNeverThePayee() {
        assertNull(parsed("ICICI Bank Credit Card XX4006 debited for INR 647.00 on 05-Nov-26. To dispute call 18001080/SMS BLOCK 4006 to 9215676766").merchant)
    }
    @Test fun creditAndReference() {
        val p = parsed("INR 25,000.50 credited to account XX1234 from Demo Employer. UPI Ref 928374610123.")
        assertEquals(2500050L, p.amountPaise)
        assertEquals(TransactionType.INCOME, p.type)
        assertEquals("928374610123", p.reference)
        assertTrue(p.isUpi)
    }
    @Test fun ignoresBalanceAndKeepsPurchase() {
        val p = parsed("Rs. 499.00 debited from A/c **1234 at Sample Store. Available balance INR 95,000.00.")
        assertEquals(49900L, p.amountPaise)
    }
    @Test fun creditCardIsExpense() {
        val p = parsed("You spent INR 399.50 using credit card ending 7123 at Sample Store.")
        assertEquals(TransactionType.EXPENSE, p.type)
        assertEquals("7123", p.accountSuffix)
    }
    @Test fun refundsAreIncome() {
        assertEquals(TransactionType.INCOME, parsed("INR 700.00 refunded to card ending 1357 for Online Shop. Ref 928374610123.").type)
    }
    /** Real bank alerts often carry a dispute link: parsed, but flagged so they only go to Review. */
    @Test fun linkedAlertsAreFlaggedForReview() {
        assertTrue(parsed("INR 1500 debited from account XX1234. Visit bank-example.in.").hasLink)
        assertFalse(parsed("INR 1500 debited from account XX1234. Ref 123456789.").hasLink)
    }

    /** Formats seen in real ICICI / Federal / SBI alerts. */
    @Test fun realWorldFormats() {
        assertEquals(TransactionType.INCOME, parsed("Hi,Rs.2900credited in your A/c XX6405 on 11OCT2026 15:00:38 using cash deposit machine at FBL-LULU MALL KOCHI. Current Bal: Rs.10167.94 - Federal Bank").type)
        assertEquals("002", parsed("ICICI Bank Acc XX002 debited Rs. 34,000.00 on 09-Oct-26 InfoBIL*INFT*FJD4.Avl Bal Rs. 31,484.06.").accountSuffix)
        parsed("ICICI Bank Acct XXX002 debited with INR 10730.00 on 12-Oct-26. Acct XXX626 credited.UPI:665177020519.").let {
            assertEquals(TransactionType.EXPENSE, it.type); assertEquals(1073000L, it.amountPaise)
        }
        assertEquals(TransactionType.INCOME, parsed("Dear Customer, Payment of INR 34,000.00 has been received on your ICICI Bank Credit Card Account 5xxx1007 on 09-OCT-26.Thank you.").type)
        assertEquals("0324", parsed("Payment of Rs 5,838.83 is received towards your credit card number ending with 0324 on 22/09/26.").accountSuffix)
        assertEquals(TransactionType.INCOME, parsed("Dear Customer, your ICICI Bank Account XXX002 has been credited with Rs 300.00 on 08-Oct-26 as reversal of transaction with UPI: 664779930898.").type)
        assertEquals(200L, parsed("Debited Rs 2.00 from a/c X6405 for UPI mandate towards Google Cloud on 06-10-2026 17:28:47. Ref: 664570602553.").amountPaise)
        assertEquals("MAKEMYTRIP INDI", parsed("INR 837.00 spent using ICICI Bank Card XX1007 on 21-Oct-26 on MAKEMYTRIP INDI. Avl Limit: INR 32,545.40.").merchant)
        assertEquals("barkat", parsed("INR 176.00 spent on your credit card ending with 0584 at 666685016689    barkat on 27-10-2026. Available limit Rs.280.41.").merchant)
        ignored("UPI ASPRESENTED mandate created towards Google Cloud till 31-12-2036. Max amount Rs 15000.00. Ref: 627978413797.")
    }

    @Test fun dangerousAndInformationalMessagesNeverBook() {
        listOf(
            "Your account XX1234 balance is INR 5000.",
            "OTP 123456 for INR 1500 spent on card XX1234.",
            "INR 1500 debited from account XX1234? Share your password for refund.",
            "Payment failed. INR 1500 not debited from A/c XX1234.",
            "INR 1500 will be debited from account XX1234 tomorrow.",
            "INR 1500 reversed to account XX1234 after it was debited.",
            "Your credit card bill INR 1500 is due. You spent INR 5000 this month.",
            "INR 1500 debited from A/c XX1234 and credited to another account.",
            "Payment request: INR 1500 to be paid from account XX1234.",
            "INR 1500 debited from account XX1234. USD 18.00 charged.",
            "Rs 1500 debited from account XX1234. INR 25 fee charged.",
            "Rs 1500 debited at Sample Store.",
            "INR 0.00 debited from account XX1234.",
            "Rs 1,2.00 debited from account XX1234.",
            "Rs 12.345 debited from account XX1234.",
        ).forEach(::ignored)
    }
    @Test fun supportsIndianGroupingAndRupeeSymbol() {
        assertEquals(12345678L, parsed("₹1,23,456.78 debited from account XX1234 at Sample Store.").amountPaise)
    }
    @Test fun handlesWhitespace() {
        assertEquals(12500L, parsed("Rs.\u00a0125.00\ncredited to account XX1234 from Demo Employer.").amountPaise)
    }
    @Test fun replayFingerprintIsStableAcrossChannelsWithReference() {
        val a = "Rs 125 debited from account XX1234 at Sample Store. Ref 928374610123."
        val b = "Debit alert. INR 125.00 debited from A/c XX1234 at Sample Store. Ref 928374610123."
        assertEquals(messageFingerprint(a, parsed(a), 1000), messageFingerprint(b, parsed(b), 5000))
    }
    @Test fun differentReferencesAndTransferLegsStaySeparate() {
        val a = "Rs 125 debited from account XX1234. Ref 928374610123."
        val b = "Rs 125 credited to account XX4321. Ref 928374610123."
        val c = a.replace("928374610123", "928374610124")
        assertNotEquals(messageFingerprint(a, parsed(a), 1000), messageFingerprint(b, parsed(b), 1000))
        assertNotEquals(messageFingerprint(a, parsed(a), 1000), messageFingerprint(c, parsed(c), 1000))
        // The same words hours later (a second payment of the same amount) are a new alert.
        val d = "Payment of Rs 2,616.64 is received towards your credit card number ending with 0324 on 02/11/2026 -Federal Bank"
        assertNotEquals(messageFingerprint(d, parsed(d), 1_000), messageFingerprint(d, parsed(d), 4 * 3_600_000L))
    }
    @Test fun malformedAndOversizedInputDoesNotCrash() {
        listOf("", "💰".repeat(9000), "Rs 999999999999999999999999999 debited from account XX1234.", "<html>hello</html>").forEach(::ignored)
    }

    /** "Reference Number 1000…" once gave every alert the reference NUMBER, so the second payment of an amount looked already seen. */
    @Test fun referenceIsNeverAWord() {
        fun alert(tail: String) = "ICICI Bank Acct XX000 debited with Rs 50.00 on 01-Jan-26 at 10:00:00 for payment to CITY METRO RAIL from UPI Lite. $tail"
        listOf("UPI Ref. No.: 100000000002. Call 10000000 for dispute.", "UPI Reference Number 100000000002", "UPI Ref No is 100000000002", "UPI Ref No. 100000000002", "UPI:100000000002.", "RRN 100000000002").forEach {
            assertEquals(it, "100000000002", parsed(alert(it)).reference)
        }
        assertNull(parsed(alert("Reference details in the app")).reference)
    }
    @Test fun unreadMessagesAreOnlyThoseThatLookLikePayments() {
        assertTrue(looksLikePaymentText("Hi, we have received a payment of Rs. 100.00 for your broadband ID 0000."))
        assertFalse(looksLikePaymentText("Get a loan of Rs 50000 credited today"))
        assertTrue(BankMessageParser.knownNotPayment("OTP 123456 for payment of Rs 50"))
        assertEquals("Rs 00.00 from XX000", hideDigits("Rs 50.00 from XX111"))
    }

    /** ICICI's "UPI Ref. No.:" went unread up to 0.11.0; alerts saved then must be recognised by a scan, not added again. */
    @Test fun alertSavedWithoutItsReferenceIsStillRecognised() {
        fun alert(payee: String, ref: String) = "ICICI Bank Savings Account XX000 is debited for Rs 50.00 on 01-Jan-26 at 10:00:00 for payment to $payee from UPI App. UPI Ref. No.: $ref. Call 10000000 for dispute."
        val a = alert("ASHA EXAMPLE", "100000000001"); val b = alert("CITY METRO RAIL", "100000000002")
        val at = 1_800_000_000_000L
        assertEquals("100000000001", parsed(a).reference)
        assertFalse(messageFingerprint(a, parsed(a), at) == messageFingerprint(b, parsed(b), at))
        val saved = messageFingerprint(a, parsed(a).copy(reference = null), at)
        assertTrue(saved in fingerprintsWithoutReference(a, parsed(a), at + 9 * 60_000L))
        assertFalse(saved in fingerprintsWithoutReference(b, parsed(b), at))
    }

    /** Payees in the shapes each bank uses (made-up names and numbers). */
    @Test fun payeesInEachBanksOwnShape() {
        fun name(body: String) = AutoAdd.payee(parsed(body).merchant, body)
        assertEquals("Corner Cafe", name("Spent INR 131\nAxis Bank Card no. XX0000\n05-10-25 09:43:27 IST\nCORNER CAFE\nAvl Limit: INR 1000.00\nNot you? SMS BLOCK 0000 to 910000000000"))
        assertEquals("Corner Cafe", name("INR 56.00 spent on YES BANK Card X0000 @UPI_CORNER CAFE 24-08-2025 06:03:40 am. Avl Lmt INR 1,000.00. SMS BLKCC 0000 to 9100000000 if not you"))
        assertEquals("Corner Cafe Shop", name("Rs 450.75 debited via UPI on 16-08-2024 14:22:10 to VPA corner.cafe.shop@examplebank.Ref No 100000000001.Small txns?Use UPI Lite!-Federal Bank"))
        assertEquals("Asha Example", name("Asha, you've received INR 10,509.09 in your Account XXXXXXXX0000. Woohoo! It was sent by ASHA EXAMPLE on March 19, 2025. -Federal Bank"))
        assertNull(name("Asha, you've received INR 10,509.09 in your Account XXXXXXXX0000. Woohoo! It was sent by 0000 on July 25, 2024. -Federal Bank"))
        assertEquals("Corner Cafe", name("A/c *XX0000 debited by Rs 1234.00 towards corner.cafe@icici. RRN: 100000000001. Not You? call 10000000- IndusInd Bank."))
        assertEquals("Asha Example", name("Your a/c XX0000 debited for payee ASHA EXAMPLE for Rs. 150.00\non 2026-03-25, ref 100000000001.If not you, report to your bank immediately-IOB."))
        assertEquals("Asha Example", name("Rs.1500.00 transferred from A/c ...0000 to:ASHA EXAMPLE. Total Bal:Rs.15000.00CR. Avlbl Amt:Rs.15000.00(10-11-2025 10:30:00) - Bank of Baroda"))
        assertNull(name("A/c XX0000 debited with Rs.5000.00,21-11-2025 13:23:22 thru card XX0001  . Out of 5 free txn on PNB ATM, you utilized 1 txn. Bal 27000.00 CR.-PNB"))
        assertEquals("Salary", name("ICICI Bank Account XX000 credited:Rs. 18,832.00 on 28-Feb-25. Info INF*000100000000*EXMP SAL FE. Available Balance is Rs. 28,076.14."))
        val slashes = parsed("INR 180.00 debited from A/c XXXXXXXXXX0000 towards UPI/DR/D100000000001/Corner Caf Value 16-NOV-2025 . Clear Bal is INR 9999.99. Bandhan Bank")
        assertEquals("Corner Caf", slashes.merchant); assertEquals("D100000000001", slashes.reference)
    }

    @Test fun moreBankWordingsAreRead() {
        val received = parsed("Asha, you've received INR 10,509.09 in your Account XXXXXXXX0000. Woohoo! It was sent by ASHA EXAMPLE on March 19, 2025. -Federal Bank")
        assertEquals(TransactionType.INCOME, received.type); assertEquals(1050909L, received.amountPaise)
        // The amount may be followed by a comma or a full stop.
        assertEquals(500000L, parsed("Ac XX0000 Debited with Rs.5000.00, 20-02-2026 07:47:16. Aval Bal Rs.27000.00 CR. Helpline 10000000-PNB").amountPaise)
        assertEquals(23000L, parsed("Dear Customer, Your A/C XXXXX900000 has a debit by transfer of Rs 230.00 on 18/09/25. Avl Bal Rs 6,500.00.-SBI").amountPaise)
        val credit = parsed("Dear Customer, Your A/C XXXXX300000 has a credit by Cheque of Rs 12,07,000.00 on 07/10/22. Avl Bal Rs 18,06,500.00.-SBI")
        assertEquals(TransactionType.INCOME, credit.type)
        // Your account debited, someone's credited: the alert is the debit.
        val sent = parsed("Your a/c XX0001 is debited for Rs. 302.00 on 03-12-2025 15:49 and credited to a/c XX0002 (UPI Ref no 100000000001).Plz call 10000000 if not done by you.")
        assertEquals(TransactionType.EXPENSE, sent.type); assertEquals("0001", sent.accountSuffix); assertEquals("0002", sent.counterSuffix)
        // Your account credited from another: still not guessed.
        assertTrue(BankMessageParser.parse("Your a/c no. XXXXXXXX0001 is credited for Rs.10.00 on 24-04-25 and debited from a/c no. XXXXXXXX0002 (UPI Ref no 100000000001).") is MessageParseResult.Ignored)
    }
}
