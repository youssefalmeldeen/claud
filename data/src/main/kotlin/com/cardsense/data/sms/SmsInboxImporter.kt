package com.cardsense.data.sms

import android.content.Context
import android.provider.Telephony
import com.cardsense.core.model.TransactionSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One-time scan of the SMS inbox (needs READ_SMS, requested only when the user taps
 * "Import past messages"). Every message goes through the same [SmsIngestor], so OTPs
 * and non-bank messages are dropped without being stored, and re-running is safe:
 * already-imported messages come back as duplicates.
 */
@Singleton
class SmsInboxImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ingestor: SmsIngestor,
    private val clock: Clock,
    private val dedup: com.cardsense.data.repo.CardDeduplicator,
) {
    data class Summary(val scanned: Int, val added: Int, val needsReview: Int, val duplicates: Int)

    /** [days] back from now; up to 10 years. */
    suspend fun import(days: Long = 90): Summary = withContext(Dispatchers.IO) {
        val cutoff = clock.instant().minus(Duration.ofDays(days.coerceIn(1, 3650))).toEpochMilli()
        var scanned = 0
        var added = 0
        var review = 0
        var duplicates = 0
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?",
            arrayOf(cutoff.toString()),
            "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            val addressCol = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyCol = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateCol = c.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (c.moveToNext()) {
                val body = c.getString(bodyCol) ?: continue
                scanned++
                when (val r = ingestor.ingest(c.getString(addressCol), body, Instant.ofEpochMilli(c.getLong(dateCol)), TransactionSource.IMPORT)) {
                    is IngestResult.Added -> if (r.needsReview) review++ else added++
                    is IngestResult.Income -> if (r.needsAmount) review++ else added++
                    is IngestResult.Statement -> added++
                    IngestResult.Duplicate -> duplicates++
                    is IngestResult.Ignored -> Unit
                }
            }
        }
        runCatching { dedup.mergeDuplicates() }
        Summary(scanned, added, review, duplicates)
    }
}
