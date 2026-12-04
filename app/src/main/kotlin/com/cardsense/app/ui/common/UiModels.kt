package com.cardsense.app.ui.common

import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.model.Card
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import java.time.Instant

/** What a transaction row needs, already resolved against cards. */
data class TransactionItem(
    val id: Long,
    val merchant: String,
    val note: String?,
    val categoryId: String?,
    val cardNickname: String?,
    val cardLast4: String?,
    val amountMinor: Long,
    val currency: String,
    val type: TransactionType,
    val status: TransactionStatus,
    val excluded: Boolean,
    val isDemo: Boolean,
    val occurredAt: Instant,
    /** Signed effect on spending; 0 for declined/reversed/excluded. */
    val contributionMinor: Long,
)

fun Transaction.toItem(cards: Map<Long, Card>): TransactionItem {
    val card = cardId?.let { cards[it] }
    return TransactionItem(
        id = id,
        merchant = merchantDisplay,
        note = note,
        categoryId = categoryId,
        cardNickname = card?.nickname,
        cardLast4 = card?.last4?.value,
        amountMinor = amount.minor,
        currency = amount.currency,
        type = type,
        status = status,
        excluded = excluded,
        isDemo = source == TransactionSource.DEMO,
        occurredAt = occurredAt,
        contributionMinor = SpendingRules.contributionMinor(this),
    )
}

/** A labelled amount for breakdown lists (by card, by category). */
data class BreakdownEntry(val key: String, val label: String, val minor: Long, val colorArgb: Long)
