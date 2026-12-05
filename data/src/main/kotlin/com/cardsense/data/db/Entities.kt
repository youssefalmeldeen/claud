package com.cardsense.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.BudgetPeriod
import com.cardsense.core.model.BudgetScope
import com.cardsense.core.model.RawSmsStatus
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType

// All amounts are Long minor units. All timestamps are epoch millis (UTC).

@Entity(tableName = "banks")
data class BankEntity(
    @PrimaryKey val id: String,
    val nameEn: String,
    val nameAr: String,
    /** SMS sender IDs for this bank; empty until confirmed from real messages. */
    val senderIds: List<String>,
    val enabled: Boolean,
)

@Entity(
    tableName = "cards",
    foreignKeys = [ForeignKey(BankEntity::class, ["id"], ["bankId"], onDelete = ForeignKey.RESTRICT)],
    indices = [Index(value = ["bankId", "last4"], unique = true)],
)
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bankId: String,
    /** Exactly 4 digits, validated through core's Last4 before insert. */
    val last4: String,
    val nickname: String,
    val colorArgb: Long,
    val active: Boolean = true,
    val isDemo: Boolean = false,
    /** Added in schema v2. */
    val kind: AccountKind = AccountKind.CARD,
    /** Created automatically from an SMS ("your card ***1234"). Added in schema v2. */
    val autoAdded: Boolean = false,
)

@Entity(
    tableName = "parse_templates",
    foreignKeys = [ForeignKey(BankEntity::class, ["id"], ["bankId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bankId")],
)
data class ParseTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bankId: String,
    val version: Int,
    /** "ar" or "en". */
    val language: String,
    val regex: String,
    /** JSON: named regex group -> field. */
    val fieldMap: String,
    /** JSON: keyword -> transaction type / status. */
    val typeRules: String,
    val priority: Int,
    val enabled: Boolean,
    /** "builtin" or "user". */
    val source: String,
)

@Entity(tableName = "raw_sms", indices = [Index(value = ["bodyHash"], unique = true)])
data class RawSmsEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val receivedAt: Long,
    /**
     * Message text, kept only while it needs review (the whole database is encrypted).
     * Successfully parsed messages keep just the hash, for duplicate detection.
     */
    val bodyCipher: ByteArray?,
    /** SHA-256 of the normalized body, used to drop exact duplicate deliveries. */
    val bodyHash: String,
    val status: RawSmsStatus,
    val templateId: Long?,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val nameEn: String,
    val nameAr: String,
    val colorArgb: Long,
    val builtin: Boolean,
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(CardEntity::class, ["id"], ["cardId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(CategoryEntity::class, ["id"], ["categoryId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(RawSmsEntity::class, ["id"], ["rawSmsId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index("cardId"), Index("categoryId"), Index("rawSmsId"), Index("occurredAt"), Index("linkedTxnId"),
        Index(value = ["dedupeKey"], unique = true),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long?,
    val rawSmsId: Long?,
    val amountMinor: Long,
    val currency: String,
    val amountBaseMinor: Long?,
    val merchantRaw: String,
    val merchantDisplay: String,
    val categoryId: String?,
    val type: TransactionType,
    val status: TransactionStatus,
    val occurredAt: Long,
    val source: TransactionSource,
    val confidence: Float,
    val reviewed: Boolean,
    val excluded: Boolean,
    val note: String?,
    /** Refund or reversal -> the original purchase it relates to. */
    val linkedTxnId: Long?,
    val dedupeKey: String,
)

@Entity(
    tableName = "merchant_rules",
    foreignKeys = [ForeignKey(CategoryEntity::class, ["id"], ["categoryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["pattern"], unique = true), Index("categoryId")],
)
data class MerchantRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Normalized merchant text. */
    val pattern: String,
    val categoryId: String,
    /** "user" corrections win over "builtin" rules. */
    val createdFrom: String,
    val hits: Int,
)

@Entity(
    tableName = "budgets",
    indices = [Index(value = ["scope", "scopeRefId", "period"], unique = true)],
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scope: BudgetScope,
    /** Card id or category id; "" for the overall budget (so the unique index works). */
    val scopeRefId: String,
    val period: BudgetPeriod,
    val limitMinor: Long,
    val currency: String,
)

/** One row per threshold that has fired in a budget period: guarantees no duplicate alerts. */
@Entity(
    tableName = "alert_state",
    primaryKeys = ["budgetId", "periodStart", "thresholdPct"],
    foreignKeys = [ForeignKey(BudgetEntity::class, ["id"], ["budgetId"], onDelete = ForeignKey.CASCADE)],
)
data class AlertStateEntity(
    val budgetId: Long,
    val periodStart: Long,
    val thresholdPct: Int,
    val firedAt: Long,
)

/** A credit-card statement notice: what is owed and by when. Payments add to [paidMinor]. */
@Entity(
    tableName = "card_statements",
    foreignKeys = [ForeignKey(CardEntity::class, ["id"], ["cardId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["cardId", "dueEpochDay"], unique = true)],
)
data class CardStatementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    val currency: String,
    val totalMinor: Long,
    val minDueMinor: Long,
    /** Due date as LocalDate.toEpochDay(). */
    val dueEpochDay: Long,
    val issuedAt: Long,
    val paidMinor: Long,
    /** Reminder bits already sent: 1 = 3 days before, 2 = 1 day before, 4 = due today. */
    val remindedMask: Int,
)

/** A fixed income the bank announces without an amount ("تم إضافة المرتب لحساب سيادتكم"). */
@Entity(tableName = "income_sources")
data class IncomeSourceEntity(
    /** core IncomeParser key. */
    @PrimaryKey val key: String,
    val label: String,
    /** Set by the user the first time; null until then. */
    val amountMinor: Long?,
    val isSalary: Boolean,
)
