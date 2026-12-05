package com.cardsense.core.parse

import com.cardsense.core.model.Money
import com.cardsense.core.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateLearnerTest {

    private fun parserWith(t: SmsTemplate) = SmsParser(listOf(t) + BuiltinTemplates.all)
    private fun parsed(p: SmsParser, s: String) = (p.parse(s) as ParseOutcome.Parsed).sms

    @Test fun `learned English card message reads the next one with a different merchant, amount and date`() {
        val first = "Your card **5678 was charged EGP 1,250.50 at Talabat Egypt on 03/12/2026. Avl bal EGP 9,999.00. Call 19888"
        val t = TemplateLearner.learn(first, Money(125_050, "EGP"), "5678", "other", TemplateLearner.Decision(TransactionType.PURCHASE))
        assertNotNull(t)
        val p = parserWith(t!!)
        val again = parsed(p, first)
        assertEquals(125_050L, again.amount.minor)
        assertEquals("Talabat Egypt", again.merchant)

        val next = parsed(p, "Your card **5678 was charged EGP 99.00 at Uber on 05/12/2026. Avl bal EGP 8,000.00. Call 19888")
        assertEquals(t.id, next.templateId)
        assertEquals(9_900L, next.amount.minor)
        assertEquals("5678", next.last4?.value)
        assertEquals("Uber", next.merchant)
        assertEquals(java.time.LocalDate.of(2026, 12, 5), next.date)
        assertEquals(TransactionType.PURCHASE, next.type)
        assertTrue(next.confidence >= SmsParser.REVIEW_THRESHOLD)
    }

    @Test fun `learned Arabic message with a different card works`() {
        val first = "تم خصم مبلغ 300 جم من بطاقتكم المنتهية ب 4321 لدى كارفور المعادي في 2026-12-01"
        val t = TemplateLearner.learn(first, Money(30_000, "EGP"), "4321", "other", TemplateLearner.Decision(TransactionType.PURCHASE))!!
        val next = parsed(parserWith(t), "تم خصم مبلغ 1,450.75 جم من بطاقتكم المنتهية ب 9876 لدى سبينيس في 2026-12-04")
        assertEquals(t.id, next.templateId)
        assertEquals(145_075L, next.amount.minor)
        assertEquals("9876", next.last4?.value)
        assertEquals("سبينيس", next.merchant)
    }

    @Test fun `not-spending decision is carried to the next message`() {
        val first = "Card **1111 settlement EGP 500.00 processed"
        val t = TemplateLearner.learn(first, Money(50_000, "EGP"), "1111", "other", TemplateLearner.Decision(TransactionType.PURCHASE, excluded = true))!!
        assertTrue(parsed(parserWith(t), "Card **1111 settlement EGP 75.00 processed").excluded)
    }

    @Test fun `discard decision makes the same shape ignored`() {
        val promo = "Get 20% cashback up to EGP 200 when you pay with your card at Noon until 31/12/2026"
        val t = TemplateLearner.learn(promo, null, null, "other", TemplateLearner.Decision(TransactionType.PURCHASE, ignore = true))!!
        assertTrue(parserWith(t).parse(promo) is ParseOutcome.Ignored)
    }

    @Test fun `learned template does not swallow unrelated messages`() {
        val first = "Your card **5678 was charged EGP 1,250.50 at Talabat Egypt on 03/12/2026. Avl bal EGP 9,999.00."
        val t = TemplateLearner.learn(first, Money(125_050, "EGP"), "5678", "other", TemplateLearner.Decision(TransactionType.PURCHASE))!!
        val p = parserWith(t)
        val bm = "Thank you for using BM card ***4821 now Debited by 312.45 EGP at ACME-Store-01 on 15/11/2026 ,available now EGP 1234.56"
        assertEquals("bm.card.debit.en", parsed(p, bm).templateId)
    }

    @Test fun `no amount in the text means nothing to learn for a transaction`() {
        assertEquals(null, TemplateLearner.learn("Hello there", Money(100, "EGP"), null, "other", TemplateLearner.Decision(TransactionType.PURCHASE)))
    }

    @Test fun `sender allowlist ignores spaces and case`() {
        assertTrue(Senders.isAllowed("Banque Misr", Senders.DEFAULT))
        assertTrue(Senders.isAllowed("BanqueMisr", Senders.DEFAULT))
        assertTrue(Senders.isAllowed("BANQUE MISR", "CIB, Banque Misr"))
        assertTrue(!Senders.isAllowed("Vodafone", Senders.DEFAULT))
        assertTrue(!Senders.isAllowed("+201001234567", Senders.DEFAULT))
        assertTrue(!Senders.isAllowed(null, Senders.DEFAULT))
        assertTrue(!Senders.isAllowed("Banque Misr", ""))
    }
}
