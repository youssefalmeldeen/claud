package com.cardsense.core.insight

import com.cardsense.core.backup.BackupCrypto
import com.cardsense.core.model.Money
import com.cardsense.core.model.Transaction
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class InsightsTest {
    private val zone = ZoneId.of("Africa/Cairo")
    private var nextId = 1L

    private fun txn(date: String, minor: Long, merchant: String = "Shop", cat: String? = "shopping") = Transaction(
        id = nextId++, cardId = 1, amount = Money(minor, "EGP"), amountBaseMinor = minor,
        merchantRaw = merchant, merchantDisplay = merchant, categoryId = cat, type = TransactionType.PURCHASE,
        status = TransactionStatus.SUCCESS, occurredAt = LocalDate.parse(date).atTime(12, 0).atZone(zone).toInstant(),
        source = TransactionSource.SMS, confidence = 1f, reviewed = true, excluded = false, note = null, linkedTxnId = null,
    )

    @Test fun `projection needs 5 days and scales to the period`() {
        assertNull(Projection.estimateMinor(100_000, 4, 30))
        assertEquals(600_000L, Projection.estimateMinor(100_000, 5, 30))
    }

    @Test fun `safe to spend per day`() {
        assertEquals(100_000L, SafeToSpend.perDayMinor(2_000_000, 1_000_000, 10))
        assertEquals(0L, SafeToSpend.perDayMinor(1_000_000, 1_200_000, 10))
        assertNull(SafeToSpend.perDayMinor(null, 1, 10))
    }

    @Test fun `monthly subscription is detected with its next date`() {
        val list = listOf(
            txn("2026-10-03", 19_900, "NETFLIX.COM"), txn("2026-11-04", 19_900, "Netflix.com"), txn("2026-12-03", 21_000, "NETFLIX.COM"),
            txn("2026-11-10", 50_000, "Carrefour"), txn("2026-12-22", 120_000, "Carrefour"),
        )
        val r = RecurringDetector.detect(list, zone)
        assertEquals(1, r.size)
        assertEquals(3, r[0].months)
        assertEquals(19_900L, r[0].typicalMinor)
        assertEquals(LocalDate.parse("2027-01-03"), r[0].nextDate)
    }

    @Test fun `unusual purchase is flagged against the category median`() {
        val history = (1..8).map { txn("2026-11-%02d".format(it), 30_000 + it * 1000L, "Cafe $it", "restaurants") }
        val big = txn("2026-12-01", 250_000, "Fancy", "restaurants")
        val normal = txn("2026-12-02", 35_000, "Cafe", "restaurants")
        val flagged = UnusualDetector.unusual(listOf(big, normal), history + big + normal)
        assertEquals(listOf(big.id), flagged.map { it.id })
    }

    @Test fun `backup round trip, wrong password and tampering`() {
        val data = "{\"transactions\":[1,2,3],\"name\":\"كارفور\"}".toByteArray()
        val pw = "correct horse".toCharArray()
        val enc = BackupCrypto.encrypt(data, pw, iterations = 20_000)
        assertArrayEquals(data, BackupCrypto.decrypt(enc, "correct horse".toCharArray()))
        assertThrows(BackupCrypto.WrongPasswordOrDamaged::class.java) { BackupCrypto.decrypt(enc, "wrong password".toCharArray()) }
        val tampered = enc.copyOf().also { it[it.size - 5] = (it[it.size - 5].toInt() xor 1).toByte() }
        assertThrows(BackupCrypto.WrongPasswordOrDamaged::class.java) { BackupCrypto.decrypt(tampered, pw) }
        assertTrue(!String(enc, Charsets.ISO_8859_1).contains("transactions"))
    }
}
