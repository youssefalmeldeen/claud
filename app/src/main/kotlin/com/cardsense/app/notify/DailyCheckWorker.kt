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
 * Once a day (around 10:00): credit-card bill reminders and the budget check, so alerts
 * still fire on days with no bank SMS. Runs offline; WorkManager survives reboots.
 */
class DailyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun notifier(): Notifier
    }

    override suspend fun doWork(): Result {
        val notifier = EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).notifier()
        runCatching { notifier.checkCardBills() }
        runCatching { notifier.checkBudget() }
        return Result.success()
    }

    companion object {
        private const val NAME = "daily-check"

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
