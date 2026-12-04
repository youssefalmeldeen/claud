package com.cardsense.data.repo

import androidx.room.withTransaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.TransactionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Sample data for the Phase 1 UI prototype. Every demo row is flagged (source = DEMO,
 * isDemo = true) and removed in one step, so it can never mix with real transactions.
 * Merchant names are generic placeholders, not real SMS content.
 */
@Singleton
class DemoDataRepository @Inject constructor(
    private val db: CardSenseDatabase,
    private val budgets: BudgetRepository,
    private val clock: Clock,
    private val periods: PeriodCalculator,
) {
    fun observeActive(): Flow<Boolean> = db.transactionDao().observeDemoCount().map { it > 0 }

    suspend fun load() {
        insertDemoRows()
        if (budgets.getMonthlyOverall() == null) budgets.setMonthlyOverall(2_000_000, "EGP") // 20,000 EGP
    }

    private suspend fun insertDemoRows() = db.withTransaction {
        val cards = db.cardDao()
        val dailyId = cards.find("cib", "0001")?.id
            ?: cards.insert(CardEntity(bankId = "cib", last4 = "0001", nickname = "Demo · Daily", colorArgb = 0xFF2F7BFF, isDemo = true))
        val onlineId = cards.find("nbe", "0002")?.id
            ?: cards.insert(CardEntity(bankId = "nbe", last4 = "0002", nickname = "Demo · Online", colorArgb = 0xFF22D3EE, isDemo = true))

        val rnd = Random(42)
        val today = periods.localDate(clock.instant())
        val rows = mutableListOf<TransactionEntity>()
        var n = 0

        fun add(
            daysAgo: Long, card: Long, merchant: String, category: String, minor: Long,
            type: TransactionType = TransactionType.PURCHASE,
            status: TransactionStatus = TransactionStatus.SUCCESS,
            linked: Long? = null,
        ) {
            val time = LocalTime.of(9 + rnd.nextInt(13), rnd.nextInt(60))
            val at = today.minusDays(daysAgo).atTime(time).atZone(periods.zone).toInstant()
            rows += TransactionEntity(
                cardId = card, rawSmsId = null, amountMinor = minor, currency = "EGP", amountBaseMinor = minor,
                merchantRaw = merchant, merchantDisplay = merchant, categoryId = category, type = type,
                status = status, occurredAt = at.toEpochMilli(), source = TransactionSource.DEMO,
                confidence = 1f, reviewed = true, excluded = false, note = null, linkedTxnId = linked,
                dedupeKey = "demo-${n++}",
            )
        }

        // (merchant, category, EGP range)
        val pool = listOf(
            Triple("Supermarket", "groceries", 250..2_200),
            Triple("Corner café", "restaurants", 60..450),
            Triple("Restaurant", "restaurants", 300..1_400),
            Triple("Fuel station", "fuel", 400..1_200),
            Triple("Ride hailing", "transportation", 45..260),
            Triple("Pharmacy", "healthcare", 80..900),
            Triple("Clothing store", "shopping", 600..3_500),
            Triple("Online marketplace", "online_shopping", 200..2_800),
            Triple("Streaming service", "entertainment", 120..240),
            Triple("Electricity bill", "utilities", 350..900),
        )
        for (daysAgo in 0L..44L) {
            repeat(rnd.nextInt(0, 4)) {
                val (merchant, category, range) = pool[rnd.nextInt(pool.size)]
                val online = category == "online_shopping" || category == "entertainment"
                add(
                    daysAgo, if (online) onlineId else dailyId, merchant, category,
                    (rnd.nextInt(range.first, range.last + 1)) * 100L + rnd.nextInt(0, 100),
                    if (online) TransactionType.ONLINE_PURCHASE else TransactionType.PURCHASE,
                )
            }
        }
        // Edge cases the UI must show correctly:
        add(3, dailyId, "ATM", "atm", 200_000, TransactionType.ATM_WITHDRAWAL)
        add(2, onlineId, "Online marketplace", "online_shopping", 150_000, TransactionType.ONLINE_PURCHASE, TransactionStatus.DECLINED)
        add(5, dailyId, "Clothing store", "shopping", 89_900, TransactionType.REFUND)
        add(1, dailyId, "Bank fee", "other", 1_500, TransactionType.FEE)
        add(4, onlineId, "Online marketplace", "online_shopping", 64_000, TransactionType.ONLINE_PURCHASE, TransactionStatus.REVERSED)

        db.transactionDao().insertAll(rows)
    }

    suspend fun clear() = db.withTransaction {
        db.transactionDao().deleteDemo()
        db.cardDao().deleteDemo()
    }
}
