package com.cardsense.core.parse

import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.Last4
import com.cardsense.core.model.Money
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

/** Everything the parser could read from one SMS. Balances are never extracted. */
data class ParsedSms(
    val bankId: String?,
    val amount: Money,
    val last4: Last4?,
    /** Destination account for account-to-account transfers. */
    val toLast4: Last4?,
    val merchant: String?,
    val date: LocalDate?,
    val time: LocalTime?,
    val type: TransactionType,
    val status: TransactionStatus,
    val accountKind: AccountKind,
    val sourceOwned: Boolean,
    val reference: String?,
    val templateId: String?,
    /** 0..1. Template matches are 0.95; the fallback parser never reaches the review threshold. */
    val confidence: Float,
    /** Sent through InstaPay / IPN instant transfer. */
    val instaPay: Boolean = false,
    /** Extra detail from the SMS, e.g. a decline reason ("insufficient fund"). */
    val note: String? = null,
    /** A payment towards a credit-card bill (settles the card's statement). */
    val cardPayment: Boolean = false,
    /** Learned from a "not spending" decision: record but exclude from totals. */
    val excluded: Boolean = false,
)

sealed interface ParseOutcome {
    data class Parsed(val sms: ParsedSms) : ParseOutcome
    data class Ignored(val reason: Reason) : ParseOutcome

    enum class Reason { OTP, NOT_A_TRANSACTION, INCOMING_CREDIT, SENDER_NOT_ALLOWED }
}

/**
 * Turns one bank SMS into a [ParsedSms]: OTP filter -> normalize -> templates in
 * priority order -> rule-based fallback. Pure Kotlin, no Android, fully unit-tested.
 */
class SmsParser(templates: List<SmsTemplate>) {

    private val ordered = templates.sortedByDescending { it.priority }

    fun parse(body: String): ParseOutcome {
        val text = SmsNormalizer.normalize(body)
        if (OtpFilter.isOtp(text)) return ParseOutcome.Ignored(ParseOutcome.Reason.OTP)
        for (t in ordered) {
            if (t.ignore) {
                if (runCatching { t.regex.containsMatchIn(text) }.getOrDefault(false)) {
                    return ParseOutcome.Ignored(ParseOutcome.Reason.NOT_A_TRANSACTION)
                }
                continue
            }
            val parsed = runCatching { tryTemplate(t, text) }.getOrNull()
            if (parsed != null) return ParseOutcome.Parsed(parsed)
        }
        return FallbackParser.parse(text)
    }

    private fun tryTemplate(t: SmsTemplate, text: String): ParsedSms? {
        val m = t.regex.find(text) ?: return null
        fun g(name: String): String? = runCatching { m.groups[name]?.value?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

        val amount = if (t.amountOptional && g("amount") == null) {
            // Some notices (e.g. a declined attempt) carry no amount; it counts 0 either way.
            Money(0, Currencies.resolve(g("currency") ?: "EGP") ?: "EGP")
        } else {
            val currency = Currencies.resolve(g("currency") ?: return null) ?: return null
            parseAmount(g("amount") ?: return null, currency) ?: return null
        }
        return ParsedSms(
            bankId = t.bankId,
            amount = amount,
            last4 = g("last4")?.let { Last4.parseOrNull(it) },
            toLast4 = g("toLast4")?.let { Last4.parseOrNull(it) },
            merchant = g("merchant"),
            date = g("date")?.let { d -> t.dateFormat?.let { parseDate(d, it) } },
            time = g("time")?.let { s -> t.timeFormat?.let { parseTime(s, it) } },
            type = t.type,
            status = t.status,
            accountKind = t.accountKind,
            sourceOwned = t.sourceOwned,
            reference = g("ref"),
            templateId = t.id,
            confidence = TEMPLATE_CONFIDENCE,
            instaPay = t.instaPay || InstaPay.mentionedIn(text),
            note = g("note"),
            cardPayment = t.cardPayment,
            excluded = t.excluded,
        )
    }

    companion object {
        const val TEMPLATE_CONFIDENCE = 0.95f
        const val REVIEW_THRESHOLD = 0.8f

        /** "1,250.50" -> exact Money; null if the amount is malformed or zero. */
        fun parseAmount(raw: String, currency: String): Money? {
            val plain = raw.replace(",", "")
            return runCatching { Money.parse(plain, currency) }.getOrNull()?.takeIf { it.minor > 0 }
        }

        fun parseDate(raw: String, pattern: String): LocalDate? =
            runCatching { LocalDate.parse(raw, formatter(pattern)) }.getOrNull()

        fun parseTime(raw: String, pattern: String): LocalTime? =
            runCatching { LocalTime.parse(raw, formatter(pattern)) }.getOrNull()

        private fun formatter(pattern: String): DateTimeFormatter =
            DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.ENGLISH)
    }
}
