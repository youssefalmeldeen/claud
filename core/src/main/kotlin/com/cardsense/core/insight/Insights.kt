package com.cardsense.core.insight

import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.model.Transaction
import com.cardsense.core.parse.Merchants
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil

/** Month-end estimate: spent so far ÷ days elapsed × days in the period. Hidden before 5 days. */
object Projection {
    const val MIN_DAYS = 5

    fun estimateMinor(spentMinor: Long, daysElapsed: Int, daysInPeriod: Int): Long? {
        if (daysElapsed < MIN_DAYS || daysInPeriod <= 0 || spentMinor <= 0) return null
        return spentMinor * daysInPeriod / daysElapsed.coerceAtMost(daysInPeriod)
    }
}

/** How much can still be spent per day until the cycle ends without passing the budget. */
object SafeToSpend {
    /** [daysLeft] counts today. Null without a budget; 0 when the budget is used up. */
    fun perDayMinor(budgetMinor: Long?, spentMinor: Long, daysLeft: Int): Long? {
        if (budgetMinor == null || budgetMinor <= 0) return null
        val left = budgetMinor - spentMinor
        if (left <= 0) return 0
        return left / daysLeft.coerceAtLeast(1)
    }
}

/** A repeating charge: same merchant, similar amount, roughly the same day each month. */
data class Recurring(
    val merchant: String,
    val typicalMinor: Long,
    val dayOfMonth: Int,
    val months: Int,
    val lastDate: LocalDate,
    val nextDate: LocalDate,
    val categoryId: String?,
)

object RecurringDetector {
    /**
     * Looks for merchants charged in at least [minMonths] different months, with amounts
     * within 15% of their median and charge days within ±4 days of each other.
     */
    fun detect(transactions: List<Transaction>, zone: ZoneId, minMonths: Int = 2): List<Recurring> =
        transactions.filter(SpendingRules::isSpending)
            .groupBy { Merchants.key(it.merchantRaw) }
            .filterKeys { it.isNotEmpty() }
            .mapNotNull { (_, list) ->
                val byMonth = list.groupBy { java.time.YearMonth.from(it.occurredAt.atZone(zone)) }
                if (byMonth.size < minMonths) return@mapNotNull null
                // One charge per month: the one closest to the median amount.
                val amounts = list.map { it.amount.minor }.sorted()
                val median = amounts[amounts.size / 2]
                val monthly = byMonth.values.map { m -> m.minByOrNull { abs(it.amount.minor - median) }!! }
                if (monthly.any { abs(it.amount.minor - median) > median * 15 / 100 }) return@mapNotNull null
                val days = monthly.map { it.occurredAt.atZone(zone).dayOfMonth }.sorted()
                if (days.last() - days.first() > 8) return@mapNotNull null
                val last = monthly.maxByOrNull { it.occurredAt }!!
                val lastDate = last.occurredAt.atZone(zone).toLocalDate()
                val day = days[days.size / 2]
                val nextMonth = lastDate.plusMonths(1)
                Recurring(
                    merchant = last.merchantDisplay,
                    typicalMinor = median,
                    dayOfMonth = day,
                    months = byMonth.size,
                    lastDate = lastDate,
                    nextDate = nextMonth.withDayOfMonth(minOf(day, nextMonth.lengthOfMonth())),
                    categoryId = last.categoryId,
                )
            }
            .sortedBy { it.nextDate }
}

object UnusualDetector {
    /**
     * Unusual purchases in [candidates]: above the 95th percentile of the category over
     * [history] (needs at least 20 purchases), otherwise above 3× the category median
     * (needs at least 5). Small amounts (< 200 EGP) are never flagged.
     */
    fun unusual(candidates: List<Transaction>, history: List<Transaction>, minMinor: Long = 20_000): List<Transaction> {
        val byCat = history.filter(SpendingRules::isSpending).groupBy { it.categoryId }
            .mapValues { (_, l) -> l.map { it.amount.minor }.sorted() }
        return candidates.filter(SpendingRules::isSpending).filter { t ->
            if (t.amount.minor < minMinor) return@filter false
            val sample = byCat[t.categoryId] ?: return@filter false
            val others = sample - t.amount.minor
            when {
                others.size >= 20 -> t.amount.minor > percentile(others, 95)
                others.size >= 5 -> t.amount.minor > others[others.size / 2] * 3
                else -> false
            }
        }
    }

    fun percentile(sorted: List<Long>, p: Int): Long {
        if (sorted.isEmpty()) return 0
        val rank = ceil(p / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}

/** Days between two dates, inclusive of both. */
fun daysInclusive(from: LocalDate, to: LocalDate): Int = (ChronoUnit.DAYS.between(from, to) + 1).toInt()
