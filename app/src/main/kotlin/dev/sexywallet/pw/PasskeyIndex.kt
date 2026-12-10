package dev.sexywallet.pw

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the sign-in sheet needs to list a passkey while the vault is locked. Nothing here can sign anything. */
@Serializable
data class PkRef(val item: String, val cred: String, val rpId: String, val user: String, val display: String, val lastUsed: Long = 0)

/**
 * Passkeys while locked: a list of [PkRef]s, sealed by a Keystore key that never leaves this phone (no fingerprint
 * needed to read it), so Credential Manager can show passkeys before the vault opens. Picking one asks for the
 * fingerprint inside the system sheet, with [PwBiometric]'s cipher as the crypto object, and that same cipher then
 * releases the master password ([pendingCiphers]).
 */
object PasskeyIndex {
    private const val ALIAS = "pw_passkey_index"
    private const val AAD = "sexywallet:pkindex:v1"
    private fun file(ctx: Context) = File(ctx.filesDir, "passkeys.idx")
    private val ks get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return gen.generateKey()
    }

    fun write(ctx: Context, items: List<PwItem>) = runCatching {
        val refs = items.flatMap { i ->
            i.passkeys.map { p -> PkRef(i.id, p.credentialId, p.rpId, p.userName.ifBlank { i.username }.ifBlank { i.title }, p.userDisplayName.ifBlank { i.title }, p.lastUsed) }
        }
        if (refs.isEmpty()) { file(ctx).delete(); return@runCatching }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()); updateAAD(AAD.toByteArray()) }
        val ct = c.doFinal(PwJson.encodeToString(ListSerializer(PkRef.serializer()), refs).toByteArray())
        val f = file(ctx); val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(c.iv + ct)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    fun read(ctx: Context): List<PkRef> = runCatching {
        val b = file(ctx).takeIf { it.exists() }?.readBytes() ?: return emptyList()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, ks.getKey(ALIAS, null) as SecretKey, GCMParameterSpec(128, b, 0, 12)); updateAAD(AAD.toByteArray())
        }
        PwJson.decodeFromString(ListSerializer(PkRef.serializer()), String(c.doFinal(b, 12, b.size - 12)))
    }.getOrDefault(emptyList())

    fun clear(ctx: Context) {
        file(ctx).delete()
        runCatching { ks.deleteEntry(ALIAS) }
        pendingCiphers.clear()
    }

    fun matching(refs: List<PkRef>, rpId: String, allow: List<String>) = refs.filter { r ->
        r.rpId == rpId && (allow.isEmpty() || allow.any { a -> runCatching { PwCrypto.b64ud(a).contentEquals(PwCrypto.b64ud(r.cred)) }.getOrDefault(false) })
    }

    /**
     * Ciphers handed to the system sheet as crypto objects, by token. Once the fingerprint passes there, the Keystore
     * lets that exact cipher run once; the provider activity (same process) takes it to unseal the master password.
     */
    val pendingCiphers = ConcurrentHashMap<String, Cipher>()
}
