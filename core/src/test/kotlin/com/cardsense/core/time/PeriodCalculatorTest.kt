package com.cardsense.core.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class PeriodCalculatorTest {

    private val zone = PeriodCalculator.CAIRO
    private fun cairo(text: String): Instant = LocalDateTime.parse(text).atZone(zone).toInstant()

    @Test fun `calendar month in Cairo time`() {
        val p = PeriodCalculator().month(cairo("2026-12-02T15:57"))
        assertEquals(cairo("2026-12-01T00:00"), p.start)
        assertEquals(cairo("2027-01-01T00:00"), p.endExclusive)
    }

    @Test fun `salary-day month starting on the 25th`() {
        val calc = PeriodCalculator(monthStartDay = 25)
        val p = calc.month(cairo("2026-12-02T10:00"))
        assertEquals(cairo("2026-11-25T00:00"), p.start)
        assertEquals(cairo("2026-12-25T00:00"), p.endExclusive)
        // On the 25th itself a new month begins.
        assertEquals(cairo("2026-12-25T00:00"), calc.month(cairo("2026-12-25T00:00")).start)
    }

    @Test fun `start day 31 clamps to the end of short months`() {
        val calc = PeriodCalculator(monthStartDay = 31)
        val feb27 = calc.month(cairo("2027-02-27T12:00"))
        assertEquals(cairo("2027-01-31T00:00"), feb27.start)
        assertEquals(cairo("2027-02-28T00:00"), feb27.endExclusive)
        val feb28 = calc.month(cairo("2027-02-28T12:00"))
        assertEquals(cairo("2027-02-28T00:00"), feb28.start)
        assertEquals(cairo("2027-03-31T00:00"), feb28.endExclusive)
    }

    @Test fun `week starts on Saturday by default`() {
        // 2 Dec 2026 is a Wednesday.
        val p = PeriodCalculator().week(cairo("2026-12-02T15:57"))
        assertEquals(cairo("2026-11-28T00:00"), p.start)
        assertEquals(cairo("2026-12-05T00:00"), p.endExclusive)
    }

    @Test fun `just after midnight in Cairo belongs to the new local day`() {
        // 22:30 UTC on 2 Dec is 00:30 on 3 Dec in Cairo (UTC+2 in winter).
        val at = Instant.parse("2026-12-02T22:30:00Z")
        val p = PeriodCalculator().day(at)
        assertEquals(cairo("2026-12-03T00:00"), p.start)
        assertTrue(at in p)
        assertFalse(cairo("2026-12-02T23:59") in p)
    }

    @Test fun `previous month and dates in period`() {
        val calc = PeriodCalculator()
        val dec = calc.month(cairo("2026-12-02T10:00"))
        val nov = calc.previous(com.cardsense.core.model.BudgetPeriod.MONTHLY, dec)
        assertEquals(cairo("2026-11-01T00:00"), nov.start)
        assertEquals(dec.start, nov.endExclusive)
        val dates = calc.datesIn(nov)
        assertEquals(30, dates.size)
        assertEquals(LocalDate.of(2026, 11, 1), dates.first())
        assertEquals(LocalDate.of(2026, 11, 30), dates.last())
    }

    @Test fun `invalid month start day is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { PeriodCalculator(monthStartDay = 0) }
        assertThrows(IllegalArgumentException::class.java) { PeriodCalculator(monthStartDay = 32) }
    }

    @Test fun `early salary starts the new pay cycle on the day it arrives`() {
        val d = { s: String -> LocalDate.parse(s) }
        val calc = PeriodCalculator(startDayProvider = { 25 }, salaryDates = { listOf(d("2026-11-25"), d("2026-12-23")) })
        val dec23 = calc.month(cairo("2026-12-23T09:00"))
        assertEquals(cairo("2026-12-23T00:00"), dec23.start)
        assertEquals(cairo("2027-01-25T00:00"), dec23.endExclusive)
        // The previous cycle ends when the early salary arrived.
        assertEquals(cairo("2026-12-23T00:00"), calc.month(cairo("2026-12-22T23:00")).endExclusive)
    }

    @Test fun `late salary keeps the old cycle running until it arrives`() {
        val d = { s: String -> LocalDate.parse(s) }
        val calc = PeriodCalculator(startDayProvider = { 25 }, salaryDates = { listOf(d("2026-12-27")) })
        assertEquals(cairo("2026-11-25T00:00"), calc.month(cairo("2026-12-26T12:00")).start)
        assertEquals(cairo("2026-12-27T00:00"), calc.month(cairo("2026-12-27T08:00")).start)
    }

    @Test fun `a salary far from the start day is not treated as the cycle start`() {
        val calc = PeriodCalculator(startDayProvider = { 25 }, salaryDates = { listOf(LocalDate.parse("2026-12-10")) })
        assertEquals(cairo("2026-11-25T00:00"), calc.month(cairo("2026-12-12T12:00")).start)
    }

    @Test fun `live start day comes from the provider`() {
        var day = 1
        val calc = PeriodCalculator(startDayProvider = { day })
        assertEquals(cairo("2026-12-01T00:00"), calc.month(cairo("2026-12-02T10:00")).start)
        day = 25
        assertEquals(cairo("2026-11-25T00:00"), calc.month(cairo("2026-12-02T10:00")).start)
    }
}
