package com.cardsense.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/**
 * An exact amount of money in minor units (piastres for EGP, cents for USD/EUR).
 * Floating point is never used for money anywhere in CardSense.
 */
data class Money(val minor: Long, val currency: String) {

    init {
        require(currency.length == 3 && currency.all { it in 'A'..'Z' }) {
            "Currency must be an ISO-4217 code"
        }
    }

    operator fun plus(other: Money): Money {
        requireSameCurrency(other)
        return Money(Math.addExact(minor, other.minor), currency)
    }

    operator fun minus(other: Money): Money {
        requireSameCurrency(other)
        return Money(Math.subtractExact(minor, other.minor), currency)
    }

    operator fun unaryMinus(): Money = Money(Math.negateExact(minor), currency)

    fun toMajor(): BigDecimal = BigDecimal.valueOf(minor, fractionDigits(currency))

    private fun requireSameCurrency(other: Money) {
        require(currency == other.currency) { "Cannot combine $currency with ${other.currency}" }
    }

    companion object {
        private val PLAIN_DECIMAL = Regex("""^\d+(\.\d+)?$""")

        /** Minor-unit digits for a currency (EGP/USD/EUR = 2, KWD/JOD = 3, JPY = 0). */
        fun fractionDigits(currency: String): Int =
            runCatching { Currency.getInstance(currency).defaultFractionDigits }
                .getOrDefault(2)
                .coerceAtLeast(0)

        /**
         * Parses an already-normalized, non-negative decimal such as "1234.50".
         * Thousands separators and Arabic digits must be removed first (see [Digits]).
         * Rejects amounts with more decimals than the currency allows instead of rounding,
         * because a silent rounding error in a bank amount is worse than a review prompt.
         */
        fun parse(amount: String, currency: String): Money {
            val text = amount.trim()
            require(PLAIN_DECIMAL.matches(text)) { "Not a plain decimal amount" }
            val scaled = try {
                BigDecimal(text).setScale(fractionDigits(currency), RoundingMode.UNNECESSARY)
            } catch (e: ArithmeticException) {
                throw IllegalArgumentException("Too many decimal places for $currency", e)
            }
            return Money(scaled.unscaledValue().longValueExact(), currency)
        }

        fun zero(currency: String) = Money(0, currency)
    }
}
