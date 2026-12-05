package com.cardsense.data.sms

import androidx.room.withTransaction
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.RawSmsStatus
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.BuiltinTemplates
import com.cardsense.core.parse.CardStatement
import com.cardsense.core.parse.IncomeNotice
import com.cardsense.core.parse.IncomeParser
import com.cardsense.core.parse.InstaPay
import com.cardsense.core.parse.Senders
import com.cardsense.core.parse.StatementParser
import com.cardsense.core.parse.Merchants
import com.cardsense.core.parse.ParseOutcome
import com.cardsense.core.parse.ParsedSms
import com.cardsense.core.parse.SmsNormalizer
import com.cardsense.core.parse.SmsParser
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CardStatementEntity
import com.cardsense.data.db.IncomeSourceEntity
import com.cardsense.data.repo.SettingsRepository
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.RawSmsEntity
import com.cardsense.data.db.SeedData
import com.cardsense.data.db.TransactionEntity
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

/** Decides whether unclear messages are recorded straight away or sent to Review. */
fun interface ReviewPolicy {
    suspend fun autoRecord(): Boolean
}

sealed interface IngestResult {
    data class Added(val transactionId: Long, val needsReview: Boolean) : IngestResult
    /** A credit-card statement was saved (or updated). */
    data class Statement(val statementId: Long) : IngestResult
    /** A fixed-income notice was recorded; [needsAmount] when its amount is not known yet. */
    data class Income(val transactionId: Long, val needsAmount: Boolean, val isSalary: Boolean) : IngestResult
    data object Duplicate : IngestResult
    data class Ignored(val reason: ParseOutcome.Reason) : IngestResult
}

/**
 * The single entry point for every SMS, whether it arrives live, from the inbox
 * import, or pasted by the user:
 *
 *  1. parse (OTP filter first; ignored messages are never stored)
 *  2. drop exact duplicates (same normalized text, or same bank reference number)
 *  3. match the card/account by bank + last 4; add it automatically only when the
 *     SMS says it is the user's ("your card", "من حسابكم")
 *  4. decide transfer direction from which accounts the user owns
 *  5. auto-record (default): any message that names a card/account or InstaPay is
 *     recorded straight away, even from the fallback parser. Only messages with no
 *     card, account or InstaPay mention (likely promos) go to Review.
 *     With auto-record off, every low-confidence result goes to Review.
 *
 * The SMS text is stored only while it needs review. Balances are never stored.
 */
@Singleton
class SmsIngestor @Inject constructor(
    private val db: CardSenseDatabase,
    private val parser: SmsParser,
    private val periods: PeriodCalculator,
    private val policy: ReviewPolicy,
    private val settings: SettingsRepository,
) {
    private val linker = TransactionLinker(db)

    /** Builtin formats plus the ones learned from Review (learned ones first). */
    private suspend fun currentParser(): SmsParser {
        val learned = db.parseTemplateDao().learned().mapNotNull { LearnedTemplates.fromEntity(it) }
        return if (learned.isEmpty()) parser else SmsParser(learned + BuiltinTemplates.all)
    }

    suspend fun ingest(sender: String?, body: String, receivedAt: Instant, source: TransactionSource): IngestResult {
        // Live and imported SMS are read only from the allowed bank senders (Settings).
        // Text the user pastes by hand has no sender and is always processed.
        if (source == TransactionSource.SMS || source == TransactionSource.IMPORT) {
            if (!Senders.isAllowed(sender, settings.allowedSenders.first())) {
                return IngestResult.Ignored(ParseOutcome.Reason.SENDER_NOT_ALLOWED)
            }
        }
        StatementParser.parse(body)?.let { return ingestStatement(it, receivedAt) }
        IncomeParser.parse(body)?.let { return ingestIncome(it, body, sender, receivedAt, source) }

        val outcome = currentParser().parse(body)
        if (outcome is ParseOutcome.Ignored) return IngestResult.Ignored(outcome.reason)
        val p = (outcome as ParseOutcome.Parsed).sms
        // Messages without their own date or reference (e.g. a decline notice) look the same
        // every time: tell them apart by when they arrived (10-minute window, so a double
        // delivery is still caught).
        val hash = if (p.date == null && p.reference == null) {
            SmsNormalizer.hash(body + "|" + receivedAt.epochSecond / DATELESS_WINDOW_SECONDS)
        } else {
            SmsNormalizer.hash(body)
        }
        val dedupeKey = p.reference?.let { "ref:${p.bankId}:$it" } ?: "sms:$hash"
        val autoRecord = policy.autoRecord()

        return db.withTransaction {
            if (db.rawSmsDao().findIdByHash(hash) != null || db.transactionDao().existsDedupeKey(dedupeKey)) {
                return@withTransaction IngestResult.Duplicate
            }

            val (sourceCard, destCard) = resolveAccounts(p, autoRecord)
            var needsReview = p.confidence < SmsParser.REVIEW_THRESHOLD
            val type = when {
                p.toLast4 == null -> p.type
                destCard != null && (p.sourceOwned || sourceCard != null) -> TransactionType.TRANSFER_OWN
                p.sourceOwned || sourceCard != null -> TransactionType.TRANSFER_OUT
                destCard != null -> TransactionType.TRANSFER_IN
                else -> {
                    needsReview = true // neither account is known: ask the user (or record, below)
                    TransactionType.TRANSFER_OUT
                }
            }
            // Auto-record: trust anything tied to a card/account or InstaPay; promos with
            // no account mention still go to Review so they never inflate spending.
            if (needsReview && autoRecord && (p.last4 != null || p.instaPay)) needsReview = false
            // A declined attempt counts as 0 either way, so it never needs review.
            if (p.status == TransactionStatus.DECLINED) needsReview = false

            val rawId = db.rawSmsDao().insert(
                RawSmsEntity(
                    sender = sender.orEmpty(),
                    receivedAt = receivedAt.toEpochMilli(),
                    bodyCipher = if (needsReview) body.toByteArray(Charsets.UTF_8) else null,
                    bodyHash = hash,
                    status = if (needsReview) RawSmsStatus.REVIEW else RawSmsStatus.PARSED,
                    templateId = null,
                )
            )

            val merchant = p.merchant ?: describe(type, p)
            val txnId = db.transactionDao().insert(
                TransactionEntity(
                    cardId = if (type == TransactionType.TRANSFER_IN) destCard?.id else sourceCard?.id,
                    rawSmsId = rawId,
                    amountMinor = p.amount.minor,
                    currency = p.amount.currency,
                    amountBaseMinor = if (p.amount.currency == BASE_CURRENCY) p.amount.minor else null,
                    merchantRaw = merchant,
                    merchantDisplay = merchant,
                    categoryId = categorize(type, p.merchant, p.instaPay),
                    type = type,
                    status = if (needsReview) TransactionStatus.PENDING_REVIEW else p.status,
                    occurredAt = occurredAt(p, receivedAt).toEpochMilli(),
                    source = source,
                    confidence = p.confidence,
                    reviewed = false,
                    excluded = p.excluded,
                    note = p.note,
                    linkedTxnId = null,
                    dedupeKey = dedupeKey,
                )
            )
            // Paying a credit card settles its latest open statement.
            if (txnId > 0 && p.cardPayment && sourceCard != null) {
                db.statementDao().latestOpen(sourceCard.id)?.let { st ->
                    db.statementDao().update(st.copy(paidMinor = st.paidMinor + p.amount.minor))
                }
            }
            // A refund/reversal is tied to its purchase; a reversal cancels that purchase.
            if (txnId > 0 && !needsReview && (type == TransactionType.REFUND || type == TransactionType.REVERSAL)) {
                linker.link(txnId)
            }
            IngestResult.Added(txnId, needsReview)
        }
    }

    private suspend fun ingestStatement(st: CardStatement, receivedAt: Instant): IngestResult = db.withTransaction {
        val cards = db.cardDao()
        val card = cards.find(st.bankId, st.last4.value) ?: run {
            val bankName = SeedData.banks.firstOrNull { it.id == st.bankId }?.nameEn ?: st.bankId
            val id = cards.insert(
                CardEntity(
                    bankId = st.bankId,
                    last4 = st.last4.value,
                    nickname = "$bankName credit card ••${st.last4.value}",
                    colorArgb = AUTO_COLORS[cards.count() % AUTO_COLORS.size],
                    kind = AccountKind.CARD,
                    autoAdded = true,
                )
            )
            cards.get(id)!!
        }
        val due = st.dueDate.toEpochDay()
        val existing = db.statementDao().find(card.id, due)
        val id = if (existing != null) {
            db.statementDao().update(existing.copy(totalMinor = st.total.minor, minDueMinor = st.minimumDue.minor, currency = st.total.currency))
            existing.id
        } else {
            db.statementDao().insert(
                CardStatementEntity(
                    cardId = card.id,
                    currency = st.total.currency,
                    totalMinor = st.total.minor,
                    minDueMinor = st.minimumDue.minor,
                    dueEpochDay = due,
                    issuedAt = receivedAt.toEpochMilli(),
                    paidMinor = 0,
                    remindedMask = 0,
                )
            )
        }
        IngestResult.Statement(id)
    }

    /**
     * Fixed income (salary, allowances): recorded as money in (never spending) with the
     * amount the user set for that source. The first time, the amount is unknown, so it
     * waits in Review for the user to type it; after that it is automatic.
     */
    private suspend fun ingestIncome(n: IncomeNotice, body: String, sender: String?, receivedAt: Instant, source: TransactionSource): IngestResult {
        val day = periods.localDate(receivedAt)
        val dedupeKey = "income:${n.key}:${day.toEpochDay()}"
        val result = db.withTransaction {
            if (db.transactionDao().existsDedupeKey(dedupeKey)) return@withTransaction IngestResult.Duplicate
            db.incomeSourceDao().insert(IncomeSourceEntity(n.key, n.label, amountMinor = null, isSalary = n.isSalary))
            val src = db.incomeSourceDao().get(n.key)
            val amount = src?.amountMinor
            val needsAmount = amount == null
            val rawId = db.rawSmsDao().insert(
                RawSmsEntity(
                    sender = sender.orEmpty(),
                    receivedAt = receivedAt.toEpochMilli(),
                    bodyCipher = if (needsAmount) body.toByteArray(Charsets.UTF_8) else null,
                    bodyHash = SmsNormalizer.hash(body + "|" + dedupeKey),
                    status = if (needsAmount) RawSmsStatus.REVIEW else RawSmsStatus.PARSED,
                    templateId = null,
                )
            ).takeIf { it > 0 }
            val id = db.transactionDao().insert(
                TransactionEntity(
                    cardId = null,
                    rawSmsId = rawId,
                    amountMinor = amount ?: 0,
                    currency = BASE_CURRENCY,
                    amountBaseMinor = amount ?: 0,
                    merchantRaw = n.label,
                    merchantDisplay = src?.label ?: n.label,
                    categoryId = INCOME_CATEGORY,
                    type = TransactionType.TRANSFER_IN,
                    status = if (needsAmount) TransactionStatus.PENDING_REVIEW else TransactionStatus.SUCCESS,
                    occurredAt = receivedAt.toEpochMilli(),
                    source = source,
                    confidence = 1f,
                    reviewed = !needsAmount,
                    excluded = false,
                    note = null,
                    linkedTxnId = null,
                    dedupeKey = dedupeKey,
                )
            )
            IngestResult.Income(id, needsAmount, n.isSalary)
        }
        // A salary marks the start of a new pay cycle.
        if (result is IngestResult.Income && n.isSalary) settings.addSalaryDate(day)
        return result
    }

    private suspend fun resolveAccounts(p: ParsedSms, autoRecord: Boolean): Pair<CardEntity?, CardEntity?> {
        val cards = db.cardDao()
        val bankId = p.bankId
        if (bankId == null) {
            // Fallback parse: bank unknown. Link only if exactly one card has these digits.
            val last4 = p.last4 ?: return null to null
            val matches = cards.findByLast4(last4.value)
            if (matches.size == 1) return matches[0] to null
            if (matches.isEmpty() && autoRecord && p.type in OWN_DEBIT_TYPES) {
                // A debit from a card we don't know yet: add it under "Other bank" so it
                // shows on the dashboard; the user can rename it.
                val kind = if (p.type == TransactionType.TRANSFER_OUT) AccountKind.ACCOUNT else AccountKind.CARD
                val id = cards.insert(
                    CardEntity(
                        bankId = SeedData.OTHER_BANK_ID,
                        last4 = last4.value,
                        nickname = (if (p.instaPay) "InstaPay" else if (kind == AccountKind.ACCOUNT) "Account" else "Card") + " ••${last4.value}",
                        colorArgb = AUTO_COLORS[cards.count() % AUTO_COLORS.size],
                        kind = kind,
                        autoAdded = true,
                    )
                )
                return cards.get(id) to null
            }
            return null to null
        }
        val last4 = p.last4
        var source = last4?.let { cards.find(bankId, it.value) }
        if (source == null && p.sourceOwned && last4 != null) {
            val bankName = SeedData.banks.firstOrNull { it.id == bankId }?.nameEn ?: bankId
            val label = if (p.accountKind == AccountKind.ACCOUNT) "$bankName account" else bankName
            val id = cards.insert(
                CardEntity(
                    bankId = bankId,
                    last4 = last4.value,
                    nickname = "$label ••${last4.value}",
                    colorArgb = AUTO_COLORS[cards.count() % AUTO_COLORS.size],
                    kind = p.accountKind,
                    autoAdded = true,
                )
            )
            source = cards.get(id)
        }
        val dest = p.toLast4?.let { cards.find(bankId, it.value) }
        return source to dest
    }

    /** Learned rule for this merchant first (your corrections win), then InstaPay, then the type default. */
    private suspend fun categorize(type: TransactionType, merchant: String?, instaPay: Boolean): String {
        merchant?.let { m -> Merchants.key(m).takeIf { it.isNotEmpty() } }
            ?.let { db.merchantRuleDao().find(it)?.categoryId }
            ?.let { return it }
        return when {
            instaPay && type == TransactionType.TRANSFER_OUT -> InstaPay.CATEGORY_ID
            else -> categorizeByType(type)
        }
    }

    private fun categorizeByType(type: TransactionType): String = when (type) {
        TransactionType.ATM_WITHDRAWAL -> "atm"
        TransactionType.TRANSFER_OUT, TransactionType.TRANSFER_IN, TransactionType.TRANSFER_OWN -> "transfers"
        else -> "other"
    }

    /** A readable label when the SMS names no merchant, e.g. "••1111 → ••2222". */
    private fun describe(type: TransactionType, p: ParsedSms): String {
        val from = p.last4?.let { "••${it.value}" }
        val to = p.toLast4?.let { "••${it.value}" }
        return when {
            from != null && to != null -> "$from → $to"
            type == TransactionType.ATM_WITHDRAWAL -> "ATM"
            type == TransactionType.FEE -> "Bank fee"
            else -> from ?: "Bank SMS"
        }
    }

    /** SMS date + time when given; date only -> the receive time if same day, else noon. */
    private fun occurredAt(p: ParsedSms, receivedAt: Instant): Instant {
        val date = p.date ?: return receivedAt
        val time = p.time
        if (time != null) return date.atTime(time).atZone(periods.zone).toInstant()
        return if (date == periods.localDate(receivedAt)) receivedAt
        else date.atTime(LocalTime.NOON).atZone(periods.zone).toInstant()
    }

    private companion object {
        const val BASE_CURRENCY = "EGP"
        const val INCOME_CATEGORY = "income"
        const val DATELESS_WINDOW_SECONDS = 600L
        val OWN_DEBIT_TYPES = setOf(
            TransactionType.PURCHASE, TransactionType.ONLINE_PURCHASE, TransactionType.ATM_WITHDRAWAL,
            TransactionType.FEE, TransactionType.TRANSFER_OUT,
        )
        val AUTO_COLORS = listOf(0xFF2F7BFF, 0xFF22D3EE, 0xFFB57BFF, 0xFF2BD99F, 0xFFFF8A4C, 0xFFFFC542)
    }
}
