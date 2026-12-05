package com.cardsense.core.parse

import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Money
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Fixtures are real Banque Misr messages provided by the user, redacted: digits,
 * names, amounts and merchant changed, spacing and wording kept exactly.
 */
class SmsParserTest {

    private val parser = SmsParser(BuiltinTemplates.all)

    private fun parsed(body: String): ParsedSms {
        val out = parser.parse(body)
        assertTrue("Expected Parsed but got $out", out is ParseOutcome.Parsed)
        return (out as ParseOutcome.Parsed).sms
    }

    private fun ignored(body: String): ParseOutcome.Reason {
        val out = parser.parse(body)
        assertTrue("Expected Ignored but got $out", out is ParseOutcome.Ignored)
        return (out as ParseOutcome.Ignored).reason
    }

    // ---- Banque Misr card debit (English) ----

    private val bmCardDebit =
        "Thank you for using BM card ***4821 now Debited by 312.45 EGP at ACME-Store-01 on 15/11/2026 ,available now EGP 1234.56 For more account info join  https://bnkmsr.com/online"

    @Test fun `BM card debit - every field`() {
        val p = parsed(bmCardDebit)
        assertEquals("bm.card.debit.en", p.templateId)
        assertEquals("banque_misr", p.bankId)
        assertEquals(Money(31_245, "EGP"), p.amount)
        assertEquals("4821", p.last4?.value)
        assertEquals("ACME-Store-01", p.merchant)
        assertEquals(LocalDate.of(2026, 11, 15), p.date)
        assertNull(p.time)
        assertEquals(TransactionType.PURCHASE, p.type)
        assertEquals(TransactionStatus.SUCCESS, p.status)
        assertEquals(AccountKind.CARD, p.accountKind)
        assertTrue(p.sourceOwned)
        assertTrue(p.confidence >= SmsParser.REVIEW_THRESHOLD)
    }

    @Test fun `BM card debit - balance is never read as the amount`() {
        // The "available now" balance (1234.56) appears after the amount; it must not leak in.
        assertEquals(31_245L, parsed(bmCardDebit).amount.minor)
    }

    @Test fun `BM card debit - thousands separator and single-digit date`() {
        val p = parsed("Thank you for using BM card ***4821 now Debited by 1,250.00 EGP at Some Shop Cairo on 5/1/2027 ,available now EGP 10.00 For more account info join  https://bnkmsr.com/online")
        assertEquals(125_000L, p.amount.minor)
        assertEquals("Some Shop Cairo", p.merchant)
        assertEquals(LocalDate.of(2027, 1, 5), p.date)
    }

    // ---- Banque Misr instant transfer out (Arabic) ----

    private val bmInstantTransfer =
        "تم تنفيذ تحويل لحظي من حسابكم رقم xxx2222 بمبلغ 700 جم إلى سار*** م******** ا*** رقم مرجعي 100000000001 يوم 2026-11-20 الساعه 09:05 للمزيد اتصل ب 19888 "

    @Test fun `BM instant transfer - every field`() {
        val p = parsed(bmInstantTransfer)
        assertEquals("bm.instant_transfer.out.ar", p.templateId)
        assertEquals(Money(70_000, "EGP"), p.amount)
        assertEquals("2222", p.last4?.value)
        assertEquals("سار*** م******** ا***", p.merchant)
        assertEquals("100000000001", p.reference)
        assertEquals(LocalDate.of(2026, 11, 20), p.date)
        assertEquals(LocalTime.of(9, 5), p.time)
        assertEquals(TransactionType.TRANSFER_OUT, p.type)
        assertEquals(AccountKind.ACCOUNT, p.accountKind)
        assertTrue(p.sourceOwned)
    }

    @Test fun `BM instant transfer - Arabic-Indic digits, decimals and invisible marks`() {
        val p = parsed("‏تم تنفيذ تحويل لحظي من حسابكم رقم xxx٢٢٢٢ بمبلغ ٧٠٠٫٥٠ جم الى سار*** رقم مرجعي ١٢٣ يوم ٢٠٢٦-١١-٢٠ الساعة ٢٣:٥٩")
        assertEquals(70_050L, p.amount.minor)
        assertEquals("2222", p.last4?.value)
        assertEquals(LocalTime.of(23, 59), p.time)
    }

    // ---- Banque Misr account-to-account transfer (Arabic) ----

    private val bmAccountTransfer =
        "تم تحويل مبلغ 2500EGP      من حساب رقم xxx1111      الى حساب رقم xxx2222      فى 15-NOV-2026"

    @Test fun `BM account transfer - every field`() {
        val p = parsed(bmAccountTransfer)
        assertEquals("bm.transfer.account.ar", p.templateId)
        assertEquals(Money(250_000, "EGP"), p.amount)
        assertEquals("1111", p.last4?.value)
        assertEquals("2222", p.toLast4?.value)
        assertEquals(LocalDate.of(2026, 11, 15), p.date)
        assertEquals(AccountKind.ACCOUNT, p.accountKind)
        // Direction depends on which accounts are the user's; decided by the ingestor.
        assertEquals(false, p.sourceOwned)
    }

    // ---- Things that must never become transactions ----

    @Test fun `OTP messages are ignored`() {
        assertEquals(ParseOutcome.Reason.OTP, ignored("Your OTP for the purchase of 500.00 EGP is 482913. Do not share it with anyone."))
        assertEquals(ParseOutcome.Reason.OTP, ignored("رمز التحقق الخاص بك هو 482913 لعملية بمبلغ 500 جم"))
        assertEquals(ParseOutcome.Reason.OTP, ignored("كلمة السر المؤقتة 1234"))
    }

    @Test fun `promos and plain text without a transaction word are ignored`() {
        assertEquals(ParseOutcome.Reason.NOT_A_TRANSACTION, ignored("Get 500 EGP cashback on your next trip!"))
        assertEquals(ParseOutcome.Reason.NOT_A_TRANSACTION, ignored("Hello, see you at 7"))
    }

    @Test fun `incoming credits are not spending`() {
        assertEquals(ParseOutcome.Reason.INCOMING_CREDIT, ignored("Your account xxx2222 was credited with 3000 EGP"))
    }

    // ---- Fallback ----

    @Test fun `unknown format with debit words goes to review, never auto-counted`() {
        val p = parsed("Your card ending 9876 was debited 120.50 EGP at Some Cafe on 01/12/2026")
        assertNull(p.templateId)
        assertEquals(12_050L, p.amount.minor)
        assertEquals("9876", p.last4?.value)
        assertEquals(LocalDate.of(2026, 12, 1), p.date)
        assertTrue(p.confidence < SmsParser.REVIEW_THRESHOLD)
    }

    @Test fun `fallback reads declined status`() {
        val p = parsed("Transaction of EGP 900 on card **9876 was declined")
        assertEquals(TransactionStatus.DECLINED, p.status)
        assertEquals(90_000L, p.amount.minor)
    }

    @Test fun `same SMS hashes the same regardless of spacing and digit style`() {
        assertEquals(
            SmsNormalizer.hash(bmAccountTransfer),
            SmsNormalizer.hash("تم تحويل مبلغ ٢٥٠٠EGP من حساب رقم xxx١١١١ الى حساب رقم xxx٢٢٢٢ فى 15-NOV-2026"),
        )
    }

    // ---- InstaPay ----

    @Test fun `BM InstaPay send - multi-word masked name, flagged InstaPay`() {
        // Real format from the user (Dec 2026), digits and name redacted.
        val p = parsed("تم تنفيذ تحويل لحظي من حسابكم رقم xxx3456 بمبلغ 2365 جم إلى AHMED A**** B********** C**** رقم مرجعي 199999999999 يوم 2026-12-01 الساعه 21:03 للمزيد اتصل ب 19888")
        assertEquals("bm.instant_transfer.out.ar", p.templateId)
        assertEquals(236_500L, p.amount.minor)
        assertEquals("3456", p.last4?.value)
        assertEquals("AHMED A**** B********** C****", p.merchant)
        assertEquals(LocalTime.of(21, 3), p.time)
        assertEquals(TransactionType.TRANSFER_OUT, p.type)
        assertTrue(p.instaPay)
        assertTrue(p.confidence >= SmsParser.REVIEW_THRESHOLD)
    }

    @Test fun `card purchase is not InstaPay`() {
        assertTrue(!parsed(bmCardDebit).instaPay)
    }

    @Test fun `unknown bank InstaPay message is a transfer out flagged InstaPay`() {
        val p = parsed("You sent EGP 450.00 via InstaPay from account **7788 to mohamed@instapay")
        assertEquals(TransactionType.TRANSFER_OUT, p.type)
        assertEquals(45_000L, p.amount.minor)
        assertTrue(p.instaPay)
    }

    @Test fun `received InstaPay money is not spending`() {
        assertEquals(ParseOutcome.Reason.INCOMING_CREDIT, ignored("You have received EGP 300 via InstaPay to account **7788"))
    }

    // ---- BM credit card payment ----

    @Test fun `BM credit card payment is an own transfer that never counts`() {
        // Real format from the user (Dec 2026); digits and balance redacted.
        val p = parsed("Deposit of EGP 57960.83 was made to BM credit card ending ****5678 at BM-Online on 01/12/2026.Your current balance is EGP 111111.11.To view transactions, visit bnkmsr.com/online.")
        assertEquals("bm.cc.payment.en", p.templateId)
        assertEquals(5_796_083L, p.amount.minor)
        assertEquals("EGP", p.amount.currency)
        assertEquals("5678", p.last4?.value)
        assertEquals("BM-Online", p.merchant)
        assertEquals(java.time.LocalDate.of(2026, 12, 1), p.date)
        assertEquals(TransactionType.TRANSFER_OWN, p.type)
        assertTrue(p.sourceOwned)
        assertTrue(p.confidence >= SmsParser.REVIEW_THRESHOLD)
        assertEquals(0L, com.cardsense.core.calc.SpendingRules.contributionMinor(asTxn(p)))
    }

    private fun asTxn(p: ParsedSms) = com.cardsense.core.model.Transaction(
        id = 1, cardId = 1, amount = p.amount, amountBaseMinor = p.amount.minor, merchantRaw = p.merchant.orEmpty(),
        merchantDisplay = p.merchant.orEmpty(), categoryId = null, type = p.type, status = p.status,
        occurredAt = java.time.Instant.EPOCH, source = com.cardsense.core.model.TransactionSource.SMS, confidence = p.confidence,
        reviewed = false, excluded = false, note = null, linkedTxnId = null,
    )

    @Test fun `association contribution notice (money in, no amount) is ignored`() {
        // Real message from the user (Dec 2026). Income with no amount in the text: never spending.
        listOf(
            "تم إضافة مساهمة اتصال الجمعية لحساب سيادتكم بتاريخ اليوم.",
            "تم إضافة مساهمة انتقال الجمعية لحساب سيادتكم بتاريخ اليوم.",
            "تم إضافة المرتب لحساب سيادتكم بتاريخ اليوم.",
        ).forEach { assertTrue(it, SmsParser(BuiltinTemplates.all).parse(it) is ParseOutcome.Ignored) }
    }

    // ---- BM decline + statement ----

    @Test fun `BM decline notice - no amount, declined, keeps reason and merchant`() {
        // Real format from the user (Dec 2026), card digits changed.
        val p = parsed("Dear BM Customer, transaction decline insufficient fund for BM card ***1234 on WE-Mobile-Post, for more info. join  https://bnkmsr.com/online")
        assertEquals("bm.card.declined.en", p.templateId)
        assertEquals(TransactionStatus.DECLINED, p.status)
        assertEquals(0L, p.amount.minor)
        assertEquals("1234", p.last4?.value)
        assertEquals("WE-Mobile-Post", p.merchant)
        assertEquals("insufficient fund", p.note)
        assertEquals(0L, com.cardsense.core.calc.SpendingRules.contributionMinor(asTxn(p)))
    }

    @Test fun `card payment template is flagged as a card payment`() {
        assertTrue(parsed("Deposit of EGP 100.00 was made to BM credit card ending ****5678 at BM-Online on 01/12/2026.Your current balance is EGP 1.00.").cardPayment)
    }

    @Test fun `BM statement notice is read by the statement parser, not as a transaction`() {
        val sms = "Dear customer, your card ****5678 statement is issued with total EGP 77960.83, minimum due is EGP 7484.16, due before 26/12/2026. For more info, https://bnkmsr.com/online or call 19888"
        val st = StatementParser.parse(sms)!!
        assertEquals("banque_misr", st.bankId)
        assertEquals("5678", st.last4.value)
        assertEquals(7_796_083L, st.total.minor)
        assertEquals(748_416L, st.minimumDue.minor)
        assertEquals(java.time.LocalDate.of(2026, 12, 26), st.dueDate)
        assertTrue(SmsParser(BuiltinTemplates.all).parse(sms) is ParseOutcome.Ignored)
        assertEquals(null, StatementParser.parse(bmCardDebit))
    }

    // ---- BM ATM withdrawal + reversal ----

    private val bmAtm = "Thanks for using BM Card ***1234 now debited by 8000.00 EGP on 01234567 BM DOWNTOWN TANTA BR 1 on 30/10/2026, available now EGP 11111.11.For more info bnkmsr.com/online"
    private val bmReversal = "Your Transaction of 8000.00 EGP with Card ***1234 On 30/10/2026 on 01234567 has been reversed,for more info.call 19888."

    @Test fun `BM ATM withdrawal`() {
        val p = parsed(bmAtm)
        assertEquals("bm.card.atm.en", p.templateId)
        assertEquals(TransactionType.ATM_WITHDRAWAL, p.type)
        assertEquals(800_000L, p.amount.minor)
        assertEquals("1234", p.last4?.value)
        assertEquals("01234567 BM DOWNTOWN TANTA BR 1", p.merchant)
        assertEquals(java.time.LocalDate.of(2026, 10, 30), p.date)
    }

    @Test fun `BM reversal - timed on arrival, not on the original date`() {
        val p = parsed(bmReversal)
        assertEquals("bm.card.reversal.en", p.templateId)
        assertEquals(TransactionType.REVERSAL, p.type)
        assertEquals(800_000L, p.amount.minor)
        assertEquals("1234", p.last4?.value)
        assertEquals("01234567", p.merchant)
        assertEquals(null, p.date)
    }

    @Test fun `income notices`() {
        val salary = IncomeParser.parse("تم إضافة المرتب لحساب سيادتكم بتاريخ اليوم.")!!
        assertTrue(salary.isSalary)
        assertEquals("المرتب", salary.label)
        val transport = IncomeParser.parse("تم إضافة مساهمة انتقال الجمعية لحساب سيادتكم بتاريخ اليوم.")!!
        val call = IncomeParser.parse("تم إضافة مساهمة اتصال الجمعية لحساب سيادتكم بتاريخ اليوم.")!!
        assertTrue(!transport.isSalary && !call.isSalary)
        assertTrue(transport.key != call.key && transport.key != salary.key)
        assertEquals(null, IncomeParser.parse(bmCardDebit))
        assertEquals(null, IncomeParser.parse("تم اضافة مبلغ 500 جم لحساب سيادتكم"))
    }
}
