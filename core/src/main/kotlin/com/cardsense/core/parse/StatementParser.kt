package com.cardsense.core.parse

import com.cardsense.core.model.Last4
import com.cardsense.core.model.Money
import java.time.LocalDate

/** A credit-card statement notice: what is owed and by when. Not a transaction. */
data class CardStatement(
    val bankId: String,
    val last4: Last4,
    val total: Money,
    val minimumDue: Money,
    val dueDate: LocalDate,
)

/** Reads statement notices. Each format comes from a real message (see tests). */
object StatementParser {

    private const val AMOUNT = """\d[\d,]*(?:\.\d+)?"""

    private data class Format(val bankId: String, val regex: Regex, val dateFormat: String)

    private val formats = listOf(
        // Dear customer, your card ****1234 statement is issued with total EGP 1000.00, minimum due is EGP 100.00, due before 26/12/2026. ...
        Format(
            bankId = "banque_misr",
            regex = Regex(
                """your card \*+(?<last4>\d{4}) statement is issued with total (?<currency>[A-Z]{3}) ?(?<total>$AMOUNT), minimum due is [A-Z]{3} ?(?<min>$AMOUNT), due before (?<due>\d{1,2}/\d{1,2}/\d{4})""",
                RegexOption.IGNORE_CASE,
            ),
            dateFormat = "d/M/yyyy",
        ),
    )

    fun parse(body: String): CardStatement? {
        val text = SmsNormalizer.normalize(body)
        for (f in formats) {
            val m = f.regex.find(text) ?: continue
            val currency = Currencies.resolve(m.groups["currency"]!!.value) ?: continue
            val last4 = Last4.parseOrNull(m.groups["last4"]!!.value) ?: continue
            val total = SmsParser.parseAmount(m.groups["total"]!!.value, currency) ?: continue
            val min = SmsParser.parseAmount(m.groups["min"]!!.value, currency) ?: Money(0, currency)
            val due = SmsParser.parseDate(m.groups["due"]!!.value, f.dateFormat) ?: continue
            return CardStatement(f.bankId, last4, total, min, due)
        }
        return null
    }
}
