package com.cardsense.core.backup

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backup file:
 *   "CSB1" | iterations (int) | salt (16) | iv (12) | AES-256-GCM(ciphertext + tag)
 * Key = PBKDF2-HMAC-SHA256(password, salt, iterations). A wrong password or any change to
 * the file fails the GCM tag check, so a damaged file is never half-restored.
 */
object BackupCrypto {
    private val MAGIC = "CSB1".toByteArray()
    const val DEFAULT_ITERATIONS = 210_000
    const val MIN_PASSWORD = 8

    class WrongPasswordOrDamaged : Exception("Wrong password or damaged backup")

    fun encrypt(plain: ByteArray, password: CharArray, iterations: Int = DEFAULT_ITERATIONS, random: SecureRandom = SecureRandom()): ByteArray {
        require(password.size >= MIN_PASSWORD) { "Password too short" }
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val body = cipher.doFinal(plain)
        return ByteBuffer.allocate(MAGIC.size + 4 + salt.size + iv.size + body.size)
            .put(MAGIC).putInt(iterations).put(salt).put(iv).put(body).array()
    }

    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        if (file.size < MAGIC.size + 4 + 16 + 12 + 16) throw WrongPasswordOrDamaged()
        val buf = ByteBuffer.wrap(file)
        val magic = ByteArray(4).also { buf.get(it) }
        if (!magic.contentEquals(MAGIC)) throw WrongPasswordOrDamaged()
        val iterations = buf.int
        if (iterations !in 10_000..5_000_000) throw WrongPasswordOrDamaged()
        val salt = ByteArray(16).also { buf.get(it) }
        val iv = ByteArray(12).also { buf.get(it) }
        val body = ByteArray(buf.remaining()).also { buf.get(it) }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
            cipher.updateAAD(MAGIC)
            cipher.doFinal(body)
        } catch (e: javax.crypto.AEADBadTagException) {
            throw WrongPasswordOrDamaged()
        }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
