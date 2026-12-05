package com.cardsense.app.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cardsense.app.MainActivity
import com.cardsense.app.R
import com.cardsense.app.ui.common.formatMoney
import com.cardsense.core.calc.SpendingRules
import com.cardsense.core.insight.SafeToSpend
import com.cardsense.core.model.BudgetPeriod
import com.cardsense.core.model.BudgetScope
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.InstaPay
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.db.AlertStateEntity
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.toDomain
import com.cardsense.data.repo.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local notifications only (the app has no internet permission):
 *  - "Transaction recorded" for every live bank SMS that becomes a transaction
 *  - "Budget" when the monthly budget passes 80% and 100%, once each per month
 *    (the alert_state table guarantees no repeats).
 */
@Singleton
class Notifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: CardSenseDatabase,
    private val settings: SettingsRepository,
    private val periods: PeriodCalculator,
    private val clock: Clock,
) {

    /** Called after a live SMS was recorded as [txnId]. */
    suspend fun onRecorded(txnId: Long, needsReview: Boolean) {
        if (!settings.notifyTransactions.first()) return
        val entity = db.transactionDao().get(txnId) ?: return
        val txn = entity.toDomain()
        if (txn.status == TransactionStatus.DECLINED) {
            val title = if (txn.amount.minor == 0L) context.getString(R.string.notif_declined_at_title, txn.merchantDisplay)
            else context.getString(R.string.notif_declined_title, money(txn.amount.minor, txn.amount.currency))
            val body = listOfNotNull(if (txn.amount.minor == 0L) null else txn.merchantDisplay, txn.note).joinToString(" · ")
            post(CH_TXN, (NOTIF_TXN_BASE + txnId).toInt(), title, body)
            return
        }
        val card = txn.cardId?.let { db.cardDao().get(it) }
        val cardLabel = card?.let { "${it.nickname}" }
        val instaPay = txn.categoryId == InstaPay.CATEGORY_ID

        val title = when {
            needsReview -> context.getString(R.string.notif_review_title, money(txn.amount.minor, txn.amount.currency))
            instaPay -> context.getString(R.string.notif_instapay_title, money(txn.amount.minor, txn.amount.currency))
            txn.type == TransactionType.TRANSFER_OUT -> context.getString(R.string.notif_transfer_title, money(txn.amount.minor, txn.amount.currency))
            txn.type == TransactionType.TRANSFER_OWN -> context.getString(R.string.notif_own_title, money(txn.amount.minor, txn.amount.currency))
            txn.type == TransactionType.TRANSFER_IN -> context.getString(R.string.notif_in_title, money(txn.amount.minor, txn.amount.currency))
            txn.type == TransactionType.REFUND || txn.type == TransactionType.REVERSAL -> context.getString(R.string.notif_refund_title, money(txn.amount.minor, txn.amount.currency))
            else -> context.getString(R.string.notif_spent_title, money(txn.amount.minor, txn.amount.currency))
        }
        val who = if (txn.type == TransactionType.TRANSFER_OUT) context.getString(R.string.notif_to, txn.merchantDisplay) else txn.merchantDisplay
        val month = periods.month(clock.instant())
        val spent = monthSpent(month.start.toEpochMilli(), month.endExclusive.toEpochMilli())
        val body = buildString {
            append(who)
            if (cardLabel != null) append(" · ").append(cardLabel)
            append('\n')
            append(context.getString(R.string.notif_month_total, money(spent)))
            if (needsReview) append('\n').append(context.getString(R.string.notif_review_hint))
        }
        post(CH_TXN, (NOTIF_TXN_BASE + txnId).toInt(), title, body)
    }

    /** A new credit-card statement: what is owed and by when. */
    suspend fun onStatement(statementId: Long) {
        if (!settings.notifyBudget.first()) return
        val st = db.statementDao().get(statementId) ?: return
        val card = db.cardDao().get(st.cardId)
        val due = java.time.LocalDate.ofEpochDay(st.dueEpochDay)
        post(
            CH_BUDGET, (NOTIF_BILL_BASE + statementId).toInt(),
            context.getString(R.string.notif_statement_title, card?.nickname ?: "••", money(st.totalMinor, st.currency)),
            context.getString(R.string.notif_statement_body, money(st.minDueMinor, st.currency), dateText(due)),
        )
        checkCardBills()
    }

    /** Salary / allowance arrived. */
    suspend fun onIncome(txnId: Long, needsAmount: Boolean) {
        if (!settings.notifyTransactions.first()) return
        val t = db.transactionDao().get(txnId) ?: return
        val title = if (needsAmount) context.getString(R.string.notif_income_needs_amount_title, t.merchantDisplay)
        else context.getString(R.string.notif_income_title, t.merchantDisplay, money(t.amountMinor, t.currency))
        val body = context.getString(if (needsAmount) R.string.notif_income_needs_amount_body else R.string.notif_income_body)
        post(CH_TXN, (NOTIF_TXN_BASE + txnId).toInt(), title, body)
    }

    /**
     * Credit-card bill reminders: 3 days before, 1 day before and on the due date, each
     * once (tracked in the statement's remindedMask). Paid bills are skipped.
     */
    suspend fun checkCardBills() {
        if (!settings.notifyBudget.first()) return
        val today = periods.localDate(clock.instant())
        db.statementDao().open(today.toEpochDay()).forEach { st ->
            val daysLeft = st.dueEpochDay - today.toEpochDay()
            val bit = when {
                daysLeft <= 0L -> 4
                daysLeft <= 1L -> 2
                daysLeft <= 3L -> 1
                else -> return@forEach
            }
            if (st.remindedMask and bit != 0) return@forEach
            db.statementDao().update(st.copy(remindedMask = st.remindedMask or bit or (bit - 1)))
            val card = db.cardDao().get(st.cardId)
            val remaining = (st.totalMinor - st.paidMinor).coerceAtLeast(0)
            val minLeft = (st.minDueMinor - st.paidMinor).coerceAtLeast(0)
            val title = when (bit) {
                4 -> context.getString(R.string.notif_bill_today_title, card?.nickname ?: "••")
                2 -> context.getString(R.string.notif_bill_tomorrow_title, card?.nickname ?: "••")
                else -> context.getString(R.string.notif_bill_soon_title, card?.nickname ?: "••", daysLeft.toInt())
            }
            val body = context.getString(R.string.notif_bill_body, money(remaining, st.currency), money(minLeft, st.currency))
            post(CH_BUDGET, (NOTIF_BILL_BASE + st.id).toInt(), title, body)
        }
    }

    private fun dateText(d: java.time.LocalDate): String =
        java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(locale()).format(d)

    /**
     * Budget alerts for every monthly budget (overall, per category, per card) at the
     * levels chosen in Settings. Each level fires once per budget per pay cycle
     * (alert_state), and never again in the same cycle after a refund.
     */
    suspend fun checkBudget() {
        if (!settings.notifyBudget.first()) return
        val levels = settings.alertThresholds.first()
        val month = periods.month(clock.instant())
        val start = month.start.toEpochMilli()
        val txns = db.transactionDao().between(start, month.endExclusive.toEpochMilli()).map { it.toDomain() }
        val categories = db.categoryDao().observeAll().first().associateBy { it.id }
        db.budgetDao().all().filter { it.period == BudgetPeriod.MONTHLY && it.limitMinor > 0 }.forEach { budget ->
            val scoped = when (budget.scope) {
                BudgetScope.OVERALL -> txns
                BudgetScope.CATEGORY -> txns.filter { it.categoryId == budget.scopeRefId }
                BudgetScope.CARD -> txns.filter { it.cardId?.toString() == budget.scopeRefId }
            }
            val spent = SpendingRules.netMinor(scoped)
            val pct = (spent * 100 / budget.limitMinor).toInt()
            var fired: Int? = null
            for (level in levels) {
                if (pct < level) break
                if (db.alertStateDao().insert(AlertStateEntity(budget.id, start, level, clock.millis())) != -1L) fired = level
            }
            val level = fired ?: return@forEach
            val name = when (budget.scope) {
                BudgetScope.OVERALL -> context.getString(R.string.budget_overall)
                BudgetScope.CATEGORY -> categories[budget.scopeRefId]?.let { if (isArabic()) it.nameAr.ifBlank { it.nameEn } else it.nameEn } ?: budget.scopeRefId
                BudgetScope.CARD -> budget.scopeRefId.toLongOrNull()?.let { db.cardDao().get(it)?.nickname } ?: "••"
            }
            val (title, body) = if (level >= 100) {
                context.getString(R.string.notif_budget_over_named, name) to
                    context.getString(R.string.notif_budget_over_body, money(spent), money(budget.limitMinor), money(spent - budget.limitMinor))
            } else {
                context.getString(R.string.notif_budget_warn_named, pct, name) to
                    context.getString(R.string.notif_budget_warn_body, money(budget.limitMinor - spent), money(budget.limitMinor))
            }
            post(CH_BUDGET, (NOTIF_BUDGET_BASE + budget.id).toInt(), title, body)
        }
    }

    /**
     * Morning summary (once a day): yesterday's spending, the cycle so far and how much
     * can be spent per day to stay within the budget. On the first day of the week it
     * also covers last week.
     */
    suspend fun postSummaries() {
        val now = clock.instant()
        val today = periods.localDate(now)
        if (settings.lastSummaryDay.first() == today.toEpochDay()) return
        val daily = settings.dailySummary.first()
        val weekly = settings.weeklySummary.first() && periods.week(now).start == periods.day(now).start
        if (!daily && !weekly) return
        settings.setLastSummaryDay(today.toEpochDay())

        val yesterday = periods.day(now.minusSeconds(86_400))
        val month = periods.month(now)
        val ySpent = monthSpent(yesterday.start.toEpochMilli(), yesterday.endExclusive.toEpochMilli())
        val mSpent = monthSpent(month.start.toEpochMilli(), month.endExclusive.toEpochMilli())
        val budget = db.budgetDao().find(BudgetScope.OVERALL.name, "", BudgetPeriod.MONTHLY.name)?.limitMinor
        val daysLeft = periods.datesIn(month).count { it >= today }
        val safe = SafeToSpend.perDayMinor(budget, mSpent, daysLeft)

        if (daily) {
            val body = buildString {
                append(context.getString(R.string.summary_month, money(mSpent)))
                if (budget != null) append(" / ").append(money(budget))
                if (safe != null) append('\n').append(context.getString(R.string.summary_safe, money(safe)))
            }
            post(CH_SUMMARY, NOTIF_DAILY_ID, context.getString(R.string.summary_daily_title, money(ySpent)), body)
        }
        if (weekly) {
            val lastWeek = periods.week(now.minusSeconds(86_400))
            val txns = db.transactionDao().between(lastWeek.start.toEpochMilli(), lastWeek.endExclusive.toEpochMilli()).map { it.toDomain() }
            val wSpent = SpendingRules.netMinor(txns)
            val prev = periods.week(lastWeek.start.minusSeconds(1))
            val pSpent = monthSpent(prev.start.toEpochMilli(), prev.endExclusive.toEpochMilli())
            val top = txns.filter(SpendingRules::isSpending).groupBy { it.categoryId }
                .maxByOrNull { (_, l) -> SpendingRules.netMinor(l) }?.key
            val topName = top?.let { id -> db.categoryDao().observeAll().first().firstOrNull { it.id == id } }
                ?.let { if (isArabic()) it.nameAr.ifBlank { it.nameEn } else it.nameEn }
            val change = if (pSpent > 0) ((wSpent - pSpent) * 100 / pSpent).toInt() else null
            val body = listOfNotNull(
                change?.let { context.getString(if (it >= 0) R.string.summary_week_up else R.string.summary_week_down, kotlin.math.abs(it)) },
                topName?.let { context.getString(R.string.summary_week_top, it) },
            ).joinToString("\n")
            post(CH_SUMMARY, NOTIF_WEEKLY_ID, context.getString(R.string.summary_weekly_title, money(wSpent)), body)
        }
    }

    private fun isArabic(): Boolean = locale().language == "ar"

    private suspend fun monthSpent(start: Long, end: Long): Long =
        SpendingRules.netMinor(db.transactionDao().between(start, end).map { it.toDomain() })

    private fun money(minor: Long, currency: String = "EGP"): String = formatMoney(minor, currency, locale())

    private fun locale(): Locale = context.resources.configuration.locales[0]

    private fun canPost(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun post(channel: String, id: Int, title: String, body: String) {
        if (!canPost()) return
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_cardsense)
            .setColor(0xFF2F7BFF.toInt())
            .setContentTitle(title)
            .setContentText(body.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            // Amounts are private: hide the details on the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(if (channel == CH_BUDGET) NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS)
            .setPriority(if (channel == CH_BUDGET) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the post: nothing to do.
        }
    }

    companion object {
        /** Safe to call repeatedly; runs in Application.onCreate without touching the database. */
        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(
                NotificationChannel(CH_TXN, context.getString(R.string.channel_transactions), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = context.getString(R.string.channel_transactions_desc) }
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_BUDGET, context.getString(R.string.channel_budget), NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = context.getString(R.string.channel_budget_desc) }
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_SUMMARY, context.getString(R.string.channel_summary), NotificationManager.IMPORTANCE_LOW)
                    .apply { description = context.getString(R.string.channel_summary_desc) }
            )
        }

        private const val CH_TXN = "transactions"
        private const val CH_BUDGET = "budget"
        private const val CH_SUMMARY = "summary"
        private const val NOTIF_DAILY_ID = 2
        private const val NOTIF_WEEKLY_ID = 3
        private const val NOTIF_BUDGET_BASE = 100_000L
        private const val NOTIF_TXN_BASE = 1_000L
        private const val NOTIF_BILL_BASE = 500_000L
    }
}
