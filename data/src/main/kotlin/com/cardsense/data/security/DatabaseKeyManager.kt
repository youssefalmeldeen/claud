package com.cardsense.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the SQLCipher passphrase.
 *
 * A random 256-bit passphrase is generated once, encrypted ("wrapped") with an
 * AES-256-GCM key that lives in Android Keystore (StrongBox when the phone has it)
 * and cannot be exported, and stored in no-backup storage. Copying the app's files
 * off the phone gives an attacker the wrapped blob but never the key to unwrap it.
 */
@Singleton
class DatabaseKeyManager @Inject constructor(@ApplicationContext private val context: Context) {

    private val wrappedFile: File get() = File(context.noBackupFilesDir, WRAPPED_FILE)

    /** Returns a fresh copy each call; SQLCipher's factory zeroes the array after use. */
    @Synchronized
    fun passphrase(): ByteArray {
        val raw = if (wrappedFile.exists()) unwrap(wrappedFile.readBytes()) else createAndStore()
        return try {
            raw.toHex().toByteArray(Charsets.US_ASCII)
        } finally {
            raw.fill(0)
        }
    }

    /** Irreversibly destroys the key material (used by "Delete all data"). */
    @Synchronized
    fun destroy() {
        wrappedFile.delete()
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
    }

    private fun createAndStore(): ByteArray {
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, wrappingKey()) }
        val iv = cipher.iv
        val sealed = cipher.doFinal(raw)
        val blob = byteArrayOf(iv.size.toByte()) + iv + sealed
        // Write atomically so a crash mid-write cannot leave a corrupt key file.
        val tmp = File(wrappedFile.parentFile, "$WRAPPED_FILE.tmp")
        tmp.writeBytes(blob)
        check(tmp.renameTo(wrappedFile)) { "Could not store database key" }
        return raw
    }

    private fun unwrap(blob: ByteArray): ByteArray {
        val ivLen = blob[0].toInt()
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val sealed = blob.copyOfRange(1 + ivLen, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher.doFinal(sealed)
    }

    private fun wrappingKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        return try {
            generateKey(strongBox = true)
        } catch (e: StrongBoxUnavailableException) {
            generateKey(strongBox = false)
        } catch (e: ProviderException) {
            // Some devices report StrongBox but fail to generate in it.
            generateKey(strongBox = false)
        }
    }

    private fun generateKey(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "cardsense_db_kek"
        const val WRAPPED_FILE = "db_key.bin"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
    }
}
