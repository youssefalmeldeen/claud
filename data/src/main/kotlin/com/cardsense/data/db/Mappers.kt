package com.cardsense.data.db

import com.cardsense.core.model.Bank
import com.cardsense.core.model.Budget
import com.cardsense.core.model.Card
import com.cardsense.core.model.Category
import com.cardsense.core.model.Last4
import com.cardsense.core.model.Money
import com.cardsense.core.model.Transaction
import java.time.Instant

fun BankEntity.toDomain() = Bank(id, nameEn, nameAr, senderIds, enabled)

fun CardEntity.toDomain() = Card(id, bankId, Last4(last4), nickname, colorArgb, active, isDemo, kind, autoAdded)

fun CategoryEntity.toDomain() = Category(id, nameEn, nameAr, colorArgb, builtin)

fun BudgetEntity.toDomain() = Budget(id, scope, scopeRefId, period, limitMinor, currency)

fun TransactionEntity.toDomain() = Transaction(
    id = id,
    cardId = cardId,
    amount = Money(amountMinor, currency),
    amountBaseMinor = amountBaseMinor,
    merchantRaw = merchantRaw,
    merchantDisplay = merchantDisplay,
    categoryId = categoryId,
    type = type,
    status = status,
    occurredAt = Instant.ofEpochMilli(occurredAt),
    source = source,
    confidence = confidence,
    reviewed = reviewed,
    excluded = excluded,
    note = note,
    linkedTxnId = linkedTxnId,
)
