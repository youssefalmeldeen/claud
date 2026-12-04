package com.cardsense.core.model

/** Digit normalization shared by user input and (from Phase 2) the SMS normalizer. */
object Digits {

    /** Converts Arabic-Indic (٠-٩) and Eastern Arabic/Persian (۰-۹) digits to ASCII 0-9. */
    fun toAscii(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            out.append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    '٫' -> '.' // Arabic decimal separator
                    '٬' -> ',' // Arabic thousands separator
                    else -> c
                }
            )
        }
        return out.toString()
    }

    /**
     * Normalizes a user-typed amount ("20,000", "٢٠٬٠٠٠", " 1500.5 ") to a plain
     * decimal string accepted by [Money.parse], or null if it is not a valid amount.
     */
    fun normalizeAmountInput(input: String): String? {
        val ascii = toAscii(input).trim().replace(",", "").replace(" ", "")
        return if (Regex("""^\d+(\.\d+)?$""").matches(ascii)) ascii else null
    }
}
