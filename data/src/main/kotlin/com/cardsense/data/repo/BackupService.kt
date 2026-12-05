package com.cardsense.data.repo

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.cardsense.core.backup.BackupCrypto
import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.BudgetPeriod
import com.cardsense.core.model.BudgetScope
import com.cardsense.core.model.RawSmsStatus
import com.cardsense.core.model.TransactionSource
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.data.db.AlertStateEntity
import com.cardsense.data.db.BudgetEntity
import com.cardsense.data.db.CardEntity
import com.cardsense.data.db.CardSenseDatabase
import com.cardsense.data.db.CardStatementEntity
import com.cardsense.data.db.IncomeSourceEntity
import com.cardsense.data.db.MerchantRuleEntity
import com.cardsense.data.db.ParseTemplateEntity
import com.cardsense.data.db.RawSmsEntity
import com.cardsense.data.db.TransactionEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypted backup to a file the user picks (Storage Access Framework), and restore.
 *
 * The file is JSON of every table (demo data and stored SMS text excluded), encrypted
 * with a password the user chooses (core BackupCrypto: PBKDF2 + AES-256-GCM). Nothing
 * leaves the phone unless the user moves the file. Restore replaces the current data
 * in one database transaction, so a failed restore changes nothing.
 */
@Singleton
class BackupService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: CardSenseDatabase,
) {
    data class Result(val transactions: Int, val cards: Int)

    class UnsupportedBackup : Exception("Unsupported backup version")

    suspend fun export(uri: Uri, password: CharArray): Result = withContext(Dispatchers.IO) {
        val d = db.backupDao()
        val cards = d.cards()
        val txns = d.transactions()
        val json = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("cards", JSONArray(cards.map(::cardJson)))
            .put("transactions", JSONArray(txns.map(::txnJson)))
            .put("rawSms", JSONArray(d.rawSms().map { r ->
                JSONObject().put("id", r.id).put("sender", r.sender).put("receivedAt", r.receivedAt)
                    .put("bodyHash", r.bodyHash).put("status", r.status.name)
            }))
            .put("merchantRules", JSONArray(d.merchantRules().map { m ->
                JSONObject().put("id", m.id).put("pattern", m.pattern).put("categoryId", m.categoryId).put("createdFrom", m.createdFrom).put("hits", m.hits)
            }))
            .put("budgets", JSONArray(d.budgets().map { b ->
                JSONObject().put("id", b.id).put("scope", b.scope.name).put("scopeRefId", b.scopeRefId).put("period", b.period.name)
                    .put("limitMinor", b.limitMinor).put("currency", b.currency)
            }))
            .put("alertStates", JSONArray(d.alertStates().map { a ->
                JSONObject().put("budgetId", a.budgetId).put("periodStart", a.periodStart).put("thresholdPct", a.thresholdPct).put("firedAt", a.firedAt)
            }))
            .put("templates", JSONArray(d.learnedTemplates().map { t ->
                JSONObject().put("bankId", t.bankId).put("version", t.version).put("language", t.language).put("regex", t.regex)
                    .put("fieldMap", t.fieldMap).put("typeRules", t.typeRules).put("priority", t.priority)
            }))
            .put("statements", JSONArray(d.statements().map { s ->
                JSONObject().put("id", s.id).put("cardId", s.cardId).put("currency", s.currency).put("totalMinor", s.totalMinor)
                    .put("minDueMinor", s.minDueMinor).put("dueEpochDay", s.dueEpochDay).put("issuedAt", s.issuedAt)
                    .put("paidMinor", s.paidMinor).put("remindedMask", s.remindedMask)
            }))
            .put("incomeSources", JSONArray(d.incomeSources().map { i ->
                JSONObject().put("key", i.key).put("label", i.label).put("amountMinor", i.amountMinor ?: JSONObject.NULL).put("isSalary", i.isSalary)
            }))
        val encrypted = BackupCrypto.encrypt(json.toString().toByteArray(Charsets.UTF_8), password)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(encrypted) } ?: error("Could not open the file")
        Result(txns.size, cards.size)
    }

    /** Throws BackupCrypto.WrongPasswordOrDamaged for a wrong password or a damaged file. */
    suspend fun restore(uri: Uri, password: CharArray): Result = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open the file")
        val json = JSONObject(String(BackupCrypto.decrypt(bytes, password), Charsets.UTF_8))
        if (json.optString("format") != FORMAT || json.optInt("version") > VERSION) throw UnsupportedBackup()

        val cards = json.getJSONArray("cards").objects().map(::cardFrom)
        val txns = json.getJSONArray("transactions").objects().map(::txnFrom)
        val raw = json.optJSONArray("rawSms").objects().map { o ->
            RawSmsEntity(o.getLong("id"), o.getString("sender"), o.getLong("receivedAt"), null, o.getString("bodyHash"), RawSmsStatus.valueOf(o.getString("status")), null)
        }
        val rules = json.optJSONArray("merchantRules").objects().map { o ->
            MerchantRuleEntity(o.getLong("id"), o.getString("pattern"), o.getString("categoryId"), o.getString("createdFrom"), o.getInt("hits"))
        }
        val budgets = json.optJSONArray("budgets").objects().map { o ->
            BudgetEntity(o.getLong("id"), BudgetScope.valueOf(o.getString("scope")), o.getString("scopeRefId"), BudgetPeriod.valueOf(o.getString("period")), o.getLong("limitMinor"), o.getString("currency"))
        }
        val alerts = json.optJSONArray("alertStates").objects().map { o ->
            AlertStateEntity(o.getLong("budgetId"), o.getLong("periodStart"), o.getInt("thresholdPct"), o.getLong("firedAt"))
        }
        val templates = json.optJSONArray("templates").objects().map { o ->
            ParseTemplateEntity(0, o.getString("bankId"), o.getInt("version"), o.getString("language"), o.getString("regex"), o.getString("fieldMap"), o.getString("typeRules"), o.getInt("priority"), true, "user")
        }
        val statements = json.optJSONArray("statements").objects().map { o ->
            CardStatementEntity(o.getLong("id"), o.getLong("cardId"), o.getString("currency"), o.getLong("totalMinor"), o.getLong("minDueMinor"), o.getLong("dueEpochDay"), o.getLong("issuedAt"), o.getLong("paidMinor"), o.getInt("remindedMask"))
        }
        val income = json.optJSONArray("incomeSources").objects().map { o ->
            IncomeSourceEntity(o.getString("key"), o.getString("label"), if (o.isNull("amountMinor")) null else o.getLong("amountMinor"), o.getBoolean("isSalary"))
        }

        db.withTransaction {
            val d = db.backupDao()
            d.clearTransactions(); d.clearAlertStates(); d.clearBudgets(); d.clearStatements(); d.clearMerchantRules()
            d.clearLearnedTemplates(); d.clearIncomeSources(); d.clearRawSms(); d.clearCards()
            d.insertCards(cards)
            d.insertRawSms(raw)
            d.insertTransactions(txns)
            d.insertMerchantRules(rules)
            d.insertBudgets(budgets)
            d.insertAlertStates(alerts)
            d.insertTemplates(templates)
            d.insertStatements(statements)
            d.insertIncomeSources(income)
        }
        Result(txns.size, cards.size)
    }

    private fun cardJson(c: CardEntity) = JSONObject().put("id", c.id).put("bankId", c.bankId).put("last4", c.last4).put("nickname", c.nickname)
        .put("colorArgb", c.colorArgb).put("active", c.active).put("kind", c.kind.name).put("autoAdded", c.autoAdded)

    private fun cardFrom(o: JSONObject) = CardEntity(
        id = o.getLong("id"), bankId = o.getString("bankId"), last4 = o.getString("last4"), nickname = o.getString("nickname"),
        colorArgb = o.getLong("colorArgb"), active = o.optBoolean("active", true), isDemo = false,
        kind = AccountKind.valueOf(o.optString("kind", AccountKind.CARD.name)), autoAdded = o.optBoolean("autoAdded", false),
    )

    private fun txnJson(t: TransactionEntity) = JSONObject()
        .put("id", t.id).put("cardId", t.cardId ?: JSONObject.NULL).put("rawSmsId", t.rawSmsId ?: JSONObject.NULL)
        .put("amountMinor", t.amountMinor).put("currency", t.currency).put("amountBaseMinor", t.amountBaseMinor ?: JSONObject.NULL)
        .put("merchantRaw", t.merchantRaw).put("merchantDisplay", t.merchantDisplay).put("categoryId", t.categoryId ?: JSONObject.NULL)
        .put("type", t.type.name).put("status", t.status.name).put("occurredAt", t.occurredAt).put("source", t.source.name)
        .put("confidence", t.confidence.toDouble()).put("reviewed", t.reviewed).put("excluded", t.excluded)
        .put("note", t.note ?: JSONObject.NULL).put("linkedTxnId", t.linkedTxnId ?: JSONObject.NULL).put("dedupeKey", t.dedupeKey)

    private fun txnFrom(o: JSONObject) = TransactionEntity(
        id = o.getLong("id"),
        cardId = o.optLongOrNull("cardId"),
        rawSmsId = o.optLongOrNull("rawSmsId"),
        amountMinor = o.getLong("amountMinor"),
        currency = o.getString("currency"),
        amountBaseMinor = o.optLongOrNull("amountBaseMinor"),
        merchantRaw = o.getString("merchantRaw"),
        merchantDisplay = o.getString("merchantDisplay"),
        categoryId = if (o.isNull("categoryId")) null else o.getString("categoryId"),
        type = TransactionType.valueOf(o.getString("type")),
        status = TransactionStatus.valueOf(o.getString("status")),
        occurredAt = o.getLong("occurredAt"),
        source = TransactionSource.valueOf(o.getString("source")),
        confidence = o.optDouble("confidence", 1.0).toFloat(),
        reviewed = o.optBoolean("reviewed", true),
        excluded = o.optBoolean("excluded", false),
        note = if (o.isNull("note")) null else o.getString("note"),
        linkedTxnId = o.optLongOrNull("linkedTxnId"),
        dedupeKey = o.getString("dedupeKey"),
    )

    private fun JSONObject.optLongOrNull(name: String): Long? = if (!has(name) || isNull(name)) null else getLong(name)

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private companion object {
        const val FORMAT = "cardsense-backup"
        const val VERSION = 1
    }
}
