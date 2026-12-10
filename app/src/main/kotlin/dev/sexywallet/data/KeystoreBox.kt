package dev.sexywallet.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.InvalidKeyException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM with a key that never leaves the Android Keystore. Sealed bytes are [magic], a 12-byte IV,
 * then the ciphertext. [open] also accepts data without the magic (files written before it existed).
 */
class KeystoreBox(private val alias: String, private val magic: ByteArray) {

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun deleteKey() {
        runCatching { KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(alias) }
    }

    fun isSealed(data: ByteArray) = data.size >= magic.size && data.copyOfRange(0, magic.size).contentEquals(magic)

    /** A key Android has invalidated is replaced with a fresh one. */
    fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM)
        try {
            cipher.init(Cipher.ENCRYPT_MODE, key())
        } catch (e: InvalidKeyException) {
            dev.sexywallet.services.DebugLog.line("keystore key $alias unusable (${e.javaClass.simpleName}), making a new one")
            deleteKey()
            cipher.init(Cipher.ENCRYPT_MODE, key())
        }
        return magic + cipher.iv + cipher.doFinal(plain)
    }

    /** Throws [java.security.GeneralSecurityException] when the key that sealed [data] is gone. */
    fun open(data: ByteArray): ByteArray {
        val off = if (isSealed(data)) magic.size else 0
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, off, IV_LEN))
        return cipher.doFinal(data, off + IV_LEN, data.size - off - IV_LEN)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val AES_GCM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
    }
}
