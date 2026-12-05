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
    /** The format has no amount (e.g. a decline notice): parsed as 0. */
    val amountOptional: Boolean = false,
    /** A payment towards a credit-card bill. */
    val cardPayment: Boolean = false,
    /** Learned "not spending": recorded but excluded from totals. */
    val excluded: Boolean = false,
    /** Learned "discard": messages of this shape are not transactions. */
    val ignore: Boolean = false,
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
        // Deposit of EGP 1000.00 was made to BM credit card ending ****1234 at BM-Online on 01/12/2026.Your current balance is EGP ...
        // Paying the credit card bill: own money moving to your own card, so it never counts as spending
        // (the purchases on the card already did). The balance is not captured.
        SmsTemplate(
            id = "bm.cc.payment.en",
            bankId = "banque_misr",
            version = 1,
            pattern = """Deposit of (?<currency>[A-Z]{3}) ?$AMOUNT was made to BM credit card ending \*+(?<last4>\d{4}) at (?<merchant>.+?) on (?<date>\d{1,2}/\d{1,2}/\d{4})""",
            type = TransactionType.TRANSFER_OWN,
            accountKind = AccountKind.CARD,
            dateFormat = "d/M/yyyy",
            sourceOwned = true,
            cardPayment = true,
        ),
        // Dear BM Customer, transaction decline insufficient fund for BM card ***1234 on WE-Mobile-Post, for more info. join ...
        // A declined attempt: no amount in the text, never counts, but shown so you notice failed payments.
        SmsTemplate(
            id = "bm.card.declined.en",
            bankId = "banque_misr",
            version = 1,
            pattern = """Dear BM Customer, transaction decline (?<note>.+?) for BM card \*+(?<last4>\d{4}) on (?<merchant>.+?), for more info""",
            type = TransactionType.PURCHASE,
            accountKind = AccountKind.CARD,
            status = TransactionStatus.DECLINED,
            sourceOwned = true,
            amountOptional = true,
        ),
        // Thanks for using BM Card ***1234 now debited by 8000.00 EGP on 01234567 BM DOWNTOWN BR 1 on 30/10/2026, available now EGP ...
        // ATM cash withdrawal: "on <ATM id + branch>" (purchases use "at <merchant>").
        SmsTemplate(
            id = "bm.card.atm.en",
            bankId = "banque_misr",
            version = 1,
            pattern = """Thanks for using BM Card \*+(?<last4>\d{4}) now debited by $AMOUNT ?(?<currency>[A-Z]{3}) on (?<merchant>.+?) on (?<date>\d{1,2}/\d{1,2}/\d{4})""",
            type = TransactionType.ATM_WITHDRAWAL,
            accountKind = AccountKind.CARD,
            dateFormat = "d/M/yyyy",
            sourceOwned = true,
        ),
        // Your Transaction of 8000.00 EGP with Card ***1234 On 30/10/2026 on 01234567 has been reversed,for more info.call 19888.
        // A failed withdrawal/purchase given back. The date is the ORIGINAL transaction's date, so it is
        // captured as origDate (not date) and the reversal is timed when the SMS arrives.
        SmsTemplate(
            id = "bm.card.reversal.en",
            bankId = "banque_misr",
            version = 1,
            pattern = """Your Transaction of $AMOUNT ?(?<currency>[A-Z]{3}) with Card \*+(?<last4>\d{4}) On (?<origDate>\d{1,2}/\d{1,2}/\d{4}) on (?<merchant>.+?) has been reversed""",
            type = TransactionType.REVERSAL,
            accountKind = AccountKind.CARD,
            sourceOwned = true,
        ),
    )
}
