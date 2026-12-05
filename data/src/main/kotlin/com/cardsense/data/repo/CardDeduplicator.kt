package com.cardsense.data.repo

import androidx.room.withTransaction
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.BudgetScope
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.SeedData
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One card or account per set of last-4 digits.
 *
 * Earlier versions could add the same card twice: once under "Other bank" (when the
 * message format was not known yet) and again under its real bank. [ensure] stops that
 * for new messages; [mergeDuplicates] folds existing duplicates into one, moving their
 * transactions, statements and budgets. Two cards the user added by hand under two
 * different real banks are left alone (that can be genuine).
 */
@Singleton
class CardDeduplicator @Inject constructor(private val db: CardSenseDatabase) {

    /** Returns the card for these digits, reusing (and upgrading) an existing one when possible. */
    suspend fun ensure(bankId: String, last4: String, kind: AccountKind, nickname: String, colorArgb: Long): CardEntity {
        val cards = db.cardDao()
        cards.find(bankId, last4)?.let { return it }
        val same = cards.findByLast4(last4).filter { !it.isDemo }
        if (same.isNotEmpty()) {
            val keep = same.firstOrNull { it.bankId == bankId } ?: same.first()
            // Found first through an unknown format: now we know the real bank.
            if (keep.bankId == SeedData.OTHER_BANK_ID && bankId != SeedData.OTHER_BANK_ID) {
                val upgraded = keep.copy(bankId = bankId, kind = kind)
                cards.update(upgraded)
                return upgraded
            }
            return keep
        }
        val id = cards.insert(
            CardEntity(bankId = bankId, last4 = last4, nickname = nickname, colorArgb = colorArgb, kind = kind, autoAdded = true)
        )
        return cards.get(id)!!
    }

    /** Merges existing duplicates. Returns how many cards were removed. */
    suspend fun mergeDuplicates(): Int = db.withTransaction {
        var removed = 0
        db.cardDao().allReal().groupBy { it.last4 }.values.filter { it.size > 1 }.forEach { group ->
            val manualRealBanks = group.filter { !it.autoAdded && it.bankId != SeedData.OTHER_BANK_ID }.map { it.bankId }.distinct()
            if (manualRealBanks.size > 1) return@forEach
            val keep = group.sortedWith(
                compareBy<CardEntity>({ it.bankId == SeedData.OTHER_BANK_ID }, { it.autoAdded }, { it.id })
            ).first()
            group.filter { it.id != keep.id }.forEach { dup ->
                moveEverything(dup.id, keep.id)
                db.cardDao().deleteById(dup.id)
                removed++
            }
        }
        removed
    }

    private suspend fun moveEverything(from: Long, to: Long) {
        db.transactionDao().moveCard(from, to)
        val statements = db.statementDao()
        statements.forCard(from).forEach { st ->
            val clash = statements.find(to, st.dueEpochDay)
            if (clash == null) {
                statements.update(st.copy(cardId = to))
            } else {
                statements.update(clash.copy(paidMinor = maxOf(clash.paidMinor, st.paidMinor), remindedMask = clash.remindedMask or st.remindedMask))
                statements.delete(st.id)
            }
        }
        val budgets = db.budgetDao()
        budgets.all().filter { it.scope == BudgetScope.CARD && it.scopeRefId == from.toString() }.forEach { b ->
            if (budgets.find(BudgetScope.CARD.name, to.toString(), b.period.name) == null) {
                budgets.update(b.copy(scopeRefId = to.toString()))
            } else {
                budgets.delete(b.id)
            }
        }
    }
}
