package com.cardsense.core.calc

import com.cardsense.core.model.Money
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.model.TransactionType.PURCHASE
import com.cardsense.core.model.TransactionType.REFUND
import com.cardsense.core.model.TransactionType.REVERSAL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class RefundMatcherTest {
    private val now = Instant.parse("2026-12-05T10:00:00Z")

    private fun txn(
        id: Long, minor: Long, type: TransactionType = PURCHASE, daysAgo: Long = 1, card: Long? = 1,
        merchant: String = "Shop", status: TransactionStatus = TransactionStatus.SUCCESS,
    ) = Transaction(
        id = id, cardId = card, amount = Money(minor, "EGP"), amountBaseMinor = minor,
        merchantRaw = merchant, merchantDisplay = merchant, categoryId = null, type = type, status = status,
        occurredAt = now.minus(daysAgo, ChronoUnit.DAYS), source = TransactionSource.SMS, confidence = 1f,
        reviewed = true, excluded = false, note = null, linkedTxnId = null,
    )

    @Test fun `reversal matches the purchase with the exact amount on the same card`() {
        val rev = txn(10, 50_000, REVERSAL, daysAgo = 0)
        val match = RefundMatcher.findOriginal(rev, listOf(txn(1, 40_000), txn(2, 50_000, daysAgo = 3), txn(3, 50_000, card = 2)), emptySet())
        assertEquals(2L, match?.id)
    }

    @Test fun `reversal needs an exact amount`() {
        assertNull(RefundMatcher.findOriginal(txn(10, 50_000, REVERSAL, daysAgo = 0), listOf(txn(1, 60_000)), emptySet()))
    }

    @Test fun `partial refund matches a bigger purchase, preferring the same merchant`() {
        val refund = txn(10, 20_000, REFUND, daysAgo = 0, merchant = "AMAZON.EG")
        val match = RefundMatcher.findOriginal(
            refund,
            listOf(txn(1, 90_000, merchant = "Carrefour", daysAgo = 1), txn(2, 70_000, merchant = "amazon eg", daysAgo = 5)),
            emptySet(),
        )
        assertEquals(2L, match?.id)
    }

    @Test fun `exact amount beats merchant name`() {
        val refund = txn(10, 20_000, REFUND, daysAgo = 0, merchant = "X")
        val match = RefundMatcher.findOriginal(refund, listOf(txn(1, 90_000, merchant = "X"), txn(2, 20_000, merchant = "Y")), emptySet())
        assertEquals(2L, match?.id)
    }

    @Test fun `skips purchases already linked, declined, after the refund or older than 90 days`() {
        val refund = txn(10, 10_000, REFUND, daysAgo = 0)
        val candidates = listOf(
            txn(1, 10_000),
            txn(2, 10_000, status = TransactionStatus.DECLINED),
            txn(3, 10_000, daysAgo = -1),
            txn(4, 10_000, daysAgo = 120),
        )
        assertNull(RefundMatcher.findOriginal(refund, candidates, alreadyLinkedIds = setOf(1L)))
    }

    @Test fun `most recent wins among equal candidates`() {
        val refund = txn(10, 10_000, REFUND, daysAgo = 0)
        assertEquals(2L, RefundMatcher.findOriginal(refund, listOf(txn(1, 10_000, daysAgo = 9), txn(2, 10_000, daysAgo = 2)), emptySet())?.id)
    }

    @Test fun `purchases are not matched`() {
        assertNull(RefundMatcher.findOriginal(txn(10, 10_000, PURCHASE, daysAgo = 0), listOf(txn(1, 10_000)), emptySet()))
    }
}

class RefundMatcherAtmTest {
    @org.junit.Test fun `ATM reversal naming only the ATM id prefers that ATM's withdrawal`() {
        val now = java.time.Instant.parse("2026-11-01T10:00:00Z")
        fun t(id: Long, type: com.cardsense.core.model.TransactionType, merchant: String, hoursAgo: Long) = com.cardsense.core.model.Transaction(
            id = id, cardId = 7, amount = com.cardsense.core.model.Money(800_000, "EGP"), amountBaseMinor = 800_000,
            merchantRaw = merchant, merchantDisplay = merchant, categoryId = null, type = type,
            status = com.cardsense.core.model.TransactionStatus.SUCCESS, occurredAt = now.minusSeconds(hoursAgo * 3600),
            source = com.cardsense.core.model.TransactionSource.SMS, confidence = 1f, reviewed = true, excluded = false, note = null, linkedTxnId = null,
        )
        val rev = t(9, com.cardsense.core.model.TransactionType.REVERSAL, "01234567", 0)
        val other = t(1, com.cardsense.core.model.TransactionType.ATM_WITHDRAWAL, "09999999 BM OTHER BR", 2)
        val right = t(2, com.cardsense.core.model.TransactionType.ATM_WITHDRAWAL, "01234567 BM DOWNTOWN TANTA BR 1", 20)
        org.junit.Assert.assertEquals(2L, RefundMatcher.findOriginal(rev, listOf(other, right), emptySet())?.id)
    }
}
