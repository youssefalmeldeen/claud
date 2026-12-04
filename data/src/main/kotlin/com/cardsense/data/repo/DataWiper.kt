package com.cardsense.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.security.DatabaseKeyManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Delete all data": removes preferences, the database file and the Keystore key.
 * After this the process must exit; the next launch starts from a clean state.
 */
@Singleton
class DataWiper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: CardSenseDatabase,
    private val keys: DatabaseKeyManager,
    private val prefs: DataStore<Preferences>,
) {
    suspend fun wipeAll() {
        prefs.edit { it.clear() }
        db.close()
        context.deleteDatabase(CardSenseDatabase.NAME)
        keys.destroy()
    }
}
