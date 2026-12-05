package com.cardsense.data.repo

import android.database.sqlite.SQLiteConstraintException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Bank
import com.cardsense.core.model.Budget
import com.cardsense.core.model.BudgetPeriod
import com.cardsense.core.model.BudgetScope
import com.cardsense.core.model.Card
import com.cardsense.core.model.Category
import com.cardsense.core.model.Last4
import com.cardsense.core.model.ThemeMode
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.model.RawSmsStatus
import com.cardsense.core.parse.Merchants
import com.cardsense.core.parse.Senders
import com.cardsense.core.time.Period
import com.cardsense.data.db.BankDao
import com.cardsense.data.db.BudgetDao
import com.cardsense.data.db.BudgetEntity
import com.cardsense.data.db.CardDao
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CategoryDao
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.MerchantRuleEntity
import com.cardsense.data.db.TransactionDao
import com.cardsense.data.db.TransactionEntity
import com.cardsense.data.sms.TransactionLinker
import androidx.room.withTransaction
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import com.cardsense.data.db.toDomain
import com.cardsense.data.sms.ReviewPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

class DuplicateCardException : Exception("Card already exists")

@Singleton
class CardRepository @Inject constructor(
    private val cardDao: CardDao,
    private val bankDao: BankDao,
) {
    fun observeCards(): Flow<List<Card>> = cardDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeBanks(): Flow<List<Bank>> = bankDao.observeAll().map { list -> list.map { it.toDomain() } }

    /** Only the validated last 4 digits ever reach the database. */
    suspend fun addCard(
        bankId: String,
        last4: Last4,
        nickname: String,
        colorArgb: Long,
        kind: AccountKind = AccountKind.CARD,
    ): Long = try {
        cardDao.insert(
            CardEntity(bankId = bankId, last4 = last4.value, nickname = nickname.trim(), colorArgb = colorArgb, kind = kind)
        )
    } catch (e: SQLiteConstraintException) {
        throw DuplicateCardException()
    }

    suspend fun updateCard(card: Card, nickname: String, colorArgb: Long) {
        cardDao.update(
            CardEntity(card.id, card.bankId, card.last4.value, nickname.trim().ifEmpty { card.nickname }, colorArgb, card.active, card.isDemo, card.kind, autoAdded = false)
        )
    }

    suspend fun deleteCard(card: Card) {
        cardDao.delete(
            CardEntity(card.id, card.bankId, card.last4.value, card.nickname, card.colorArgb, card.active, card.isDemo, card.kind, card.autoAdded)
        )
    }
}

/** Everything the transaction editor can change. Amounts are unsigned minor units. */
data class TransactionEdit(
    val amountMinor: Long,
    val currency: String,
    /** EGP value; null for a foreign amount whose EGP value is unknown. */
    val amountBaseMinor: Long?,
    val merchant: String,
    val categoryId: String?,
    val type: TransactionType,
    val cardId: Long?,
    val occurredAt: Instant,
    val note: String?,
    val excluded: Boolean,
    /** Learn this category for the merchant and apply it to its other transactions. */
    val rememberCategory: Boolean,
)

@Singleton
class TransactionRepository @Inject constructor(
    private val dao: TransactionDao,
    private val db: CardSenseDatabase,
) {
    private val linker = TransactionLinker(db)

    fun observeBetween(period: Period): Flow<List<Transaction>> =
        dao.observeBetween(period.start.toEpochMilli(), period.endExclusive.toEpochMilli())
            .map { list -> list.map { it.toDomain() } }

    fun observeRecent(limit: Int): Flow<List<Transaction>> =
        dao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    fun observe(id: Long): Flow<Transaction?> = dao.observeById(id).map { it?.toDomain() }

    suspend fun get(id: Long): Transaction? = dao.get(id)?.toDomain()

    /** The purchase a refund points at, or the refunds/reversals pointing at a purchase. */
    suspend fun related(id: Long): List<Transaction> {
        val t = dao.get(id) ?: return emptyList()
        val parent = t.linkedTxnId?.let { dao.get(it) }
        return listOfNotNull(parent?.toDomain()) + dao.linkedTo(id).map { it.toDomain() }
    }

    suspend fun all(): List<Transaction> = dao.allBetween(0, Long.MAX_VALUE).map { it.toDomain() }

    suspend fun allBetween(period: Period): List<Transaction> =
        dao.allBetween(period.start.toEpochMilli(), period.endExclusive.toEpochMilli()).map { it.toDomain() }

    /** Saves an edit, or creates a manual transaction when [id] is null. Returns the id. */
    suspend fun save(id: Long?, edit: TransactionEdit): Long = db.withTransaction {
        val merchant = edit.merchant.trim().ifEmpty { "—" }
        val savedId = if (id == null) {
            dao.insert(
                TransactionEntity(
                    cardId = edit.cardId,
                    rawSmsId = null,
                    amountMinor = edit.amountMinor,
                    currency = edit.currency,
                    amountBaseMinor = edit.amountBaseMinor,
                    merchantRaw = merchant,
                    merchantDisplay = merchant,
                    categoryId = edit.categoryId,
                    type = edit.type,
                    status = TransactionStatus.SUCCESS,
                    occurredAt = edit.occurredAt.toEpochMilli(),
                    source = TransactionSource.MANUAL,
                    confidence = 1f,
                    reviewed = true,
                    excluded = edit.excluded,
                    note = edit.note?.trim()?.ifEmpty { null },
                    linkedTxnId = null,
                    dedupeKey = "manual:" + UUID.randomUUID(),
                )
            )
        } else {
            linker.unlink(id)
            val current = dao.get(id) ?: return@withTransaction id
            dao.update(
                current.copy(
                    cardId = edit.cardId,
                    amountMinor = edit.amountMinor,
                    currency = edit.currency,
                    amountBaseMinor = edit.amountBaseMinor,
                    merchantDisplay = merchant,
                    merchantRaw = if (current.source == TransactionSource.MANUAL) merchant else current.merchantRaw,
                    categoryId = edit.categoryId,
                    type = edit.type,
                    // Editing confirms it: a pending item now counts; a REVERSED purchase stays reversed.
                    status = if (current.status == TransactionStatus.PENDING_REVIEW) TransactionStatus.SUCCESS else current.status,
                    occurredAt = edit.occurredAt.toEpochMilli(),
                    reviewed = true,
                    excluded = edit.excluded,
                    note = edit.note?.trim()?.ifEmpty { null },
                )
            )
            current.rawSmsId?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.PARSED.name) }
            id
        }
        if (edit.type == TransactionType.REFUND || edit.type == TransactionType.REVERSAL) linker.link(savedId)
        if (edit.rememberCategory && edit.categoryId != null) {
            val raw = dao.get(savedId)?.merchantRaw ?: merchant
            learnCategory(raw, edit.categoryId)
        }
        savedId
    }

    /** Swipe action: count / stop counting a transaction. */
    suspend fun setExcluded(id: Long, excluded: Boolean) = dao.setExcluded(id, excluded)

    suspend fun delete(id: Long) = db.withTransaction {
        linker.unlink(id)
        linker.detachChildren(id)
        dao.delete(id)
    }

    /** Stores a user rule for [merchantRaw] and recategorizes that merchant's existing transactions. */
    private suspend fun learnCategory(merchantRaw: String, categoryId: String) {
        val key = Merchants.key(merchantRaw)
        if (key.isEmpty()) return
        val existing = db.merchantRuleDao().find(key)
        db.merchantRuleDao().upsert(
            MerchantRuleEntity(id = existing?.id ?: 0, pattern = key, categoryId = categoryId, createdFrom = "user", hits = (existing?.hits ?: 0) + 1)
        )
        val ids = dao.merchantIndex().filter { Merchants.key(it.merchantRaw) == key }.map { it.id }
        ids.chunked(500).forEach { dao.setCategory(it, categoryId) }
    }
}

@Singleton
class CategoryRepository @Inject constructor(private val dao: CategoryDao) {
    fun observeAll(): Flow<List<Category>> = dao.observeAll().map { list -> list.map { it.toDomain() } }
}

@Singleton
class BudgetRepository @Inject constructor(private val dao: BudgetDao) {
    fun observeMonthlyOverall(): Flow<Budget?> = dao.observeOverallMonthly().map { it?.toDomain() }

    suspend fun getMonthlyOverall(): Budget? =
        dao.find(BudgetScope.OVERALL.name, "", BudgetPeriod.MONTHLY.name)?.toDomain()

    fun observeAll(): Flow<List<Budget>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    /** Creates or updates the monthly budget for a category/card (or overall when [ref] is ""). */
    suspend fun setMonthly(scope: BudgetScope, ref: String, limitMinor: Long) {
        require(limitMinor > 0) { "Budget must be positive" }
        val existing = dao.find(scope.name, ref, BudgetPeriod.MONTHLY.name)
        if (existing == null) {
            dao.insert(BudgetEntity(scope = scope, scopeRefId = ref, period = BudgetPeriod.MONTHLY, limitMinor = limitMinor, currency = "EGP"))
        } else {
            dao.update(existing.copy(limitMinor = limitMinor))
        }
    }

    suspend fun delete(budget: Budget) = dao.delete(budget.id)

    suspend fun setMonthlyOverall(limitMinor: Long, currency: String) {
        require(limitMinor > 0) { "Budget must be positive" }
        val existing = dao.find(BudgetScope.OVERALL.name, "", BudgetPeriod.MONTHLY.name)
        if (existing == null) {
            dao.insert(BudgetEntity(scope = BudgetScope.OVERALL, scopeRefId = "", period = BudgetPeriod.MONTHLY, limitMinor = limitMinor, currency = currency))
        } else {
            dao.update(existing.copy(limitMinor = limitMinor, currency = currency))
        }
    }
}

data class CycleSettings(val monthStartDay: Int, val salaryDates: List<LocalDate>)

/** Non-sensitive preferences only (no amounts, no SMS text). */
@Singleton
class SettingsRepository @Inject constructor(private val store: DataStore<Preferences>) : ReviewPolicy {
    val themeMode: Flow<ThemeMode> = store.data.map { prefs ->
        prefs[THEME]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK
    }

    /** Record every detected transaction straight away (default), or send unclear ones to Review. */
    val autoRecord: Flow<Boolean> = store.data.map { it[AUTO_RECORD] ?: true }
    val notifyTransactions: Flow<Boolean> = store.data.map { it[NOTIFY_TXN] ?: true }
    val notifyBudget: Flow<Boolean> = store.data.map { it[NOTIFY_BUDGET] ?: true }

    /** Budget alert levels in percent, e.g. [50, 80, 100]. */
    val alertThresholds: Flow<List<Int>> = store.data.map { prefs ->
        (prefs[THRESHOLDS] ?: "80,100").split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..200 }.distinct().sorted()
            .ifEmpty { listOf(100) }
    }
    val dailySummary: Flow<Boolean> = store.data.map { it[DAILY_SUMMARY] ?: true }
    val weeklySummary: Flow<Boolean> = store.data.map { it[WEEKLY_SUMMARY] ?: true }
    val appLock: Flow<Boolean> = store.data.map { it[APP_LOCK] ?: false }
    /** Day (epoch day) a summary was last posted, so it is posted once a day. */
    val lastSummaryDay: Flow<Long> = store.data.map { it[LAST_SUMMARY] ?: 0L }

    suspend fun setAlertThresholds(levels: List<Int>) {
        store.edit { it[THRESHOLDS] = levels.distinct().sorted().joinToString(",") }
    }

    suspend fun setDailySummary(on: Boolean) {
        store.edit { it[DAILY_SUMMARY] = on }
    }

    suspend fun setWeeklySummary(on: Boolean) {
        store.edit { it[WEEKLY_SUMMARY] = on }
    }

    suspend fun setAppLock(on: Boolean) {
        store.edit { it[APP_LOCK] = on }
    }

    suspend fun setLastSummaryDay(day: Long) {
        store.edit { it[LAST_SUMMARY] = day }
    }

    /** Only SMS from these senders are read (comma-separated). */
    val allowedSenders: Flow<String> = store.data.map { it[SENDERS] ?: Senders.DEFAULT }

    suspend fun setAllowedSenders(list: String) {
        store.edit { it[SENDERS] = list.split(',').map { s -> s.trim() }.filter { s -> s.isNotEmpty() }.joinToString(", ") }
    }

    override suspend fun autoRecord(): Boolean = autoRecord.first()

    /** Pay cycle: the nominal start day and the days a salary actually arrived. */
    val cycle: Flow<CycleSettings> = store.data.map { prefs ->
        CycleSettings(
            monthStartDay = (prefs[MONTH_START] ?: 1).coerceIn(1, 31),
            salaryDates = prefs[SALARY_DATES].orEmpty().split(',').mapNotNull { it.toLongOrNull()?.let(LocalDate::ofEpochDay) },
        )
    }

    suspend fun setMonthStartDay(day: Int) {
        store.edit { it[MONTH_START] = day.coerceIn(1, 31) }
    }

    /** Remembers the day a salary arrived (last 24 kept). */
    suspend fun addSalaryDate(date: LocalDate) {
        store.edit { prefs ->
            val days = prefs[SALARY_DATES].orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toMutableSet()
            days += date.toEpochDay()
            prefs[SALARY_DATES] = days.sorted().takeLast(24).joinToString(",")
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME] = mode.name }
    }

    suspend fun setAutoRecord(on: Boolean) {
        store.edit { it[AUTO_RECORD] = on }
    }

    suspend fun setNotifyTransactions(on: Boolean) {
        store.edit { it[NOTIFY_TXN] = on }
    }

    suspend fun setNotifyBudget(on: Boolean) {
        store.edit { it[NOTIFY_BUDGET] = on }
    }

    private companion object {
        val THEME = stringPreferencesKey("theme_mode")
        val AUTO_RECORD = booleanPreferencesKey("auto_record")
        val NOTIFY_TXN = booleanPreferencesKey("notify_transactions")
        val NOTIFY_BUDGET = booleanPreferencesKey("notify_budget")
        val MONTH_START = intPreferencesKey("month_start_day")
        val SENDERS = stringPreferencesKey("allowed_senders")
        val THRESHOLDS = stringPreferencesKey("alert_thresholds")
        val DAILY_SUMMARY = booleanPreferencesKey("daily_summary")
        val WEEKLY_SUMMARY = booleanPreferencesKey("weekly_summary")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val LAST_SUMMARY = longPreferencesKey("last_summary_day")
        val SALARY_DATES = stringPreferencesKey("salary_dates")
    }
}
