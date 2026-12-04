package com.cardsense.core.calc

import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType

/**
 * The single source of truth for how a transaction affects spending.
 *
 *  - Declined, reversed and pending-review transactions count as 0.
 *  - Excluded transactions count as 0.
 *  - Refunds reduce spending.
 *  - A REVERSAL row itself counts as 0; it cancels its purchase by flipping that
 *    purchase's status to REVERSED (done by the repository in Phase 3).
 *  - Transfers to other people count; incoming and own-account transfers do not.
 *  - A foreign-currency transaction without a known EGP amount counts as 0 until
 *    the user supplies it.
 */
object SpendingRules {

    /** Signed contribution to net spending, in base-currency minor units. */
    fun contributionMinor(t: Transaction): Long {
        if (t.excluded || t.status != TransactionStatus.SUCCESS) return 0
        val base = t.amountBaseMinor ?: return 0
        return when (t.type) {
            TransactionType.PURCHASE,
            TransactionType.ONLINE_PURCHASE,
            TransactionType.ATM_WITHDRAWAL,
            TransactionType.FEE,
            TransactionType.TRANSFER_OUT -> base
            TransactionType.REFUND -> -base
            TransactionType.REVERSAL,
            TransactionType.TRANSFER_IN,
            TransactionType.TRANSFER_OWN -> 0
        }
    }

    fun netMinor(transactions: Iterable<Transaction>): Long =
        transactions.fold(0L) { acc, t -> Math.addExact(acc, contributionMinor(t)) }

    /** True for transactions that add to spending (used for counts and "highest card"). */
    fun isSpending(t: Transaction): Boolean = contributionMinor(t) > 0
}
