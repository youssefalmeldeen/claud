package com.cardsense.core.parse

/**
 * Income notices that carry no amount, e.g. "تم إضافة المرتب لحساب سيادتكم بتاريخ اليوم."
 * The amount comes from what the user set for that income source.
 *
 * @param key stable id of the source ("المرتب" -> its [Merchants.key])
 * @param label what the bank calls it, for display
 */
data class IncomeNotice(val key: String, val label: String, val isSalary: Boolean)

object IncomeParser {
    // Normalized text: أ/إ -> ا, ة -> ه.
    private val pattern = Regex("""تم اضاف[هة] (?<what>.+?) (?:لحساب|الي حساب|علي حساب) سيادتكم""")
    private val salaryWords = listOf("مرتب", "راتب", "salary")

    fun parse(body: String): IncomeNotice? {
        val text = SmsNormalizer.normalize(body)
        val m = pattern.find(text) ?: return null
        val what = m.groups["what"]!!.value.trim()
        // An amount in the text means it is a normal credit message, not a fixed-income notice.
        if (Regex("""\d""").containsMatchIn(what)) return null
        val key = Merchants.key(what)
        if (key.isEmpty()) return null
        return IncomeNotice(key = key, label = what, isSalary = salaryWords.any { what.contains(it) })
    }
}
