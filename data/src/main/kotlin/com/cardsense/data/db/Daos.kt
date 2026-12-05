package com.cardsense.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BankDao {
    @Query("SELECT * FROM banks ORDER BY nameEn")
    fun observeAll(): Flow<List<BankEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(banks: List<BankEntity>)

    @Update
    suspend fun update(bank: BankEntity)
}

@Dao
interface CardDao {
    @Query("SELECT * FROM cards ORDER BY isDemo, nickname COLLATE NOCASE")
    fun observeAll(): Flow<List<CardEntity>>

    /** Throws SQLiteConstraintException if (bankId, last4) already exists. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(card: CardEntity): Long

    @Update
    suspend fun update(card: CardEntity)

    @Delete
    suspend fun delete(card: CardEntity)

    @Query("SELECT * FROM cards WHERE bankId = :bankId AND last4 = :last4 LIMIT 1")
    suspend fun find(bankId: String, last4: String): CardEntity?

    @Query("SELECT * FROM cards WHERE id = :id")
    suspend fun get(id: Long): CardEntity?

    @Query("SELECT * FROM cards WHERE last4 = :last4")
    suspend fun findByLast4(last4: String): List<CardEntity>

    @Query("SELECT COUNT(*) FROM cards")
    suspend fun count(): Int

    @Query("SELECT * FROM cards WHERE isDemo = 0 ORDER BY id")
    suspend fun allReal(): List<CardEntity>

    @Query("DELETE FROM cards WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM cards WHERE isDemo = 1")
    suspend fun deleteDemo(): Int
}

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE occurredAt >= :startMillis AND occurredAt < :endMillis ORDER BY occurredAt DESC")
    fun observeBetween(startMillis: Long, endMillis: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE occurredAt >= :startMillis AND occurredAt < :endMillis")
    suspend fun between(startMillis: Long, endMillis: Long): List<TransactionEntity>

    @Query("SELECT id FROM transactions WHERE status = 'PENDING_REVIEW'")
    suspend fun pendingIds(): List<Long>

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observeById(id: Long): Flow<TransactionEntity?>

    @Query("SELECT linkedTxnId FROM transactions WHERE linkedTxnId IS NOT NULL")
    suspend fun linkedIds(): List<Long>

    /** Refunds/reversals pointing at [originalId]. */
    @Query("SELECT * FROM transactions WHERE linkedTxnId = :originalId")
    suspend fun linkedTo(originalId: Long): List<TransactionEntity>

    @Query("UPDATE transactions SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    @Query("UPDATE transactions SET cardId = :to WHERE cardId = :from")
    suspend fun moveCard(from: Long, to: Long)

    @Query("UPDATE transactions SET excluded = :excluded WHERE id = :id")
    suspend fun setExcluded(id: Long, excluded: Boolean)

    @Query("UPDATE transactions SET linkedTxnId = :linkedId WHERE id = :id")
    suspend fun setLinked(id: Long, linkedId: Long?)

    /** Applies a learned category to every transaction from the same merchant. */
    @Query("UPDATE transactions SET categoryId = :categoryId WHERE id IN (:ids)")
    suspend fun setCategory(ids: List<Long>, categoryId: String)

    @Query("SELECT id, merchantRaw FROM transactions")
    suspend fun merchantIndex(): List<MerchantRow>

    /** Income entries of one source still waiting for an amount. */
    @Query("SELECT * FROM transactions WHERE categoryId = 'income' AND amountMinor = 0 AND merchantRaw = :label")
    suspend fun incomeWithoutAmount(label: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE occurredAt >= :startMillis AND occurredAt < :endMillis ORDER BY occurredAt DESC")
    suspend fun allBetween(startMillis: Long, endMillis: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions ORDER BY occurredAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionEntity>>

    /** Returns -1 when the dedupeKey already exists, so a duplicate SMS is a no-op. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(txn: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(txns: List<TransactionEntity>): List<Long>

    @Update
    suspend fun update(txn: TransactionEntity)

    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun get(id: Long): TransactionEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM transactions WHERE dedupeKey = :key)")
    suspend fun existsDedupeKey(key: String): Boolean

    @Query("SELECT COUNT(*) FROM transactions WHERE status = 'PENDING_REVIEW'")
    fun observePendingCount(): Flow<Int>

    @Query(
        "SELECT t.*, r.bodyCipher AS rawBody, r.sender AS rawSender FROM transactions t " +
            "LEFT JOIN raw_sms r ON r.id = t.rawSmsId WHERE t.status = 'PENDING_REVIEW' ORDER BY t.occurredAt DESC"
    )
    fun observePending(): Flow<List<PendingTransactionRow>>

    @Query("UPDATE transactions SET status = :status, reviewed = 1, excluded = :excluded, type = :type WHERE id = :id")
    suspend fun resolveReview(id: Long, status: String, type: String, excluded: Boolean)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM transactions WHERE source = 'DEMO'")
    fun observeDemoCount(): Flow<Int>

    @Query("DELETE FROM transactions WHERE source = 'DEMO'")
    suspend fun deleteDemo(): Int
}

data class MerchantRow(val id: Long, val merchantRaw: String)

/** A transaction waiting for review, with the SMS it came from (if kept). */
data class PendingTransactionRow(
    @Embedded val txn: TransactionEntity,
    val rawBody: ByteArray?,
    val rawSender: String?,
)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY builtin DESC, nameEn")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(categories: List<CategoryEntity>)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets WHERE scope = 'OVERALL' AND period = 'MONTHLY' LIMIT 1")
    fun observeOverallMonthly(): Flow<BudgetEntity?>

    @Query("SELECT * FROM budgets WHERE scope = :scope AND scopeRefId = :ref AND period = :period LIMIT 1")
    suspend fun find(scope: String, ref: String, period: String): BudgetEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(budget: BudgetEntity): Long

    @Update
    suspend fun update(budget: BudgetEntity)

    @Query("SELECT * FROM budgets ORDER BY CASE scope WHEN 'OVERALL' THEN 0 WHEN 'CATEGORY' THEN 1 ELSE 2 END, id")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets")
    suspend fun all(): List<BudgetEntity>

    @Query("DELETE FROM budgets WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AlertStateDao {
    /** Returns -1 if this threshold already fired for this budget period. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(state: AlertStateEntity): Long
}

@Dao
interface ParseTemplateDao {
    @Query("SELECT * FROM parse_templates WHERE bankId = :bankId AND enabled = 1 ORDER BY priority DESC, version DESC")
    suspend fun enabledFor(bankId: String): List<ParseTemplateEntity>

    @Insert
    suspend fun insert(template: ParseTemplateEntity): Long

    /** Formats learned from Review decisions. */
    @Query("SELECT * FROM parse_templates WHERE source = 'user' AND enabled = 1 ORDER BY id DESC")
    suspend fun learned(): List<ParseTemplateEntity>

    @Query("SELECT COUNT(*) FROM parse_templates WHERE source = 'user'")
    fun observeLearnedCount(): Flow<Int>

    @Query("SELECT EXISTS(SELECT 1 FROM parse_templates WHERE source = 'user' AND regex = :regex)")
    suspend fun existsLearned(regex: String): Boolean

    @Query("DELETE FROM parse_templates WHERE source = 'user'")
    suspend fun clearLearned()
}

@Dao
interface StatementDao {
    @Query("SELECT * FROM card_statements WHERE cardId = :cardId AND dueEpochDay = :dueEpochDay LIMIT 1")
    suspend fun find(cardId: Long, dueEpochDay: Long): CardStatementEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(s: CardStatementEntity): Long

    @Update
    suspend fun update(s: CardStatementEntity)

    @Query("SELECT * FROM card_statements WHERE cardId = :cardId")
    suspend fun forCard(cardId: Long): List<CardStatementEntity>

    @Query("DELETE FROM card_statements WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM card_statements WHERE id = :id")
    suspend fun get(id: Long): CardStatementEntity?

    /** Most recent statement of a card that is not fully paid. */
    @Query("SELECT * FROM card_statements WHERE cardId = :cardId AND paidMinor < totalMinor ORDER BY dueEpochDay DESC LIMIT 1")
    suspend fun latestOpen(cardId: Long): CardStatementEntity?

    @Query("SELECT * FROM card_statements WHERE paidMinor < totalMinor AND dueEpochDay >= :fromEpochDay ORDER BY dueEpochDay")
    fun observeOpen(fromEpochDay: Long): Flow<List<CardStatementEntity>>

    @Query("SELECT * FROM card_statements WHERE paidMinor < totalMinor AND dueEpochDay >= :fromEpochDay ORDER BY dueEpochDay")
    suspend fun open(fromEpochDay: Long): List<CardStatementEntity>
}

@Dao
interface IncomeSourceDao {
    @Query("SELECT * FROM income_sources WHERE `key` = :key")
    suspend fun get(key: String): IncomeSourceEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(s: IncomeSourceEntity): Long

    @Query("UPDATE income_sources SET amountMinor = :amountMinor WHERE `key` = :key")
    suspend fun setAmount(key: String, amountMinor: Long)

    @Query("SELECT * FROM income_sources ORDER BY isSalary DESC, label")
    fun observeAll(): Flow<List<IncomeSourceEntity>>
}

@Dao
interface RawSmsDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(sms: RawSmsEntity): Long

    @Query("SELECT id FROM raw_sms WHERE bodyHash = :hash LIMIT 1")
    suspend fun findIdByHash(hash: String): Long?

    /** Drops the stored text once a review is resolved; the hash stays for dedupe. */
    @Query("UPDATE raw_sms SET bodyCipher = NULL, status = :status WHERE id = :id")
    suspend fun clearBody(id: Long, status: String)

    /** Retention: wipe stored bodies older than the cutoff, keep the hash for dedupe. */
    @Query("UPDATE raw_sms SET bodyCipher = NULL WHERE receivedAt < :cutoffMillis")
    suspend fun purgeBodiesBefore(cutoffMillis: Long): Int
}

@Dao
interface MerchantRuleDao {
    @Query("SELECT * FROM merchant_rules WHERE pattern = :pattern LIMIT 1")
    suspend fun find(pattern: String): MerchantRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: MerchantRuleEntity): Long

    @Query("SELECT COUNT(*) FROM merchant_rules WHERE createdFrom = 'user'")
    fun observeUserRuleCount(): Flow<Int>

    @Query("DELETE FROM merchant_rules WHERE createdFrom = 'user'")
    suspend fun clearUserRules()
}

/** Whole-table reads and writes for encrypted backup / restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM cards WHERE isDemo = 0") suspend fun cards(): List<CardEntity>
    @Query("SELECT * FROM transactions WHERE source != 'DEMO'") suspend fun transactions(): List<TransactionEntity>
    @Query("SELECT * FROM raw_sms") suspend fun rawSms(): List<RawSmsEntity>
    @Query("SELECT * FROM merchant_rules") suspend fun merchantRules(): List<MerchantRuleEntity>
    @Query("SELECT * FROM budgets") suspend fun budgets(): List<BudgetEntity>
    @Query("SELECT * FROM alert_state") suspend fun alertStates(): List<AlertStateEntity>
    @Query("SELECT * FROM parse_templates WHERE source = 'user'") suspend fun learnedTemplates(): List<ParseTemplateEntity>
    @Query("SELECT * FROM card_statements") suspend fun statements(): List<CardStatementEntity>
    @Query("SELECT * FROM income_sources") suspend fun incomeSources(): List<IncomeSourceEntity>

    @Query("DELETE FROM transactions") suspend fun clearTransactions()
    @Query("DELETE FROM alert_state") suspend fun clearAlertStates()
    @Query("DELETE FROM budgets") suspend fun clearBudgets()
    @Query("DELETE FROM card_statements") suspend fun clearStatements()
    @Query("DELETE FROM merchant_rules") suspend fun clearMerchantRules()
    @Query("DELETE FROM parse_templates WHERE source = 'user'") suspend fun clearLearnedTemplates()
    @Query("DELETE FROM income_sources") suspend fun clearIncomeSources()
    @Query("DELETE FROM raw_sms") suspend fun clearRawSms()
    @Query("DELETE FROM cards") suspend fun clearCards()

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCards(list: List<CardEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertTransactions(list: List<TransactionEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertRawSms(list: List<RawSmsEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertMerchantRules(list: List<MerchantRuleEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertBudgets(list: List<BudgetEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertAlertStates(list: List<AlertStateEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertTemplates(list: List<ParseTemplateEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertStatements(list: List<CardStatementEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertIncomeSources(list: List<IncomeSourceEntity>)
}
