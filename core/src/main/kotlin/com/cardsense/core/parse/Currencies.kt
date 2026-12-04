package com.cardsense.core.parse

/** Maps the currency spellings banks use in SMS to ISO codes. Input must be normalized. */
object Currencies {
    private val aliases: Map<String, String> = mapOf(
        "EGP" to "EGP", "LE" to "EGP", "L.E" to "EGP", "L.E." to "EGP",
        "جم" to "EGP", "ج.م" to "EGP", "ج.م." to "EGP", "جنيه" to "EGP", "جنيها" to "EGP", "جنيه مصري" to "EGP",
        "USD" to "USD", "$" to "USD", "US$" to "USD", "دولار" to "USD",
        "EUR" to "EUR", "€" to "EUR", "يورو" to "EUR",
        "GBP" to "GBP", "£" to "GBP",
        "SAR" to "SAR", "AED" to "AED", "KWD" to "KWD", "QAR" to "QAR", "TRY" to "TRY",
    ).mapKeys { SmsNormalizer.normalize(it.key).uppercase() }

    /** Regex alternation of all aliases, longest first so "ج.م" wins over a shorter prefix. */
    val pattern: String = aliases.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    fun resolve(raw: String): String? = aliases[SmsNormalizer.normalize(raw).uppercase()]
}
