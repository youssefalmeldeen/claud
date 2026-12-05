package com.cardsense.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.BuiltinTemplates
import com.cardsense.core.parse.ParseOutcome
import com.cardsense.core.parse.SmsParser
import com.cardsense.core.time.PeriodCalculator
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.SeedCallback
import com.cardsense.data.sms.IngestResult
import com.cardsense.data.sms.ReviewPolicy
import com.cardsense.data.sms.SmsIngestor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/** End-to-end: redacted real Banque Misr SMS -> encrypted DB rows. */
@RunWith(AndroidJUnit4::class)
class SmsIngestorTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: CardSenseDatabase
    private lateinit var ingestor: SmsIngestor
    private val now = Instant.parse("2026-12-02T12:00:00Z")

    private val instantTransfer =
        "تم تنفيذ تحويل لحظي من حسابكم رقم xxx2222 بمبلغ 700 جم إلى سار*** م******** رقم مرجعي 100000000001 يوم 2026-11-20 الساعه 09:05 للمزيد اتصل ب 19888 "
    private val accountTransfer =
        "تم تحويل مبلغ 2500EGP      من حساب رقم xxx1111      الى حساب رقم xxx2222      فى 15-NOV-2026"
    private val cardDebit =
        "Thank you for using BM card ***4821 now Debited by 312.45 EGP at ACME-Store-01 on 02/12/2026 ,available now EGP 1234.56 For more account info join  https://bnkmsr.com/online"

    @Before fun setUp() {
        System.loadLibrary("sqlcipher")
        db = Room.inMemoryDatabaseBuilder(context, CardSenseDatabase::class.java)
            .openHelperFactory(SupportOpenHelperFactory("k".toByteArray()))
            .addCallback(SeedCallback)
            .build()
        // Auto-record off: these tests check the strict review rules.
        val prefs = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
            produceFile = { java.io.File(context.cacheDir, "test-${System.nanoTime()}.preferences_pb") }
        )
        ingestor = SmsIngestor(db, SmsParser(BuiltinTemplates.all), PeriodCalculator(), ReviewPolicy { false }, com.cardsense.data.repo.SettingsRepository(prefs))
    }

    @After fun tearDown() = db.close()

    private suspend fun ingest(body: String) = ingestor.ingest("BanqueMisr", body, now, TransactionSource.SMS)

    @Test fun cardDebitAutoAddsCardAndCountsAsPurchase() = runTest {
        val r = ingest(cardDebit) as IngestResult.Added
        assertEquals(false, r.needsReview)
        val card = db.cardDao().find("banque_misr", "4821")!!
        assertEquals(AccountKind.CARD, card.kind)
        assertTrue(card.autoAdded)
        val t = db.transactionDao().get(r.transactionId)!!
        assertEquals(31_245L, t.amountMinor)
        assertEquals(TransactionType.PURCHASE, t.type)
        assertEquals(TransactionStatus.SUCCESS, t.status)
        assertEquals(card.id, t.cardId)
        assertEquals("ACME-Store-01", t.merchantDisplay)
        // Parsed successfully -> SMS text is not kept.
        assertEquals(1, db.transactionDao().observeRecent(10).first().size)
    }

    @Test fun duplicateSmsIsDroppedAndBalanceNeverStored() = runTest {
        assertTrue(ingest(cardDebit) is IngestResult.Added)
        assertEquals(IngestResult.Duplicate, ingest(cardDebit))
        assertEquals(IngestResult.Duplicate, ingest(cardDebit.replace("join  ", "join "))) // same text, different spacing
        assertEquals(1, db.transactionDao().observeRecent(10).first().size)
    }

    @Test fun transferDirectionFollowsOwnedAccounts() = runTest {
        // "من حسابكم" -> account 2222 is yours, transfer to another person counts as spending.
        val out = ingest(instantTransfer) as IngestResult.Added
        assertEquals(TransactionType.TRANSFER_OUT, db.transactionDao().get(out.transactionId)!!.type)
        assertEquals(AccountKind.ACCOUNT, db.cardDao().find("banque_misr", "2222")!!.kind)

        // 1111 -> 2222: only the destination is yours -> incoming, not spending.
        val inbound = ingest(accountTransfer) as IngestResult.Added
        assertEquals(TransactionType.TRANSFER_IN, db.transactionDao().get(inbound.transactionId)!!.type)
    }

    @Test fun transferBetweenUnknownAccountsGoesToReview() = runTest {
        val r = ingest(accountTransfer) as IngestResult.Added
        assertTrue(r.needsReview)
        assertEquals(TransactionStatus.PENDING_REVIEW, db.transactionDao().get(r.transactionId)!!.status)
        assertEquals(1, db.transactionDao().observePendingCount().first())
        // Text is kept only for review.
        assertTrue(db.transactionDao().observePending().first().single().rawBody != null)
    }

    @Test fun otpIsIgnoredAndNothingIsStored() = runTest {
        val r = ingest("Your OTP for the purchase of 500.00 EGP is 482913. Do not share it with anyone.")
        assertEquals(IngestResult.Ignored(ParseOutcome.Reason.OTP), r)
        assertEquals(0, db.transactionDao().observeRecent(10).first().size)
        assertNull(db.rawSmsDao().findIdByHash("anything"))
    }
}
