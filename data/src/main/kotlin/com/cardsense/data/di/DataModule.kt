package com.cardsense.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.cardsense.core.parse.BuiltinTemplates
import com.cardsense.core.parse.SmsParser
import com.cardsense.core.time.PeriodCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicReference
import com.cardsense.data.db.AlertStateDao
import com.cardsense.data.db.BankDao
import com.cardsense.data.db.BudgetDao
import com.cardsense.data.db.CardDao
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.MIGRATION_1_2
import com.cardsense.data.db.MIGRATION_2_3
import com.cardsense.data.db.MIGRATION_3_4
import com.cardsense.data.db.StatementDao
import com.cardsense.data.db.IncomeSourceDao
import com.cardsense.data.db.CategoryDao
import com.cardsense.data.db.MerchantRuleDao
import com.cardsense.data.db.ParseTemplateDao
import com.cardsense.data.db.RawSmsDao
import com.cardsense.data.db.TransactionDao
import com.cardsense.data.db.SeedCallback
import com.cardsense.data.repo.SettingsRepository
import com.cardsense.data.security.DatabaseKeyManager
import com.cardsense.data.sms.ReviewPolicy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context, keys: DatabaseKeyManager): CardSenseDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, CardSenseDatabase::class.java, CardSenseDatabase.NAME)
            .openHelperFactory(SupportOpenHelperFactory(keys.passphrase()))
            .addCallback(SeedCallback)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()
    }

    @Provides
    fun reviewPolicy(settings: SettingsRepository): ReviewPolicy = settings

    @Provides
    @Singleton
    fun smsParser(): SmsParser = SmsParser(BuiltinTemplates.all)

    @Provides fun bankDao(db: CardSenseDatabase): BankDao = db.bankDao()
    @Provides fun cardDao(db: CardSenseDatabase): CardDao = db.cardDao()
    @Provides fun transactionDao(db: CardSenseDatabase): TransactionDao = db.transactionDao()
    @Provides fun categoryDao(db: CardSenseDatabase): CategoryDao = db.categoryDao()
    @Provides fun budgetDao(db: CardSenseDatabase): BudgetDao = db.budgetDao()
    @Provides fun alertStateDao(db: CardSenseDatabase): AlertStateDao = db.alertStateDao()
    @Provides fun parseTemplateDao(db: CardSenseDatabase): ParseTemplateDao = db.parseTemplateDao()
    @Provides fun rawSmsDao(db: CardSenseDatabase): RawSmsDao = db.rawSmsDao()
    @Provides fun merchantRuleDao(db: CardSenseDatabase): MerchantRuleDao = db.merchantRuleDao()

    @Provides
    @Singleton
    fun preferences(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(produceFile = { context.preferencesDataStoreFile("settings") })

    @Provides
    fun clock(): Clock = Clock.systemUTC()

    /** Pay-cycle aware: month start day and salary dates come from settings. */
    @Provides
    @Singleton
    fun periodCalculator(settings: SettingsRepository): PeriodCalculator {
        // Month start day and salary dates live in DataStore. Read once (a tiny file) so the
        // first screen already uses the right pay cycle, then keep them current.
        val state = AtomicReference(runBlocking { settings.cycle.first() })
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { settings.cycle.collect { state.set(it) } }
        return PeriodCalculator(
            startDayProvider = { state.get().monthStartDay },
            salaryDates = { state.get().salaryDates },
        )
    }

    @Provides fun statementDao(db: CardSenseDatabase): StatementDao = db.statementDao()
    @Provides fun incomeSourceDao(db: CardSenseDatabase): IncomeSourceDao = db.incomeSourceDao()
}
