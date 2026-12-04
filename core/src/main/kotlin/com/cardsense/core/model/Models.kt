package com.cardsense.core.model

import java.time.Instant

data class Bank(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val senderIds: List<String>,
    val enabled: Boolean,
)

data class Card(
    val id: Long,
    val bankId: String,
    val last4: Last4,
    val nickname: String,
    val colorArgb: Long,
    val active: Boolean,
    val isDemo: Boolean,
    val kind: AccountKind = AccountKind.CARD,
    /** Created automatically from an SMS; the user may want to rename it. */
    val autoAdded: Boolean = false,
)

data class Category(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val colorArgb: Long,
    val builtin: Boolean,
)

/**
 * A single bank transaction. [amount] is always non-negative; its direction comes
 * from [type] and [status] (see [com.cardsense.core.calc.SpendingRules]).
 * [amountBaseMinor] is the amount in the budget currency (EGP); it is null for a
 * foreign-currency transaction whose EGP value is not known yet.
 */
data class Transaction(
    val id: Long,
    val cardId: Long?,
    val amount: Money,
    val amountBaseMinor: Long?,
    val merchantRaw: String,
    val merchantDisplay: String,
    val categoryId: String?,
    val type: TransactionType,
    val status: TransactionStatus,
    val occurredAt: Instant,
    val source: TransactionSource,
    val confidence: Float,
    val reviewed: Boolean,
    val excluded: Boolean,
    val note: String?,
    val linkedTxnId: Long?,
) {
    init {
        require(amount.minor >= 0) { "Transaction amounts are stored unsigned" }
        require(amountBaseMinor == null || amountBaseMinor >= 0) { "Base amount must be unsigned" }
    }
}

data class Budget(
    val id: Long,
    val scope: BudgetScope,
    val scopeRefId: String,
    val period: BudgetPeriod,
    val limitMinor: Long,
    val currency: String,
)
