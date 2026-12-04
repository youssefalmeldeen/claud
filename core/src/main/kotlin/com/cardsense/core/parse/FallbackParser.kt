package com.cardsense.core.parse

import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Last4
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import java.time.LocalDate

/**
 * Rule-based parser for bank messages no template knows yet. It is deliberately
 * conservative: its confidence never reaches [SmsParser.REVIEW_THRESHOLD], so every
 * result goes to the Review screen and is not counted until the user confirms it.
 * Messages without both an amount and a transaction keyword are ignored.
 */
internal object FallbackParser {

    private val amountRegex = Regex(
        """(?:(?<c1>${Currencies.pattern})\s?(?<a1>\d[\d,]*(?:\.\d+)?))|(?:(?<a2>\d[\d,]*(?:\.\d+)?)\s?(?<c2>${Currencies.pattern}))""",
        RegexOption.IGNORE_CASE,
    )
    private val last4Regex = Regex(
        """(?:\*{2,}|x{2,}|ending(?: in| with)?|ends with|المنتهيه ب\S*|رقم)\s?(\d{4})(?!\d)""",
        RegexOption.IGNORE_CASE,
    )
    private val dateRegexes = listOf(
        Regex("""\b(\d{1,2}/\d{1,2}/\d{4})\b""") to "d/M/yyyy",
        Regex("""\b(\d{4}-\d{1,2}-\d{1,2})\b""") to "yyyy-M-d",
        Regex("""\b(\d{1,2}-[A-Za-z]{3}-\d{4})\b""") to "d-MMM-yyyy",
    )

    // Keyword lists in normalized form (ى->ي, ة->ه, أ/إ->ا).
    private val declined = words("declined", "rejected", "insufficient", "not approved", "رفض", "مرفوض", "لم تتم", "غير كاف")
    private val reversal = words("reversed", "reversal", "عكس", "الغاء")
    private val refund = words("refund", "refunded", "استرداد", "مرتجع", "استرجاع")
    private val atm = words("atm", "cash withdrawal", "سحب نقدي", "صراف")
    private val fee = words("fee", "fees", "charges", "رسوم", "عموله")
    private val transfer = words("transfer", "تحويل")
    private val incoming = words("credited", "deposit", "received", "ايداع", "اضافه", "استلام")
    private val purchase = words("debited", "purchase", "spent", "payment", "paid", "شراء", "خصم", "سداد", "مدفوعات")
    private val online = words("online", "e-commerce", "ecommerce", "internet", "اونلاين", "الانترنت")

    private fun words(vararg w: String) = w.map { SmsNormalizer.normalize(it).lowercase() }
    private fun String.hasAny(list: List<String>) = list.any { contains(it) }

    fun parse(text: String): ParseOutcome {
        val m = amountRegex.find(text) ?: return ParseOutcome.Ignored(ParseOutcome.Reason.NOT_A_TRANSACTION)
        val rawCurrency = m.groups["c1"]?.value ?: m.groups["c2"]?.value
        val rawAmount = m.groups["a1"]?.value ?: m.groups["a2"]?.value
        val currency = rawCurrency?.let { Currencies.resolve(it) }
        val amount = if (currency != null && rawAmount != null) SmsParser.parseAmount(rawAmount, currency) else null
        if (amount == null) return ParseOutcome.Ignored(ParseOutcome.Reason.NOT_A_TRANSACTION)

        val lower = text.lowercase()
        val status = when {
            lower.hasAny(declined) -> TransactionStatus.DECLINED
            else -> TransactionStatus.SUCCESS
        }
        val type = when {
            lower.hasAny(reversal) -> TransactionType.REVERSAL
            lower.hasAny(refund) -> TransactionType.REFUND
            lower.hasAny(atm) -> TransactionType.ATM_WITHDRAWAL
            lower.hasAny(fee) -> TransactionType.FEE
            lower.hasAny(incoming) && !lower.hasAny(purchase) ->
                return ParseOutcome.Ignored(ParseOutcome.Reason.INCOMING_CREDIT)
            lower.hasAny(transfer) || InstaPay.mentionedIn(text) -> TransactionType.TRANSFER_OUT
            lower.hasAny(purchase) -> if (lower.hasAny(online)) TransactionType.ONLINE_PURCHASE else TransactionType.PURCHASE
            // "Transaction of EGP 900 was declined": a declined purchase attempt (counts as 0).
            status == TransactionStatus.DECLINED -> TransactionType.PURCHASE
            // An amount with no transaction word: a promo, balance or info message.
            else -> return ParseOutcome.Ignored(ParseOutcome.Reason.NOT_A_TRANSACTION)
        }

        val last4 = last4Regex.find(text)?.groupValues?.get(1)?.let { Last4.parseOrNull(it) }
        val date: LocalDate? = dateRegexes.firstNotNullOfOrNull { (rx, fmt) ->
            rx.find(text)?.groupValues?.get(1)?.let { SmsParser.parseDate(it, fmt) }
        }

        var confidence = 0.4f
        if (last4 != null) confidence += 0.15f
        if (date != null) confidence += 0.1f

        return ParseOutcome.Parsed(
            ParsedSms(
                bankId = null,
                amount = amount,
                last4 = last4,
                toLast4 = null,
                merchant = null,
                date = date,
                time = null,
                type = type,
                status = status,
                accountKind = if (type == TransactionType.TRANSFER_OUT) AccountKind.ACCOUNT else AccountKind.CARD,
                sourceOwned = false,
                reference = null,
                templateId = null,
                confidence = confidence.coerceAtMost(0.7f),
                instaPay = InstaPay.mentionedIn(text),
            )
        )
    }
}
