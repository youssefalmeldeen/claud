package com.cardsense.core.calc

import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.Merchants
import java.time.Duration

/**
 * Finds the purchase a refund or reversal belongs to.
 *
 * Rules (all must hold):
 *  - candidate is a successful PURCHASE / ONLINE_PURCHASE / FEE / ATM_WITHDRAWAL
 *  - same card (when the refund has a card), not linked to another refund/reversal yet
 *  - happened before the refund, within [window] (default 90 days)
 *  - REVERSAL: exact same amount. REFUND: amount <= the purchase (partial refunds happen)
 * Ranking: exact amount first, then same merchant, then the most recent.
 */
object RefundMatcher {

    private val ORIGINAL_TYPES = setOf(
        TransactionType.PURCHASE, TransactionType.ONLINE_PURCHASE, TransactionType.FEE, TransactionType.ATM_WITHDRAWAL,
    )

    fun findOriginal(
        refund: Transaction,
        candidates: List<Transaction>,
        alreadyLinkedIds: Set<Long>,
        window: Duration = Duration.ofDays(90),
    ): Transaction? {
        if (refund.type != TransactionType.REFUND && refund.type != TransactionType.REVERSAL) return null
        val earliest = refund.occurredAt.minus(window)
        val refundKey = merchantKey(refund.merchantRaw)
        val eligible = candidates.filter { c ->
            c.id != refund.id &&
                c.type in ORIGINAL_TYPES &&
                c.status == TransactionStatus.SUCCESS &&
                c.id !in alreadyLinkedIds &&
                c.amount.currency == refund.amount.currency &&
                (refund.cardId == null || c.cardId == refund.cardId) &&
                !c.occurredAt.isAfter(refund.occurredAt) &&
                !c.occurredAt.isBefore(earliest) &&
                when (refund.type) {
                    TransactionType.REVERSAL -> c.amount.minor == refund.amount.minor
                    else -> c.amount.minor >= refund.amount.minor
                }
        }
        return eligible.sortedWith(
            compareByDescending<Transaction> { it.amount.minor == refund.amount.minor }
                .thenByDescending { refundKey.isNotEmpty() && sameMerchant(merchantKey(it.merchantRaw), refundKey) }
                .thenByDescending { it.occurredAt }
        ).firstOrNull()
    }

    private fun merchantKey(merchant: String): String = Merchants.key(merchant)

    /** "01234567" (reversal: ATM id only) matches "01234567 bm downtown br 1" (withdrawal). */
    private fun sameMerchant(a: String, b: String): Boolean =
        a == b || a.startsWith("$b ") || b.startsWith("$a ")
}
