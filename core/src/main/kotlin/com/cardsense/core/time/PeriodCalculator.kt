package com.cardsense.core.time

import com.cardsense.core.model.BudgetPeriod
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** A half-open time range [start, endExclusive). */
data class Period(val start: Instant, val endExclusive: Instant) {
    init {
        require(start < endExclusive) { "Empty period" }
    }

    operator fun contains(instant: Instant): Boolean = instant >= start && instant < endExclusive
}

/**
 * Computes budget periods in the user's local time (Africa/Cairo by default), so a
 * purchase at 00:30 Cairo time lands on the right day even though it is still the
 * previous day in UTC.
 *
 * @param monthStartDay day of the month the budget month starts (1-31). When a month
 *        is shorter, its last day is used, e.g. 31 -> Feb 28.
 * @param startDayProvider live value of [monthStartDay] (from settings); overrides it.
 * @param salaryDates days a salary actually arrived. A salary within [ANCHOR_DAYS] of the
 *        nominal start moves the month boundary to that day, so a pay cycle runs from one
 *        salary to the next even when it comes a few days early or late.
 */
class PeriodCalculator(
    val zone: ZoneId = CAIRO,
    val weekStart: DayOfWeek = DayOfWeek.SATURDAY,
    private val monthStartDay: Int = 1,
    private val startDayProvider: (() -> Int)? = null,
    private val salaryDates: () -> List<LocalDate> = { emptyList() },
) {
    init {
        require(monthStartDay in 1..31) { "monthStartDay must be 1-31" }
    }

    /** The start day in effect right now. */
    val currentMonthStartDay: Int get() = (startDayProvider?.invoke() ?: monthStartDay).coerceIn(1, 31)

    fun day(at: Instant): Period {
        val date = localDate(at)
        return Period(startOf(date), startOf(date.plusDays(1)))
    }

    fun week(at: Instant): Period {
        val first = localDate(at).with(TemporalAdjusters.previousOrSame(weekStart))
        return Period(startOf(first), startOf(first.plusWeeks(1)))
    }

    fun month(at: Instant): Period {
        val date = localDate(at)
        val day = currentMonthStartDay
        val anchors = salaryDates()
        // Effective start of the cycle that begins near the nominal start of month [ym].
        fun cycleStart(ym: YearMonth): LocalDate {
            val nominal = monthStartIn(ym, day)
            return anchors.filter { kotlin.math.abs(it.toEpochDay() - nominal.toEpochDay()) <= ANCHOR_DAYS }
                .minByOrNull { kotlin.math.abs(it.toEpochDay() - nominal.toEpochDay()) } ?: nominal
        }
        var ym = YearMonth.from(date).plusMonths(1)
        while (cycleStart(ym) > date) ym = ym.minusMonths(1)
        return Period(startOf(cycleStart(ym)), startOf(cycleStart(ym.plusMonths(1))))
    }

    fun of(period: BudgetPeriod, at: Instant): Period = when (period) {
        BudgetPeriod.DAILY -> day(at)
        BudgetPeriod.WEEKLY -> week(at)
        BudgetPeriod.MONTHLY -> month(at)
    }

    /** The previous period of the same kind, e.g. last month for month comparisons. */
    fun previous(period: BudgetPeriod, current: Period): Period = of(period, current.start.minusSeconds(1))

    /** Every local calendar date in [period], in order. */
    fun datesIn(period: Period): List<LocalDate> {
        val first = localDate(period.start)
        val last = localDate(period.endExclusive.minusNanos(1))
        return generateSequence(first) { it.plusDays(1) }.takeWhile { it <= last }.toList()
    }

    fun localDate(at: Instant): LocalDate = at.atZone(zone).toLocalDate()

    private fun startOf(date: LocalDate): Instant = date.atStartOfDay(zone).toInstant()

    private fun monthStartIn(ym: YearMonth, day: Int): LocalDate = ym.atDay(minOf(day, ym.lengthOfMonth()))

    companion object {
        val CAIRO: ZoneId = ZoneId.of("Africa/Cairo")
        const val ANCHOR_DAYS = 6
    }
}
