package com.cardsense.data.sms

import androidx.room.withTransaction
import com.cardsense.core.model.RawSmsStatus
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.toDomain
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class PendingItem(val transaction: Transaction, val smsText: String?, val sender: String?)

/** The Review queue: transactions the parser was not sure about. */
@Singleton
class ReviewRepository @Inject constructor(private val db: CardSenseDatabase) {

    fun observePending(): Flow<List<PendingItem>> = db.transactionDao().observePending().map { rows ->
        rows.map { PendingItem(it.txn.toDomain(), it.rawBody?.toString(Charsets.UTF_8), it.rawSender) }
    }

    /** Confirms the transaction as a successful one of [type]; the stored SMS text is then deleted. */
    suspend fun confirm(item: PendingItem, type: TransactionType) = resolve(item, type, excluded = false)

    /** Confirms everything waiting in Review as parsed. */
    suspend fun confirmAll() = db.withTransaction {
        db.transactionDao().pendingIds().forEach { id ->
            val txn = db.transactionDao().get(id) ?: return@forEach
            db.transactionDao().resolveReview(id, TransactionStatus.SUCCESS.name, txn.type.name, false)
            txn.rawSmsId?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.PARSED.name) }
        }
    }

    /** Keeps the record but excludes it from all budget totals. */
    suspend fun markNotSpending(item: PendingItem) = resolve(item, item.transaction.type, excluded = true)

    /** Removes it entirely (e.g. not a real transaction). The hash is kept so it is not re-imported. */
    suspend fun discard(item: PendingItem) = db.withTransaction {
        val raw = rawId(item)
        db.transactionDao().delete(item.transaction.id)
        raw?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.IGNORED.name) }
    }

    private suspend fun resolve(item: PendingItem, type: TransactionType, excluded: Boolean) = db.withTransaction {
        db.transactionDao().resolveReview(item.transaction.id, TransactionStatus.SUCCESS.name, type.name, excluded)
        rawId(item)?.let { db.rawSmsDao().clearBody(it, RawSmsStatus.PARSED.name) }
    }

    private suspend fun rawId(item: PendingItem): Long? = db.transactionDao().get(item.transaction.id)?.rawSmsId
}
