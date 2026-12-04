package com.cardsense.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.SeedCallback
import com.cardsense.data.db.TransactionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DatabaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: CardSenseDatabase

    @Before fun setUp() {
        System.loadLibrary("sqlcipher")
        db = Room.inMemoryDatabaseBuilder(context, CardSenseDatabase::class.java)
            .openHelperFactory(SupportOpenHelperFactory("test-key".toByteArray()))
            .addCallback(SeedCallback)
            .build()
    }

    @After fun tearDown() = db.close()

    @Test fun seedsBanksAndCategories() = runTest {
        assertEquals(6, db.bankDao().observeAll().first().size)
        assertEquals(13, db.categoryDao().observeAll().first().size)
    }

    @Test(expected = SQLiteConstraintException::class)
    fun sameCardCannotBeAddedTwice() = runTest {
        db.cardDao().insert(CardEntity(bankId = "cib", last4 = "1234", nickname = "A", colorArgb = 0))
        db.cardDao().insert(CardEntity(bankId = "cib", last4 = "1234", nickname = "B", colorArgb = 0))
    }

    @Test fun duplicateTransactionIsIgnored() = runTest {
        val card = db.cardDao().insert(CardEntity(bankId = "cib", last4 = "1234", nickname = "A", colorArgb = 0))
        val t = TransactionEntity(
            cardId = card, rawSmsId = null, amountMinor = 10_000, currency = "EGP", amountBaseMinor = 10_000,
            merchantRaw = "x", merchantDisplay = "x", categoryId = "other", type = TransactionType.PURCHASE,
            status = TransactionStatus.SUCCESS, occurredAt = 1L, source = TransactionSource.MANUAL,
            confidence = 1f, reviewed = true, excluded = false, note = null, linkedTxnId = null, dedupeKey = "k1",
        )
        assertTrue(db.transactionDao().insert(t) > 0)
        assertEquals(-1L, db.transactionDao().insert(t))
        assertEquals(1, db.transactionDao().observeRecent(10).first().size)
    }

    @Test fun databaseFileIsEncryptedOnDisk() = runTest {
        val name = "encryption-check.db"
        context.deleteDatabase(name)
        val fileDb = Room.databaseBuilder(context, CardSenseDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory("another-key".toByteArray()))
            .addCallback(SeedCallback)
            .build()
        fileDb.cardDao().insert(CardEntity(bankId = "nbe", last4 = "9876", nickname = "Plain?", colorArgb = 0))
        fileDb.close()

        val bytes = File(context.getDatabasePath(name).path).readBytes()
        val header = String(bytes.copyOfRange(0, 15), Charsets.US_ASCII)
        assertFalse("Plain SQLite header found: DB is not encrypted", header == "SQLite format 3")
        assertFalse("Card nickname readable on disk", String(bytes, Charsets.ISO_8859_1).contains("Plain?"))
        context.deleteDatabase(name)
    }
}
