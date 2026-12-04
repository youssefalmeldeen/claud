package com.cardsense.core.model

/**
 * The only card identifier CardSense ever stores: exactly four ASCII digits.
 * Constructing one from anything longer fails, so a full card number cannot
 * slip into the database through this type.
 */
@JvmInline
value class Last4(val value: String) {
    init {
        require(value.length == 4 && value.all { it in '0'..'9' }) { "Last4 must be exactly 4 digits" }
    }

    companion object {
        fun parseOrNull(input: String): Last4? {
            val ascii = Digits.toAscii(input.trim())
            return if (ascii.length == 4 && ascii.all { it in '0'..'9' }) Last4(ascii) else null
        }
    }
}
