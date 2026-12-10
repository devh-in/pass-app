package dev.sexywallet.pw

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * The master password, sealed by a Keystore key that only a strong biometric releases. A new fingerprint enrolment
 * invalidates the key, and the master password is needed again.
 */
object PwBiometric {
    private const val ALIAS = "pw_master_bio"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("pw_bio", Context.MODE_PRIVATE)
    private val ks get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun available(ctx: Context) = BiometricManager.from(ctx).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun enabled(ctx: Context) = prefs(ctx).contains("blob") && runCatching { ks.containsAlias(ALIAS) }.getOrDefault(false)

    fun disable(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        runCatching { ks.deleteEntry(ALIAS) }
    }

    private fun key(): SecretKey {
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                .build(),
        )
        return gen.generateKey()
    }

    /** Asks for a fingerprint, then seals [master] under the biometric key. */
    suspend fun enable(activity: FragmentActivity, master: CharArray): Boolean {
        runCatching { ks.deleteEntry(ALIAS) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val ok = prompt(activity, c, "Turn on fingerprint unlock", "Your master password is sealed by your fingerprint") ?: return false
        val ct = ok.doFinal(String(master).toByteArray())
        prefs(activity).edit().putString("iv", PwCrypto.b64(ok.iv)).putString("blob", PwCrypto.b64(ct)).apply()
        return true
    }

    /** The master password, or null if the person backed out. Throws [Invalidated] after a new enrolment. */
    suspend fun unseal(activity: FragmentActivity): CharArray? {
        val p = prefs(activity)
        val iv = PwCrypto.b64d(p.getString("iv", null) ?: return null)
        val blob = PwCrypto.b64d(p.getString("blob", null) ?: return null)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            c.init(Cipher.DECRYPT_MODE, ks.getKey(ALIAS, null) as SecretKey, GCMParameterSpec(128, iv))
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable(activity); throw Invalidated()
        }
        val ok = prompt(activity, c, "Unlock passwords", "Touch the sensor") ?: return null
        val bytes = ok.doFinal(blob)
        return String(bytes).toCharArray().also { bytes.fill(0) }
    }

    /** A decrypt cipher for the sealed master password, not yet authorised: a crypto object for the system sheet's prompt. */
    fun unsealCipher(ctx: Context): Cipher? = runCatching {
        val iv = PwCrypto.b64d(prefs(ctx).getString("iv", null) ?: return null)
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, ks.getKey(ALIAS, null) as SecretKey, GCMParameterSpec(128, iv)) }
    }.getOrNull()

    /** The master password from a cipher the system sheet's fingerprint prompt already authorised. */
    fun unsealWith(ctx: Context, cipher: Cipher): CharArray? = runCatching {
        val blob = PwCrypto.b64d(prefs(ctx).getString("blob", null) ?: return null)
        val bytes = cipher.doFinal(blob)
        String(bytes).toCharArray().also { bytes.fill(0) }
    }.getOrNull()

    class Invalidated : Exception("Fingerprints changed. Enter your master password")

    private suspend fun prompt(activity: FragmentActivity, cipher: Cipher, title: String, subtitle: String): Cipher? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val bp = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (cont.isActive) cont.resume(result.cryptoObject?.cipher)
                    }
                    override fun onAuthenticationError(code: Int, msg: CharSequence) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
                bp.authenticate(
                    BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(subtitle)
                        .setAllowedAuthenticators(BIOMETRIC_STRONG).setNegativeButtonText("Use master password").build(),
                    BiometricPrompt.CryptoObject(cipher),
                )
                cont.invokeOnCancellation { bp.cancelAuthentication() }
            }
        }
}
