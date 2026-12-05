package com.cardsense.data.sms

import androidx.room.withTransaction
import com.cardsense.core.model.Money
import com.cardsense.core.model.RawSmsStatus
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.Merchants
import com.cardsense.core.parse.TemplateLearner
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.SeedData
import com.cardsense.data.db.toDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class PendingItem(val transaction: Transaction, val smsText: String?, val sender: String?) {
    /** A fixed-income notice whose amount the user has to type once. */
    val needsIncomeAmount: Boolean get() = transaction.categoryId == "income" && transaction.amount.minor == 0L
}

/**
 * The Review queue: transactions the parser was not sure about.
 *
 * Every decision is also learned: the message becomes a template (see core
 * TemplateLearner), so the next message of the same shape is handled the same way
 * without asking. Income amounts typed here are remembered per income source.
 */
@Singleton
class ReviewRepository @Inject constructor(private val db: CardSenseDatabase) {

    fun observePending(): Flow<List<PendingItem>> = db.transactionDao().observePending().map { rows ->
        rows.map { PendingItem(it.txn.toDomain(), it.rawBody?.toString(Charsets.UTF_8), it.rawSender) }
    }

    /** Confirms the transaction as a successful one of [type]; the stored SMS text is then deleted. */
    suspend fun confirm(item: PendingItem, type: TransactionType) {
        learn(item, TemplateLearner.Decision(type))
        resolve(item, type, excluded = false)
    }

    /** Confirms everything waiting in Review as parsed (income without an amount stays). */
    suspend fun confirmAll(items: List<PendingItem>) {
        items.filterNot { it.needsIncomeAmount }.forEach { confirm(it, it.transaction.type) }
    }

    /** Keeps the record but excludes it from all budget totals. */
    suspend fun markNotSpending(item: PendingItem) {
        learn(item, TemplateLearner.Decision(item.transaction.type, excluded = true))
        resolve(item, item.transaction.type, excluded = true)
    }

    /** Removes it entirely (e.g. not a real transaction); messages of this shape are ignored from now on. */
    suspend fun discard(item: PendingItem) {
        if (!item.needsIncomeAmount) learn(item, TemplateLearner.Decision(item.transaction.type, ignore = true))
        db.withTransaction {
            val raw = rawId(item)
            db.transactionDao().delete(item.transaction.id)
            raw?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.IGNORED.name) }
        }
    }

    /**
     * Sets the amount of a fixed-income notice and remembers it for that source, so the
     * next notice is recorded automatically. Other entries of the same source still
     * waiting for an amount get it too.
     */
    suspend fun setIncomeAmount(item: PendingItem, amountMinor: Long) = db.withTransaction {
        val label = item.transaction.merchantRaw
        db.incomeSourceDao().setAmount(Merchants.key(label), amountMinor)
        val dao = db.transactionDao()
        (dao.incomeWithoutAmount(label).map { it.id } + item.transaction.id).distinct().forEach { id ->
            val t = dao.get(id) ?: return@forEach
            dao.update(t.copy(amountMinor = amountMinor, amountBaseMinor = amountMinor, status = TransactionStatus.SUCCESS, reviewed = true))
            t.rawSmsId?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.PARSED.name) }
        }
    }

    private suspend fun resolve(item: PendingItem, type: TransactionType, excluded: Boolean) = db.withTransaction {
        db.transactionDao().resolveReview(item.transaction.id, TransactionStatus.SUCCESS.name, type.name, excluded)
        rawId(item)?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.PARSED.name) }
    }

    /** Turns the reviewed SMS into a learned template (skipped if it adds nothing new). */
    private suspend fun learn(item: PendingItem, decision: TemplateLearner.Decision) {
        val body = item.smsText ?: return
        if (item.needsIncomeAmount) return
        val t = item.transaction
        val card = t.cardId?.let { db.cardDao().get(it) }
        val template = TemplateLearner.learn(
            body = body,
            amount = if (decision.ignore) null else Money(t.amount.minor, t.amount.currency),
            last4 = card?.last4,
            bankId = card?.bankId ?: SeedData.OTHER_BANK_ID,
            decision = decision,
        ) ?: return
        val dao = db.parseTemplateDao()
        if (!dao.existsLearned(template.pattern)) dao.insert(LearnedTemplates.toEntity(template))
    }

    private suspend fun rawId(item: PendingItem): Long? = db.transactionDao().get(item.transaction.id)?.rawSmsId
}
