package com.cardsense.core.parse

import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType

/**
 * A regex template for one bank SMS format. Fields are read from named groups:
 *
 *  amount (required), currency (required), last4, toLast4, merchant, date, time, ref
 *
 * The pattern is matched against normalized text (see [SmsNormalizer]) and is itself
 * letter-normalized, so it can be written with the bank's spelling. Matching is
 * case-insensitive.
 *
 * @param sourceOwned true when the SMS text itself says the source card/account is
 *        the user's ("your card", "من حسابكم"), so an unknown last4 can be added
 *        automatically.
 */
data class SmsTemplate(
    val id: String,
    val bankId: String,
    val version: Int,
    val pattern: String,
    val type: TransactionType,
    val accountKind: AccountKind,
    val dateFormat: String? = null,
    val timeFormat: String? = null,
    val status: TransactionStatus = TransactionStatus.SUCCESS,
    val sourceOwned: Boolean = false,
    val priority: Int = 0,
    /** Messages of this format are InstaPay (IPN instant) transfers. */
    val instaPay: Boolean = false,
) {
    internal val regex: Regex by lazy {
        Regex(SmsNormalizer.unifyLetters(pattern), setOf(RegexOption.IGNORE_CASE))
    }
}

/**
 * Templates shipped with the app. Each one is backed by a real message the user
 * provided (fixtures in core/src/test, redacted). Nothing here is guessed: a bank
 * format is added only when a real sample exists.
 */
object BuiltinTemplates {

    private const val AMOUNT = """(?<amount>\d[\d,]*(?:\.\d+)?)"""

    val all: List<SmsTemplate> = listOf(
        // Thank you for using BM card ***4821 now Debited by 312.45 EGP at ACME-Store-01 on 15/11/2026 ,available now EGP 1234.56 ...
        SmsTemplate(
            id = "bm.card.debit.en",
            bankId = "banque_misr",
            version = 1,
            pattern = """Thank you for using BM card \*+(?<last4>\d{4}) now Debited by $AMOUNT ?(?<currency>[A-Z]{3}) at (?<merchant>.+?) on (?<date>\d{1,2}/\d{1,2}/\d{4})""",
            type = TransactionType.PURCHASE,
            accountKind = AccountKind.CARD,
            dateFormat = "d/M/yyyy",
            sourceOwned = true,
        ),
        // تم تنفيذ تحويل لحظي من حسابكم رقم xxx2222 بمبلغ 700 جم إلى <name> رقم مرجعي 100000000001 يوم 2026-11-20 الساعه 09:05 ...
        SmsTemplate(
            id = "bm.instant_transfer.out.ar",
            bankId = "banque_misr",
            version = 1,
            pattern = """تم تنفيذ تحويل لحظي من حسابكم رقم [x*]+(?<last4>\d{4}) بمبلغ $AMOUNT ?(?<currency>جم|جنيه|EGP) إلى (?<merchant>.+?) رقم مرجعي (?<ref>\d+) يوم (?<date>\d{4}-\d{1,2}-\d{1,2}) الساعه (?<time>\d{1,2}:\d{2})""",
            type = TransactionType.TRANSFER_OUT,
            accountKind = AccountKind.ACCOUNT,
            dateFormat = "yyyy-M-d",
            timeFormat = "H:mm",
            sourceOwned = true,
            instaPay = true,
        ),
        // تم تحويل مبلغ 2500EGP من حساب رقم xxx1111 الى حساب رقم xxx2222 فى 15-NOV-2026
        // Direction (own / out / in) is decided later from which accounts the user owns.
        SmsTemplate(
            id = "bm.transfer.account.ar",
            bankId = "banque_misr",
            version = 1,
            pattern = """تم تحويل مبلغ $AMOUNT ?(?<currency>EGP|جم|جنيه) من حساب رقم [x*]+(?<last4>\d{4}) الى حساب رقم [x*]+(?<toLast4>\d{4}) فى (?<date>\d{1,2}-[A-Za-z]{3}-\d{4})""",
            type = TransactionType.TRANSFER_OUT,
            accountKind = AccountKind.ACCOUNT,
            dateFormat = "d-MMM-yyyy",
            sourceOwned = false,
        ),
    )
}
