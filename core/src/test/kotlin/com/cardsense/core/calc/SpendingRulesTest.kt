package com.cardsense.core.calc

import com.cardsense.core.model.Money
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionStatus.DECLINED
import com.cardsense.core.model.TransactionStatus.PENDING_REVIEW
import com.cardsense.core.model.TransactionStatus.REVERSED
import com.cardsense.core.model.TransactionStatus.SUCCESS
import com.cardsense.core.model.TransactionType
import com.cardsense.core.model.TransactionType.ATM_WITHDRAWAL
import com.cardsense.core.model.TransactionType.FEE
import com.cardsense.core.model.TransactionType.ONLINE_PURCHASE
import com.cardsense.core.model.TransactionType.PURCHASE
import com.cardsense.core.model.TransactionType.REFUND
import com.cardsense.core.model.TransactionType.REVERSAL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SpendingRulesTest {

    private fun txn(
        minor: Long,
        type: TransactionType = PURCHASE,
        status: TransactionStatus = SUCCESS,
        currency: String = "EGP",
        base: Long? = if (currency == "EGP") minor else null,
        excluded: Boolean = false,
    ) = Transaction(
        id = 0, cardId = 1, amount = Money(minor, currency), amountBaseMinor = base,
        merchantRaw = "m", merchantDisplay = "m", categoryId = null, type = type, status = status,
        occurredAt = Instant.EPOCH, source = TransactionSource.MANUAL, confidence = 1f,
        reviewed = true, excluded = excluded, note = null, linkedTxnId = null,
    )

    @Test fun `successful purchases, ATM and fees add to spending`() {
        assertEquals(10_000, SpendingRules.contributionMinor(txn(10_000)))
        assertEquals(10_000, SpendingRules.contributionMinor(txn(10_000, ONLINE_PURCHASE)))
        assertEquals(10_000, SpendingRules.contributionMinor(txn(10_000, ATM_WITHDRAWAL)))
        assertEquals(500, SpendingRules.contributionMinor(txn(500, FEE)))
    }

    @Test fun `declined transactions never count`() {
        assertEquals(0, SpendingRules.contributionMinor(txn(10_000, status = DECLINED)))
        assertFalse(SpendingRules.isSpending(txn(10_000, status = DECLINED)))
    }

    @Test fun `refunds reduce spending`() {
        assertEquals(-2_500, SpendingRules.contributionMinor(txn(2_500, REFUND)))
    }

    @Test fun `reversed purchase and the reversal row both count zero`() {
        assertEquals(0, SpendingRules.contributionMinor(txn(10_000, status = REVERSED)))
        assertEquals(0, SpendingRules.contributionMinor(txn(10_000, REVERSAL)))
    }

    @Test fun `pending review and excluded count zero`() {
        assertEquals(0, SpendingRules.contributionMinor(txn(10_000, status = PENDING_REVIEW)))
        assertEquals(0, SpendingRules.contributionMinor(txn(10_000, excluded = true)))
    }

    @Test fun `foreign currency counts only once its EGP amount is known`() {
        assertEquals(0, SpendingRules.contributionMinor(txn(5_000, currency = "USD")))
        assertEquals(250_000, SpendingRules.contributionMinor(txn(5_000, currency = "USD", base = 250_000)))
    }

    @Test fun `net spending over a mixed month`() {
        val month = listOf(
            txn(1_000_000),                       // +10,000.00 purchase
            txn(500_000, ONLINE_PURCHASE),        // +5,000.00
            txn(300_000, status = DECLINED),      //  0
            txn(200_000, status = REVERSED),      //  0 (reversed purchase)
            txn(200_000, REVERSAL),               //  0
            txn(50_000, REFUND),                  // -500.00
            txn(1_500, FEE),                      // +15.00
        )
        assertEquals(1_451_500, SpendingRules.netMinor(month))
        assertEquals(3, month.count(SpendingRules::isSpending))
    }

    @Test fun `transfers to others count, incoming and own-account transfers do not`() {
        assertEquals(115_000, SpendingRules.contributionMinor(txn(115_000, TransactionType.TRANSFER_OUT)))
        assertEquals(0, SpendingRules.contributionMinor(txn(150_000, TransactionType.TRANSFER_IN)))
        assertEquals(0, SpendingRules.contributionMinor(txn(150_000, TransactionType.TRANSFER_OWN)))
    }

    @Test fun `net can go negative`() {
        assertEquals(-1_000, SpendingRules.netMinor(listOf(txn(1_000, REFUND))))
        assertTrue(SpendingRules.netMinor(emptyList()) == 0L)
    }
}
