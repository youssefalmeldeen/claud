package com.cardsense.data.repo

import android.database.sqlite.SQLiteConstraintException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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
import com.cardsense.core.time.Period
import com.cardsense.data.db.BankDao
import com.cardsense.data.db.BudgetDao
import com.cardsense.data.db.BudgetEntity
import com.cardsense.data.db.CardDao
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CategoryDao
import com.cardsense.data.db.TransactionDao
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

    suspend fun deleteCard(card: Card) {
        cardDao.delete(
            CardEntity(card.id, card.bankId, card.last4.value, card.nickname, card.colorArgb, card.active, card.isDemo, card.kind, card.autoAdded)
        )
    }
}

@Singleton
class TransactionRepository @Inject constructor(private val dao: TransactionDao) {
    fun observeBetween(period: Period): Flow<List<Transaction>> =
        dao.observeBetween(period.start.toEpochMilli(), period.endExclusive.toEpochMilli())
            .map { list -> list.map { it.toDomain() } }

    fun observeRecent(limit: Int): Flow<List<Transaction>> =
        dao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    fun observePendingCount(): Flow<Int> = dao.observePendingCount()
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

    override suspend fun autoRecord(): Boolean = autoRecord.first()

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
    }
}
