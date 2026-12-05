package com.cardsense.app

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import android.os.SystemClock
import com.cardsense.app.security.AppLock
import com.cardsense.app.security.LockScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cardsense.app.ui.nav.CardSenseRoot
import com.cardsense.app.ui.theme.CardSenseTheme
import com.cardsense.core.model.ThemeMode
import com.cardsense.data.repo.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

// AppCompatActivity (not ComponentActivity) so per-app language switching works on Android 10-12.
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var settings: SettingsRepository

    private var locked by mutableStateOf(false)
    private var lockEnabled = false
    private var backgroundAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // App lock: read once before the first frame so no data flashes before the lock.
        lockEnabled = runBlocking { settings.appLock.first() } && AppLock.canUse(this)
        locked = lockEnabled && savedInstanceState?.getBoolean(KEY_UNLOCKED) != true
        lifecycleScope.launch { settings.appLock.collect { lockEnabled = it } }
        // Financial data: block screenshots, screen recording and Recents thumbnails.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()

        setContent {
            val mode by settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)
            val dark = when (mode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            CardSenseTheme(darkTheme = dark) {
                if (locked) {
                    LockScreen(onUnlock = { AppLock.prompt(this@MainActivity) { locked = false } })
                } else {
                    CardSenseRoot()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        backgroundAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        if (lockEnabled && backgroundAt > 0 && SystemClock.elapsedRealtime() - backgroundAt > AppLock.RELOCK_AFTER_MS) {
            locked = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_UNLOCKED, !locked)
    }

    private companion object {
        const val KEY_UNLOCKED = "unlocked"
    }
}
