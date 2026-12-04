package com.cardsense.core.parse

import com.cardsense.core.model.Digits
import java.security.MessageDigest

/**
 * Brings bank SMS text into one canonical form before matching, so a template
 * does not break on invisible differences:
 *  - Arabic-Indic digits -> ASCII, Arabic decimal/thousands marks -> . and ,
 *  - bidi control marks, tatweel and harakat removed
 *  - letter variants unified: أ إ آ -> ا, ى -> ي, ة -> ه
 *  - all whitespace runs -> one space
 *
 * Templates are normalized with the same letter rules, so they can be written
 * with the bank's original spelling.
 */
object SmsNormalizer {

    private val invisible = Regex("[​-‏‪-‮⁦-⁩؜ـً-ْ]")
    private val spaces = Regex("\\s+")

    fun normalize(text: String): String =
        unifyLetters(Digits.toAscii(text.replace(invisible, ""))).replace(spaces, " ").trim()

    fun unifyLetters(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            out.append(
                when (c) {
                    'أ', 'إ', 'آ', 'ٱ' -> 'ا'
                    'ى' -> 'ي'
                    'ة' -> 'ه'
                    else -> c
                }
            )
        }
        return out.toString()
    }

    /** SHA-256 of the normalized text: identifies the same SMS across live receipt, import and paste. */
    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(normalize(text).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/**
 * Drops one-time passwords and verification codes before any parsing happens.
 * A message that matches is discarded without being stored or logged.
 */
object OtpFilter {
    private val markers = listOf(
        "otp", "one time password", "one-time password", "one time code", "verification code",
        "activation code", "passcode", "do not share", "don't share", "never share",
        "كلمة السر", "كلمة المرور", "كلمة مرور", "رمز التحقق", "رمز التفعيل", "رمز الدخول", "رمز التاكيد",
        "كود التحقق", "كود التفعيل", "الكود", "الرقم السري", "لا تشارك", "لا تفصح",
    ).map { SmsNormalizer.normalize(it).lowercase() }

    fun isOtp(normalized: String): Boolean {
        val lower = normalized.lowercase()
        return markers.any { lower.contains(it) }
    }
}
