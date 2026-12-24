package com.paisaplus.compose.messages

import com.paisaplus.compose.data.AccountEntity
import com.paisaplus.compose.data.CardType
import com.paisaplus.compose.data.CategoryEntity
import com.paisaplus.compose.data.ExpenseEntity
import com.paisaplus.compose.data.TransactionType
import com.paisaplus.compose.data.UpiApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoAddTest {
    @Test fun upiChipsFollowTheTickedApps() {
        assertEquals(listOf(UpiApp.OTHER), AutoAdd.upiChipApps(emptySet()))
        assertEquals(listOf(UpiApp.GPAY, UpiApp.AMAZON, UpiApp.OTHER), AutoAdd.upiChipApps(setOf("com.google.android.apps.nbu.paisa.user", "in.amazon.mShop.android.shopping", "com.fedmobile")))
        assertEquals(listOf(UpiApp.NUBANK, UpiApp.OTHER), AutoAdd.upiChipApps(emptySet(), saved = "NUBANK"))
    }

    private fun acct(id: Long, number: String, type: CardType = CardType.BANK) = AccountEntity(id, "A$id", 0, "Bank", number, type)

    @Test fun accountByLastDigits() {
        val list = listOf(acct(1, "XXXX1234"), acct(2, "5678"))
        assertEquals(1L, AutoAdd.account(list, "1234", "debited from A/c XX1234")?.id)
    }

    @Test fun pixNoticesAndCardPayees() {
        val n = AutoAdd.upiNotice("Você enviou R$ 1.234,56 para João Silva")!!
        assertEquals(123456L, n.amountPaise)
        assertEquals("João Silva", n.payee)
        assertEquals(TransactionType.INCOME, AutoAdd.upiNotice("Você recebeu uma transferência de R$ 50,00 de Maria")?.type)
        assertEquals(25000L, AutoAdd.upiNotice("Paid ₹250 to Swiggy")?.amountPaise)
        assertEquals("Credit card payment", AutoAdd.payee("SBI CARD", "debited"))
        assertEquals(true, AutoAdd.cardBill("ICICI CARD", "x"))
        assertEquals(false, AutoAdd.cardBill("Swiggy", "x"))
    }

    @Test fun savedEntryNames() {
        assertEquals(true, AutoAdd.sameName("BARKATH RESTAUR", "Barkath Restaurant"))
        assertEquals(true, AutoAdd.sameName("ANUSURI SRI KOU", "Anusuri SRI kousk"))
        assertEquals(false, AutoAdd.sameName("RAHUL C R", "Transfer to Federal 6405"))
        assertEquals(false, AutoAdd.sameName("AKHIL C PRAKASH", "Anil C A"))
        assertEquals(false, AutoAdd.hasName("dispute call 18001080/SMS BLOCK 4006"))
        assertEquals(true, AutoAdd.hasName("RAHUL C R"))
    }

    @Test fun aliasesMapAlertNamesToSavedNames() {
        val list = listOf(PayeeAliasEntity("rahulcr", "RAHUL C R", "Rahul"), PayeeAliasEntity("karthikjanarda", "KARTHIK JANARDA", "Karthik J"))
        assertEquals("Rahul", AutoAdd.aliasFor(list, "Rahul C R"))
        assertEquals("Karthik J", AutoAdd.aliasFor(list, "KARTHIK JANARDANAN"))
        assertNull(AutoAdd.aliasFor(list, "RAHUL C RAJ"))
        assertNull(AutoAdd.aliasFor(list, null))
    }

    @Test fun fullerNameReplacesACutOne() {
        assertEquals(true, AutoAdd.completes("Example Shopping", "Exampleshopp"))
        assertEquals(true, AutoAdd.completes("Example Shopping", "Example Sh"))
        assertEquals(false, AutoAdd.completes("Example Shopping", "ExampleShopping"))
        assertEquals(false, AutoAdd.completes("Example Sh", "Example Shopping"))
        assertEquals(false, AutoAdd.completes("Example Shopping", "Sample Sh"))
    }

    @Test fun plausibleAliases() {
        assertEquals(true, AutoAdd.plausibleAlias("COCHIN RAHUMANI", "Cochin Rahumania Biriyani"))
        assertEquals(true, AutoAdd.plausibleAlias("RAHUL C R", "Rahul Chandran"))
        assertEquals(true, AutoAdd.plausibleAlias("RELIANCE RETAIL", "Reliance Retail Alappuzha"))
        assertEquals(false, AutoAdd.plausibleAlias("VEEKAY FUELS", "A Somanathan"))
        assertEquals(false, AutoAdd.plausibleAlias("ASTER PHARMACY", "Amina B"))
        assertEquals(false, AutoAdd.plausibleAlias("MUKESH SINGH", "Cochin Caf"))
    }

    @Test fun amazonStoreNotice() {
        val n = AutoAdd.storeNotice("Your Mobile Prepaid payment is successful. Your Mobile Prepaid payment of Rs 49 is successful. Please click here to check order details.")!!
        assertEquals(4900L, n.amountPaise)
        assertEquals("Mobile Recharge", n.payee)
        assertNull(AutoAdd.storeNotice("Payment success using Amazon Pay Later: Your EMIs will start from 05-Nov for 1 month(s)."))
        assertEquals("Amazon", AutoAdd.storeNotice("Your Order payment of Rs 1,299.50 is successful.")?.payee)
    }

    @Test fun amazonPayLater() {
        val body = "Thank you for availing Pay Later credit of Rs233.95. For more info click https://u.axio.ac/axo/vIWIZ8NdTJJm To report misuse call 180012001637 -axio"
        val p = (BankMessageParser.parse(body) as MessageParseResult.Candidate).transaction
        assertEquals(23395L, p.amountPaise)
        assertEquals(TransactionType.EXPENSE, p.type)
        assertEquals(false, p.hasLink)
        assertEquals("Amazon Pay Later", AutoAdd.payee(null, body))
        fun link(url: String) = (BankMessageParser.parse("Thank you for availing Pay Later credit of Rs233.95. For more info click $url -axio") as MessageParseResult.Candidate).transaction.hasLink
        assertEquals(true, link("https://u.axio.ac.evil.com/x"))
        assertEquals(true, link("https://u.axio.ac/x https://evil.com/y"))
        assertEquals(true, link("http://u.axio.ac/x"))
        val list = listOf(AccountEntity(1, "Amazon Pay Later", 0, "Amazon Pay", "", CardType.CREDIT), AccountEntity(2, "ICICI Savings", 0, "ICICI Bank", "", CardType.BANK))
        assertEquals(1L, AutoAdd.account(list, null, body)?.id)
        assertEquals(23700L, (BankMessageParser.parse("Thank you for availing Pay Later credit of Rs237.0. For more info click https://u.axio.ac/axo/x") as MessageParseResult.Candidate).transaction.amountPaise)
    }

    @Test fun amazonPayLaterEmi() {
        val body = "Thanks for availing Rs6539.31 Pay Later credit. For more info on EMI, Rate of Interest & Tenure click https://u.axio.ac/axo/ii0DSVRT4olo4D -axio"
        val p = (BankMessageParser.parse(body) as MessageParseResult.Candidate).transaction
        assertEquals(653931L, p.amountPaise)
        assertEquals(true, p.hasLink)
        assertEquals("Amazon Pay Later EMI", AutoAdd.payee(null, body))
        val emi = com.paisaplus.compose.data.LoanEntity(1, "Amazon Pay Later", com.paisaplus.compose.data.LoanKind.EMI, "Amazon Pay Later", 2179.77, 3, 0, 6539.31, 0L, true, 0)
        assertEquals(true, AutoAdd.payLaterEmiTracked(listOf(emi), 653931L))
        assertEquals(false, AutoAdd.payLaterEmiTracked(listOf(emi), 400000L))
        assertEquals(false, AutoAdd.payLaterEmiTracked(listOf(emi.copy(account = "ICICI Mastercard")), 653931L))
    }

    @Test fun secondLegIsOwnAccount() {
        val p = (BankMessageParser.parse("ICICI Bank Acct XXX002 debited with INR 10730.00 on 12-Oct-26. Acct XXX626 credited.UPI:665177020519.") as MessageParseResult.Candidate).transaction
        assertEquals("626", p.counterSuffix)
    }

    @Test fun unknownOrMissingDigitsGoToReview() {
        val list = listOf(acct(1, "1234"))
        assertNull(AutoAdd.account(list, "9999", "x"))
        assertNull(AutoAdd.account(list, null, "x"))
    }

    @Test fun noDigitsSavedFallsBackToBankName() {
        val list = listOf(AccountEntity(1, "ICICI Savings", 0, "ICICI Bank", "", CardType.BANK), AccountEntity(2, "Federal Savings", 0, "Federal Bank", "", CardType.BANK))
        assertEquals(1L, AutoAdd.account(list, "002", "ICICI Bank Acct XX002 debited for Rs 10.00")?.id)
        assertNull(AutoAdd.account(list, "002", "HDFC Bank A/c XX002 debited"))
    }

    @Test fun sameDigitsPreferCardWhenAlertSaysCard() {
        val list = listOf(acct(1, "4006"), acct(2, "4006", CardType.CREDIT))
        assertEquals(2L, AutoAdd.account(list, "4006", "Spent on ICICI Bank Credit Card XX4006")?.id)
        assertEquals(1L, AutoAdd.account(list, "4006", "debited from A/c XX4006")?.id)
    }

    @Test fun upiAppFromWordsThenHandle() {
        assertEquals(UpiApp.PHONEPE, AutoAdd.upiApp("paid via PhonePe UPI"))
        assertEquals(UpiApp.GPAY, AutoAdd.upiApp("to VPA shop@okaxis UPI Ref 123"))
        assertEquals(UpiApp.PHONEPE, AutoAdd.upiApp("to VPA 98765@ybl"))
        assertNull(AutoAdd.upiApp("NEFT credit from RAHUL"))
    }

    @Test fun methodFromText() {
        assertEquals("UPI", AutoAdd.method("UPI Ref 1234", isUpi = false))
        assertNull(AutoAdd.method("Spent on Credit Card XX4006", isUpi = false))
        assertNull(AutoAdd.method("Payment of INR 34,000.00 has been received on your ICICI Bank Credit Card", isUpi = false))
        assertEquals("TAP", AutoAdd.method("contactless payment on card XX1", isUpi = false))
        assertNull(AutoAdd.method("NEFT credit", isUpi = false))
    }

    @Test fun payeeFromVpa() = assertEquals("Swiggy", AutoAdd.payee("swiggy@icici", ""))

    @Test fun completesCutOffNames() {
        val known = setOf("Karthik Janardanan", "Talk of Thrissur", "Karthik J", "Karthik Janardanan")
        assertEquals("Karthik Janardanan", AutoAdd.complete("Karthik Janarda", known))
        assertEquals("Swiggy", AutoAdd.complete("Swiggy", known))
        assertEquals("Talk of Thrissur", AutoAdd.complete("Talk Of Thrissu", known))
    }

    @Test fun crypticStatementNames() {
        assertEquals(true, AutoAdd.crypticName("UPI q692232694"))
        assertEquals(true, AutoAdd.crypticName("Paytm d19587428510"))
        assertEquals(false, AutoAdd.crypticName("Swiggy"))
    }

    @Test fun upiAppNotices() {
        AutoAdd.upiNotice("Paid ₹250 to Swiggy successfully")!!.let { assertEquals(25000L, it.amountPaise); assertEquals("Swiggy", it.payee); assertEquals(TransactionType.EXPENSE, it.type) }
        AutoAdd.upiNotice("₹1,200 received from Rahul Kumar")!!.let { assertEquals(120000L, it.amountPaise); assertEquals(TransactionType.INCOME, it.type) }
        AutoAdd.upiNotice("₹231.00 received from ANUSURI SRI KOUSIK Deposited in your ICICI bank on 06 November at 12:25 AM. Tap to view details")!!.let { assertEquals(23100L, it.amountPaise); assertEquals("ANUSURI SRI KOUSIK", it.payee); assertEquals(TransactionType.INCOME, it.type) }
        AutoAdd.upiNotice("Amina B paid you ₹1,700.00")!!.let { assertEquals(170000L, it.amountPaise); assertEquals("Amina B", it.payee); assertEquals(TransactionType.INCOME, it.type) }
        assertEquals(TransactionType.INCOME, AutoAdd.upiNotice("Nittu sent you ₹21")?.type)
        assertNull(AutoAdd.upiNotice("Rahul requested ₹500 from you"))
        assertNull(AutoAdd.upiNotice("You won ₹10 cashback"))
    }

    @Test fun payeeFromBankCodes() {
        assertEquals("Thrikkaka", AutoAdd.payee("VPS*Thrikkaka", "debited"))
        assertNull(AutoAdd.payee("BIL*INFT*FJD4", "debited"))
        assertEquals("Salary", AutoAdd.payee("INF*INFT*046078", "Acc XX002 is credited with salary of Rs. 1,999.00"))
        assertEquals("Credit card payment", AutoAdd.payee(null, "Payment of INR 34,000.00 has been received on your ICICI Bank Credit Card Account 5xxx1007"))
    }

    @Test fun categoryFollowsPayeeHistory() {
        val cats = listOf(CategoryEntity(1, "Food", icon = 0), CategoryEntity(2, "Other", icon = 0))
        val history = listOf(ExpenseEntity(name = "Swiggy", amount = 1.0, time = 1, type = TransactionType.EXPENSE, accountId = 1, categoryId = 1))
        assertEquals(1L, AutoAdd.category("swiggy", "", cats, history)?.id)
        assertEquals(2L, AutoAdd.category("New Shop", "", cats, history)?.id)
    }

    /** Two equal payments a minute apart: the second was dropped as a duplicate of the first. */
    @Test fun sameAmountToSomeoneElseIsAnotherPayment() {
        fun saved(note: String?, name: String = "Asha Example") = ExpenseEntity(1, name, 50.0, 0, TransactionType.EXPENSE, 1, 1, note)
        fun other(e: ExpenseEntity, source: String = "SMS", ref: String? = null, merchant: String? = "CITY METRO RAIL", kept: String? = null, type: TransactionType = TransactionType.EXPENSE) =
            AutoAdd.isAnotherPayment(e, type, source, ref, merchant, kept)
        assertEquals(true, other(saved("Auto-added from SMS")))
        assertEquals(true, other(saved("Added from SMS")))
        assertEquals(true, other(saved("Reviewed SMS alert")))
        assertEquals(true, other(saved("Auto-added from SMS; Ref 1000001"), ref = "1000002", merchant = "ASHA EXAMPLE"))
        assertEquals(false, other(saved("Auto-added from SMS; Ref 1000001"), ref = "1000001"))
        // Saved by an older version from "Reference Number …": not a reference, so the same payee may be the same payment.
        assertNull(AutoAdd.savedRef("Auto-added from SMS; Ref NUMBER"))
        assertEquals(false, other(saved("Auto-added from SMS; Ref NUMBER"), ref = "1000001", merchant = "ASHA EXAMPLE"))
        // May be the same payment: same payee, no usable name, kept under that name, another source, the other direction, or your own entry.
        assertEquals(false, other(saved("Auto-added from SMS"), merchant = "ASHA EXAMPLE"))
        assertEquals(false, other(saved("Auto-added from SMS"), merchant = null))
        assertEquals(false, other(saved("Auto-added from SMS", "Office commute"), kept = "Office commute"))
        assertEquals(false, other(saved("Auto-added from SMS"), source = "Gmail"))
        assertEquals(false, other(saved("Auto-added from SMS"), type = TransactionType.INCOME))
        assertEquals(false, other(saved(null)))
    }
}
