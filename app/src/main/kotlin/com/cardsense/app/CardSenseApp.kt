package com.cardsense.app

import android.app.Application
import com.cardsense.app.notify.DailyCheckWorker
import com.cardsense.app.notify.Notifier
import com.cardsense.data.repo.CardDeduplicator
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class CardSenseApp : Application() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun dedup(): CardDeduplicator
    }

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        DailyCheckWorker.schedule(this)
        // Fold duplicate cards/accounts left by older versions (cheap; no-op when there are none).
        val dedup = EntryPointAccessors.fromApplication(this, Deps::class.java).dedup()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { dedup.mergeDuplicates() } }
    }
}
