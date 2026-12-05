package com.cardsense.core.parse

object Merchants {
    /**
     * Key used to compare merchants and to store learned category rules:
     * normalized Arabic/digits, lowercase, punctuation collapsed. "AMAZON.EG " == "amazon eg".
     */
    fun key(merchant: String): String =
        SmsNormalizer.normalize(merchant).lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
