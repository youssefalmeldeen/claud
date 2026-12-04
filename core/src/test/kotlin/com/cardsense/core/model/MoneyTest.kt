package com.cardsense.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

class MoneyTest {

    @Test fun `parses EGP with piastres`() {
        assertEquals(Money(123_450, "EGP"), Money.parse("1234.50", "EGP"))
        assertEquals(Money(123_450, "EGP"), Money.parse("1234.5", "EGP"))
    }

    @Test fun `parses whole amounts`() {
        assertEquals(Money(2_000_000, "EGP"), Money.parse("20000", "EGP"))
    }

    @Test fun `three-decimal currency keeps all digits`() {
        assertEquals(Money(1_234, "KWD"), Money.parse("1.234", "KWD"))
    }

    @Test fun `rejects more decimals than the currency allows instead of rounding`() {
        assertThrows(IllegalArgumentException::class.java) { Money.parse("1.234", "EGP") }
    }

    @Test fun `rejects un-normalized input`() {
        assertThrows(IllegalArgumentException::class.java) { Money.parse("1,234.50", "EGP") }
        assertThrows(IllegalArgumentException::class.java) { Money.parse("-5", "EGP") }
        assertThrows(IllegalArgumentException::class.java) { Money.parse("", "EGP") }
    }

    @Test fun `arithmetic is exact`() {
        // 0.10 + 0.20 is exactly 0.30, unlike with Double.
        assertEquals(Money(30, "EGP"), Money.parse("0.10", "EGP") + Money.parse("0.20", "EGP"))
        assertEquals(BigDecimal("0.30"), Money(30, "EGP").toMajor())
    }

    @Test fun `refuses to mix currencies`() {
        assertThrows(IllegalArgumentException::class.java) { Money(100, "EGP") + Money(100, "USD") }
    }

    @Test fun `overflow throws instead of wrapping`() {
        assertThrows(ArithmeticException::class.java) { Money(Long.MAX_VALUE, "EGP") + Money(1, "EGP") }
    }

    @Test fun `rejects invalid currency codes`() {
        assertThrows(IllegalArgumentException::class.java) { Money(1, "egp") }
        assertThrows(IllegalArgumentException::class.java) { Money(1, "LE") }
    }
}
