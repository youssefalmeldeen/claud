package com.cardsense.core.model

enum class TransactionType {
    PURCHASE, ONLINE_PURCHASE, ATM_WITHDRAWAL, REFUND, REVERSAL, FEE,

    /** Money sent from your account to someone else (e.g. instant transfer). Counts as spending. */
    TRANSFER_OUT,

    /** Money received into your account. Not spending. */
    TRANSFER_IN,

    /** Between two of your own accounts. Never spending. */
    TRANSFER_OWN,
}

/** A tracked source of spending: a card or a bank account, identified by its last 4 digits. */
enum class AccountKind { CARD, ACCOUNT }

enum class TransactionStatus { SUCCESS, DECLINED, REVERSED, PENDING_REVIEW }

/** DEMO rows are sample data for the UI prototype and can be removed in one step. */
enum class TransactionSource { SMS, MANUAL, IMPORT, DEMO }

enum class BudgetScope { OVERALL, CARD, CATEGORY }

enum class BudgetPeriod { DAILY, WEEKLY, MONTHLY }

enum class RawSmsStatus { PARSED, REVIEW, IGNORED }

enum class ThemeMode { DARK, LIGHT, SYSTEM }
