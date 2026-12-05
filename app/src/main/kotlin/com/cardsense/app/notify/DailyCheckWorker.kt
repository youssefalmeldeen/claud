package com.cardsense.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Once a day (around 10:00): credit-card bill reminders, budget check, morning summary
 * (and weekly summary on the first day of the week), and SMS-text retention. Runs offline;
 * WorkManager survives reboots.
 */
class DailyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun notifier(): Notifier
        fun database(): com.cardsense.data.db.CardSenseDatabase
    }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java)
        val notifier = deps.notifier()
        runCatching { notifier.checkCardBills() }
        runCatching { notifier.checkBudget() }
        runCatching { notifier.postSummaries() }
        // Retention: stored SMS text (kept only for Review) is wiped after 30 days; the hash stays for dedupe.
        runCatching {
            deps.database().rawSmsDao().purgeBodiesBefore(System.currentTimeMillis() - RETENTION_DAYS * 86_400_000L)
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "daily-check"
        private const val RETENTION_DAYS = 30L

        fun schedule(context: Context) {
            val now = LocalDateTime.now(ZoneId.of("Africa/Cairo"))
            var next = now.toLocalDate().atTime(10, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val delay = Duration.between(now, next).toMinutes().coerceAtLeast(1)
            val request = PeriodicWorkRequestBuilder<DailyCheckWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(delay, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
