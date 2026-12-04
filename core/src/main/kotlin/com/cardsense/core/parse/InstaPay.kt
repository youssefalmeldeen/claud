package com.cardsense.core.parse

/**
 * InstaPay (Egypt's IPN instant payments). Banks report an InstaPay send as an
 * "instant transfer" (تحويل لحظي); some messages name InstaPay directly.
 */
object InstaPay {
    /** Category id used for InstaPay transfers. */
    const val CATEGORY_ID = "instapay"

    private val keywords = listOf("instapay", "insta pay", "انستاباي", "انستا باي", "انستاپاي", "تحويل لحظي", "تحويل لحظى")
        .map { SmsNormalizer.normalize(it).lowercase() }

    fun mentionedIn(normalizedText: String): Boolean {
        val lower = normalizedText.lowercase()
        return keywords.any { lower.contains(it) }
    }
}
