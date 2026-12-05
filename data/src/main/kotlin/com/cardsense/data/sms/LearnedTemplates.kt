package com.cardsense.data.sms

import com.cardsense.core.model.AccountKind
import com.cardsense.core.model.TransactionStatus
import com.cardsense.core.model.TransactionType
import com.cardsense.core.parse.SmsTemplate
import com.cardsense.data.db.ParseTemplateEntity
import org.json.JSONObject

/** Stores formats learned from Review in the parse_templates table (source = "user"). */
internal object LearnedTemplates {

    fun toEntity(t: SmsTemplate): ParseTemplateEntity = ParseTemplateEntity(
        bankId = t.bankId,
        version = t.version,
        language = if (t.pattern.any { it in '؀'..'ۿ' }) "ar" else "en",
        regex = t.pattern,
        fieldMap = JSONObject().apply { t.dateFormat?.let { put("dateFormat", it) } }.toString(),
        typeRules = JSONObject().apply {
            put("id", t.id)
            put("type", t.type.name)
            put("status", t.status.name)
            put("accountKind", t.accountKind.name)
            put("sourceOwned", t.sourceOwned)
            put("excluded", t.excluded)
            put("ignore", t.ignore)
        }.toString(),
        priority = t.priority,
        enabled = true,
        source = "user",
    )

    fun fromEntity(e: ParseTemplateEntity): SmsTemplate? = runCatching {
        val rules = JSONObject(e.typeRules)
        val fields = JSONObject(e.fieldMap)
        SmsTemplate(
            id = rules.optString("id", "user.${e.id}"),
            bankId = e.bankId,
            version = e.version,
            pattern = e.regex,
            type = TransactionType.valueOf(rules.getString("type")),
            accountKind = AccountKind.valueOf(rules.optString("accountKind", AccountKind.CARD.name)),
            dateFormat = fields.optString("dateFormat").ifEmpty { null },
            status = TransactionStatus.valueOf(rules.optString("status", TransactionStatus.SUCCESS.name)),
            sourceOwned = rules.optBoolean("sourceOwned", false),
            priority = e.priority,
            excluded = rules.optBoolean("excluded", false),
            ignore = rules.optBoolean("ignore", false),
        ).also { it.pattern.toRegex() } // drop anything that no longer compiles
    }.getOrNull()
}
