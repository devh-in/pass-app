package dev.sexywallet.data

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Items live in one file. By default it is plain JSON. With "Encrypt storage" on, it is
 * AES-256-GCM with a key in the Android Keystore. Loading understands both formats.
 */
class Vault(context: Context) {
    private val file = File(context.filesDir, "vault.bin")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    private val box = KeystoreBox(ALIAS, LOCAL_MAGIC)

    fun load(): List<WalletItem> {
        if (!file.exists()) return emptyList()
        val bytes = file.readBytes()
        if (bytes.isEmpty()) return emptyList()
        if (bytes[0] == '['.code.toByte()) return json.decodeFromString(bytes.decodeToString())
        // Keystore-encrypted: optional "SWE1" header, then 12-byte IV and ciphertext
        val plain = try {
            box.open(bytes)
        } catch (e: java.security.GeneralSecurityException) {
            // the key that sealed this file is gone; keep the file aside instead of failing forever
            file.renameTo(File(file.parentFile, "vault.unreadable"))
            box.deleteKey()
            throw IllegalStateException("Saved items were encrypted with a key this phone no longer has")
        }
        return json.decodeFromString(plain.decodeToString())
    }

    /** Gone once its items are in the encrypted vault. */
    fun delete() { file.delete(); File(file.parentFile, "vault.tmp").delete() }

    fun save(items: List<WalletItem>, encrypt: Boolean) {
        val text = json.encodeToString(items).encodeToByteArray()
        val out = if (encrypt) box.seal(text) else text
        val tmp = File(file.parentFile, "vault.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(file)) {
            file.delete(); tmp.renameTo(file)
        }
    }

    // ---------- Portable backups: plain JSON, or password protected ----------

    fun exportBackup(items: List<WalletItem>, password: String): ByteArray {
        val text = json.encodeToString(items).encodeToByteArray()
        if (password.isEmpty()) return text
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(IV_LEN).also(rnd::nextBytes)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, derive(password.toCharArray(), salt), GCMParameterSpec(128, iv))
        return BACKUP_MAGIC + salt + iv + cipher.doFinal(text)
    }

    fun isProtectedBackup(data: ByteArray) = data.startsWith(BACKUP_MAGIC)

    fun importBackup(data: ByteArray, password: String): List<WalletItem> {
        if (!isProtectedBackup(data)) {
            return runCatching { json.decodeFromString<List<WalletItem>>(data.decodeToString()) }
                .getOrElse { throw IllegalArgumentException("Not a backup from this app") }
        }
        var o = BACKUP_MAGIC.size
        val salt = data.copyOfRange(o, o + 16); o += 16
        val iv = data.copyOfRange(o, o + IV_LEN); o += IV_LEN
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, derive(password.toCharArray(), salt), GCMParameterSpec(128, iv))
        val plain = runCatching { cipher.doFinal(data, o, data.size - o) }
            .getOrElse { throw IllegalArgumentException("Wrong password") }
        return json.decodeFromString(plain.decodeToString())
    }

    private fun derive(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, 150_000, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    private fun ByteArray.startsWith(p: ByteArray) = size >= p.size && copyOfRange(0, p.size).contentEquals(p)

    private companion object {
        const val ALIAS = "sexywallet_vault_key"
        const val AES_GCM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
        val BACKUP_MAGIC = "SWB1".encodeToByteArray()
        val LOCAL_MAGIC = "SWE1".encodeToByteArray()
    }
}
