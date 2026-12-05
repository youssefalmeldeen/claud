package com.cardsense.core.parse

import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Money
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import java.security.MessageDigest

/**
 * Builds a template from ONE message the user confirmed in Review, so the next
 * message of the same shape is handled the same way without asking.
 *
 * The bank's wording stays literal; the parts that change between messages become
 * fields or wildcards:
 *  - the amount (and its currency)        -> amount / currency groups
 *  - the card/account digits              -> last4 group (masks like xxx / **** -> any mask)
 *  - the merchant after at / to / لدى / الى -> merchant group
 *  - a date like 01/12/2026               -> date group
 *  - every other number (balance, time, reference) -> \d+
 * Text after the last field is kept only briefly, so a changed footer or link does
 * not break the match.
 */
object TemplateLearner {

    data class Decision(
        val type: TransactionType,
        val status: TransactionStatus = TransactionStatus.SUCCESS,
        val excluded: Boolean = false,
        /** "Discard": future messages of this shape are ignored. */
        val ignore: Boolean = false,
    )

    private const val TAIL_CHARS = 12
    private val numberRx = Regex("""\d[\d,]*(?:\.\d+)?""")
    private val currencyRx = Regex(Currencies.pattern, RegexOption.IGNORE_CASE)
    private val dateRxs = listOf(
        """\d{1,2}/\d{1,2}/\d{4}""" to "d/M/yyyy",
        """\d{4}-\d{1,2}-\d{1,2}""" to "yyyy-M-d",
        """\d{1,2}-[A-Za-z]{3}-\d{4}""" to "d-MMM-yyyy",
    )
    /** Merchant: after one of these words, up to the next delimiter word or punctuation. */
    private val merchantRx = Regex(
        """(?:\b(?:at|to)\b|لدي|الي|إلى)\s+(?<m>[^\d,.،]{2,40}?)(?=\s+(?:on|في|فى|يوم|بتاريخ|رقم|ref)(?:\s|$)|[,.،]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private enum class Kind { AMOUNT, CURRENCY, LAST4, MERCHANT, DATE }
    private data class Span(val start: Int, val end: Int, val kind: Kind)

    /**
     * @param amount what the user confirmed (null for a "discard" decision)
     * @param last4 the card/account digits of the confirmed transaction, if any
     * @param bankId bank the template belongs to (the card's bank, or "other")
     */
    fun learn(body: String, amount: Money?, last4: String?, bankId: String, decision: Decision): SmsTemplate? {
        val text = SmsNormalizer.normalize(body)
        if (text.isBlank()) return null
        val spans = mutableListOf<Span>()
        fun free(s: Int, e: Int) = spans.none { s < it.end && e > it.start }

        var dateFormat: String? = null
        var dateRegex = ""
        for ((rx, fmt) in dateRxs) {
            val m = Regex("(?<!\\d)$rx(?!\\d)").find(text) ?: continue
            dateRegex = rx
            spans += Span(m.range.first, m.range.last + 1, Kind.DATE)
            dateFormat = fmt
            break
        }

        if (amount != null && amount.minor > 0) {
            val hit = numberRx.findAll(text).firstOrNull { m ->
                free(m.range.first, m.range.last + 1) &&
                    SmsParser.parseAmount(m.value, amount.currency)?.minor == amount.minor
            }
            if (hit != null) {
                spans += Span(hit.range.first, hit.range.last + 1, Kind.AMOUNT)
                // The currency word right before or after the amount.
                val before = currencyRx.findAll(text.substring(0, hit.range.first)).lastOrNull()
                    ?.takeIf { text.substring(it.range.last + 1, hit.range.first).isBlank() }
                val afterMatch = currencyRx.find(text, hit.range.last + 1)
                    ?.takeIf { text.substring(hit.range.last + 1, it.range.first).isBlank() }
                (before ?: afterMatch)?.let { spans += Span(it.range.first, it.range.last + 1, Kind.CURRENCY) }
            }
        }
        if (decision.ignore.not() && spans.none { it.kind == Kind.AMOUNT }) return null
        if (decision.ignore.not() && spans.none { it.kind == Kind.CURRENCY }) return null

        if (last4 != null) {
            Regex("""(?<!\d)\d*$last4(?!\d)""").findAll(text)
                .firstOrNull { free(it.range.last + 1 - 4, it.range.last + 1) }
                ?.let { spans += Span(it.range.last + 1 - 4, it.range.last + 1, Kind.LAST4) }
        }

        merchantRx.findAll(text).firstOrNull { val g = it.groups["m"]!!; free(g.range.first, g.range.last + 1) }
            ?.let { val g = it.groups["m"]!!; spans += Span(g.range.first, g.range.last + 1, Kind.MERCHANT) }

        spans.sortBy { it.start }
        val endOfFields = spans.maxOfOrNull { it.end } ?: text.length
        val cut = if (decision.ignore) text.length else minOf(text.length, endOfFields + TAIL_CHARS)

        val pattern = StringBuilder()
        var i = 0
        var spanIdx = 0
        while (i < cut) {
            val span = spans.getOrNull(spanIdx)
            if (span != null && i == span.start) {
                pattern.append(
                    when (span.kind) {
                        Kind.AMOUNT -> """(?<amount>\d[\d,]*(?:\.\d+)?)"""
                        Kind.CURRENCY -> "(?<currency>${Currencies.pattern})"
                        Kind.LAST4 -> """(?<last4>\d{4})"""
                        Kind.MERCHANT -> "(?<merchant>.+?)"
                        Kind.DATE -> "(?<date>$dateRegex)"
                    }
                )
                i = span.end
                spanIdx++
                continue
            }
            val c = text[i]
            when {
                c.isDigit() -> {
                    while (i < cut && text[i].isDigit()) i++
                    pattern.append("""\d+""")
                    continue
                }
                (c == 'x' || c == 'X' || c == '*') && i + 1 < cut && text[i + 1].let { it == 'x' || it == 'X' || it == '*' } -> {
                    while (i < cut && text[i].let { it == 'x' || it == 'X' || it == '*' }) i++
                    pattern.append("[xX*]+")
                    continue
                }
                c.isWhitespace() -> {
                    while (i < cut && text[i].isWhitespace()) i++
                    pattern.append("""\s*""")
                    continue
                }
                c in REGEX_SPECIAL -> pattern.append('\\').append(c)
                else -> pattern.append(c)
            }
            i++
        }
        // A lazy merchant group at the very end would match one character: anchor it.
        val regex = pattern.toString().let { if (it.endsWith("(?<merchant>.+?)")) it.removeSuffix("(?<merchant>.+?)") + "(?<merchant>.+)" else it }

        val type = decision.type
        val ownsSource = last4 != null && type in setOf(
            TransactionType.PURCHASE, TransactionType.ONLINE_PURCHASE, TransactionType.ATM_WITHDRAWAL,
            TransactionType.FEE, TransactionType.TRANSFER_OUT, TransactionType.TRANSFER_OWN,
        )
        return SmsTemplate(
            id = "user." + sha(regex).take(12),
            bankId = bankId,
            version = 1,
            pattern = regex,
            type = type,
            accountKind = if (type in setOf(TransactionType.TRANSFER_OUT, TransactionType.TRANSFER_IN, TransactionType.TRANSFER_OWN)) AccountKind.ACCOUNT else AccountKind.CARD,
            dateFormat = dateFormat,
            status = decision.status,
            sourceOwned = ownsSource,
            // Learned formats are more specific than the builtins and win over them.
            priority = 10,
            excluded = decision.excluded,
            ignore = decision.ignore,
        )
    }

    private const val REGEX_SPECIAL = """\^$.|?*+()[]{}/"""

    private fun sha(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
