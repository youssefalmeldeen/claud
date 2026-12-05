package com.cardsense.data.repo

import com.cardsense.core.parse.Merchants
import com.cardsense.data.db.CardStatementEntity
import com.cardsense.data.db.IncomeSourceEntity
import com.cardsense.data.db.IncomeSourceDao
import com.cardsense.data.db.ParseTemplateDao
import com.cardsense.data.db.StatementDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A credit-card bill as the UI shows it. */
data class CardBill(
    val id: Long,
    val cardId: Long,
    val currency: String,
    val totalMinor: Long,
    val minDueMinor: Long,
    val paidMinor: Long,
    val dueDate: LocalDate,
) {
    val remainingMinor: Long get() = (totalMinor - paidMinor).coerceAtLeast(0)
    val minimumMet: Boolean get() = paidMinor >= minDueMinor
}

fun CardStatementEntity.toBill() = CardBill(id, cardId, currency, totalMinor, minDueMinor, paidMinor, LocalDate.ofEpochDay(dueEpochDay))

@Singleton
class BillRepository @Inject constructor(private val dao: StatementDao) {
    /** Unpaid bills due today or later (plus up to a week overdue). */
    fun observeOpen(today: LocalDate): Flow<List<CardBill>> =
        dao.observeOpen(today.minusDays(7).toEpochDay()).map { list -> list.map { it.toBill() } }

    suspend fun markPaid(bill: CardBill) {
        dao.get(bill.id)?.let { dao.update(it.copy(paidMinor = it.totalMinor)) }
    }
}

data class IncomeSource(val key: String, val label: String, val amountMinor: Long?, val isSalary: Boolean)

@Singleton
class IncomeRepository @Inject constructor(private val dao: IncomeSourceDao) {
    fun observeSources(): Flow<List<IncomeSource>> =
        dao.observeAll().map { list -> list.map { IncomeSource(it.key, it.label, it.amountMinor, it.isSalary) } }

    suspend fun setAmount(source: IncomeSource, amountMinor: Long) = dao.setAmount(source.key, amountMinor)

    /** For tests and manual setup: make sure a source exists. */
    suspend fun ensure(label: String, isSalary: Boolean) {
        dao.insert(IncomeSourceEntity(Merchants.key(label), label, null, isSalary))
    }
}

@Singleton
class LearnedFormatsRepository @Inject constructor(private val dao: ParseTemplateDao) {
    fun observeCount(): Flow<Int> = dao.observeLearnedCount()
    suspend fun forgetAll() = dao.clearLearned()
}
