package com.cardsense.app

import android.app.Application
import com.cardsense.app.notify.DailyCheckWorker
import com.cardsense.app.notify.Notifier
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class CardSenseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        DailyCheckWorker.schedule(this)
    }
}
