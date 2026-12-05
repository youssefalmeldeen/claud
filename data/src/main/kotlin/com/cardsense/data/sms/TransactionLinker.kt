package com.cardsense.data.sms

import com.cardsense.core.calc.RefundMatcher
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.toDomain
import java.time.Duration

/**
 * Keeps refund/reversal links consistent (call inside a database transaction):
 *  - [link]: ties a refund or reversal to its purchase; a reversal flips that purchase to REVERSED
 *    so it stops counting (the reversal row itself counts 0).
 *  - [unlink]: undoes that, e.g. before an edit or delete.
 *  - [detachChildren]: before deleting a purchase, clears refunds that point at it.
 */
class TransactionLinker(private val db: CardSenseDatabase) {

    suspend fun link(id: Long): Long? {
        val dao = db.transactionDao()
        val entity = dao.get(id) ?: return null
        val txn = entity.toDomain()
        if (txn.status != TransactionStatus.SUCCESS) return null
        if (txn.type != TransactionType.REFUND && txn.type != TransactionType.REVERSAL) return null
        val from = entity.occurredAt - WINDOW.toMillis()
        val candidates = dao.between(from, entity.occurredAt + 1).map { it.toDomain() }
        val taken = dao.linkedIds().toMutableSet().apply { entity.linkedTxnId?.let { remove(it) } }
        val original = RefundMatcher.findOriginal(txn, candidates, taken, WINDOW) ?: return null
        dao.setLinked(id, original.id)
        if (txn.type == TransactionType.REVERSAL) dao.setStatus(original.id, TransactionStatus.REVERSED.name)
        return original.id
    }

    suspend fun unlink(id: Long) {
        val dao = db.transactionDao()
        val entity = dao.get(id) ?: return
        val originalId = entity.linkedTxnId ?: return
        if (entity.type == TransactionType.REVERSAL) {
            val original = dao.get(originalId)
            if (original?.status == TransactionStatus.REVERSED) dao.setStatus(originalId, TransactionStatus.SUCCESS.name)
        }
        dao.setLinked(id, null)
    }

    suspend fun detachChildren(originalId: Long) {
        val dao = db.transactionDao()
        dao.linkedTo(originalId).forEach { dao.setLinked(it.id, null) }
    }

    private companion object {
        val WINDOW: Duration = Duration.ofDays(90)
    }
}
