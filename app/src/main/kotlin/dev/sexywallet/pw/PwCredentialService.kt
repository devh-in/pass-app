package dev.sexywallet.pw

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.CreateCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.provider.AuthenticationAction
import androidx.credentials.provider.BeginCreateCredentialRequest
import androidx.credentials.provider.BeginCreateCredentialResponse
import androidx.credentials.provider.BeginCreatePasswordCredentialRequest
import androidx.credentials.provider.BeginCreatePublicKeyCredentialRequest
import androidx.credentials.provider.BeginGetCredentialRequest
import androidx.credentials.provider.BeginGetCredentialResponse
import androidx.credentials.provider.BeginGetPasswordOption
import androidx.credentials.provider.BeginGetPublicKeyCredentialOption
import androidx.credentials.provider.CallingAppInfo
import androidx.credentials.provider.CreateEntry
import androidx.credentials.provider.CredentialEntry
import androidx.credentials.provider.CredentialProviderService
import androidx.credentials.provider.PasswordCredentialEntry
import androidx.credentials.provider.ProviderClearCredentialStateRequest
import androidx.credentials.provider.PublicKeyCredentialEntry
import androidx.credentials.provider.BiometricPromptData
import androidx.biometric.BiometricPrompt
import android.graphics.drawable.Icon
import dev.sexywallet.R
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Credential Manager side: passkeys (create and sign in) and saved passwords for apps that ask through
 * Credential Manager. Selecting an entry opens [PwProviderActivity], which does the work after an unlock.
 */
class PwCredentialService : CredentialProviderService() {

    override fun onBeginCreateCredentialRequest(
        request: BeginCreateCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginCreateCredentialResponse, CreateCredentialException>,
    ) {
        PwSession.init(this)
        if (PwSession.state.value == PwState.NONE) {
            callback.onError(CreateCredentialUnknownException("Set up Passwords in ${dev.sexywallet.Extras.APP_NAME} first")); return
        }
        val action = when (request) {
            is BeginCreatePublicKeyCredentialRequest -> PwProviderActivity.CREATE_PASSKEY
            is BeginCreatePasswordCredentialRequest -> PwProviderActivity.CREATE_PASSWORD
            else -> { callback.onError(CreateCredentialUnknownException("Unsupported")); return }
        }
        val pi = pending(this, Intent(this, PwProviderActivity::class.java).setAction(action))
        callback.onResult(BeginCreateCredentialResponse.Builder()
            .addCreateEntry(CreateEntry.Builder(dev.sexywallet.Extras.APP_NAME, pi).setDescription("Saved in your encrypted vault").build())
            .build())
    }

    override fun onBeginGetCredentialRequest(
        request: BeginGetCredentialRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<BeginGetCredentialResponse, GetCredentialException>,
    ) {
        PwSession.init(this)
        when (PwSession.state.value) {
            PwState.NONE -> callback.onResult(BeginGetCredentialResponse())
            PwState.LOCKED -> {
                val pi = pending(this, Intent(this, PwProviderActivity::class.java).setAction(PwProviderActivity.UNLOCK_ENTRIES))
                val b = BeginGetCredentialResponse.Builder()
                val quick = if (PwSession.quickPasskeys) lockedEntries(this, request) else emptyList()
                b.setCredentialEntries(quick)
                // the passkeys already show (one fingerprint each); unlocking is only needed for anything else, like app passwords
                val wantsMore = request.beginGetCredentialOptions.any { it !is BeginGetPublicKeyCredentialOption }
                if (quick.isEmpty() || wantsMore) b.addAuthenticationAction(AuthenticationAction("Unlock ${dev.sexywallet.Extras.APP_NAME}", pi))
                callback.onResult(b.build())
            }
            PwState.UNLOCKED -> callback.onResult(entries(this, request))
        }
    }

    override fun onClearCredentialStateRequest(
        request: ProviderClearCredentialStateRequest, cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<Void?, ClearCredentialException>,
    ) = callback.onResult(null)

    companion object {
        private val codes = AtomicInteger(1000)

        fun pending(ctx: Context, intent: Intent): PendingIntent =
            PendingIntent.getActivity(ctx, codes.incrementAndGet(), intent, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /**
         * Passkeys while locked, from [PasskeyIndex]. With fingerprint unlock on, each carries the sealed master
         * password's cipher as its crypto object, so the fingerprint in the system sheet is what opens the vault.
         */
        fun lockedEntries(ctx: Context, request: BeginGetCredentialRequest): List<CredentialEntry> {
            PasskeyIndex.pendingCiphers.clear()
            val refs = PasskeyIndex.read(ctx).ifEmpty { return emptyList() }
            val bio = PwBiometric.enabled(ctx)
            val out = ArrayList<CredentialEntry>()
            for (opt in request.beginGetCredentialOptions.filterIsInstance<BeginGetPublicKeyCredentialOption>()) {
                val req = runCatching { Passkeys.parseGet(opt.requestJson) }.getOrNull() ?: continue
                for (r in PasskeyIndex.matching(refs, req.rpId, req.allow).sortedByDescending { it.lastUsed }.take(6)) {
                    val token = java.util.UUID.randomUUID().toString()
                    val i = Intent(ctx, PwProviderActivity::class.java).setAction(PwProviderActivity.GET_PASSKEY)
                        .putExtra("item", r.item).putExtra("cred", r.cred).putExtra("token", token)
                    val e = PublicKeyCredentialEntry.Builder(ctx, r.user, pending(ctx, i), opt).setDisplayName(r.display)
                        .setIcon(Icon.createWithResource(ctx, R.drawable.ic_pw_key))
                    if (r.lastUsed > 0) e.setLastUsedTime(java.time.Instant.ofEpochMilli(r.lastUsed))
                    if (bio) PwBiometric.unsealCipher(ctx)?.let { c ->
                        PasskeyIndex.pendingCiphers[token] = c
                        e.setBiometricPromptData(BiometricPromptData(BiometricPrompt.CryptoObject(c), androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG))
                    }
                    out += e.build()
                }
            }
            return out
        }

        /** Entries for an unlocked vault: matching passkeys and, for apps, matching passwords. */
        fun entries(ctx: Context, request: BeginGetCredentialRequest): BeginGetCredentialResponse {
            val items = PwSession.items.value
            val out = ArrayList<CredentialEntry>()
            val app = request.callingAppInfo
            for (opt in request.beginGetCredentialOptions) when (opt) {
                is BeginGetPublicKeyCredentialOption -> {
                    val req = runCatching { Passkeys.parseGet(opt.requestJson) }.getOrNull() ?: continue
                    for ((item, pk) in Passkeys.matching(items, req.rpId, req.allow)) {
                        val i = Intent(ctx, PwProviderActivity::class.java).setAction(PwProviderActivity.GET_PASSKEY)
                            .putExtra("item", item.id).putExtra("cred", pk.credentialId)
                        out += PublicKeyCredentialEntry.Builder(ctx, pk.userName.ifBlank { item.username }.ifBlank { item.title }, pending(ctx, i), opt)
                            .setDisplayName(pk.userDisplayName.ifBlank { item.title })
                            .setIcon(Icon.createWithResource(ctx, R.drawable.ic_pw_key))
                            // one touch in the system sheet stands in for our own confirm
                            .apply { if (PwSession.quickPasskeys && PwBiometric.enabled(ctx)) setBiometricPromptData(BiometricPromptData()) }
                            .apply { if (pk.lastUsed > 0) setLastUsedTime(java.time.Instant.ofEpochMilli(pk.lastUsed)) }
                            .build()
                    }
                }
                is BeginGetPasswordOption -> {
                    val pkg = app?.packageName ?: continue
                    for (item in PwSearch.forTarget(items, null, pkg).filter { it.password.isNotEmpty() }) {
                        val i = Intent(ctx, PwProviderActivity::class.java).setAction(PwProviderActivity.GET_PASSWORD).putExtra("item", item.id)
                        out += PasswordCredentialEntry.Builder(ctx, item.username.ifBlank { item.title }, pending(ctx, i), opt)
                            .setDisplayName(item.title).build()
                    }
                }
                else -> {}
            }
            return BeginGetCredentialResponse.Builder().setCredentialEntries(out).build()
        }

        /** Who's asking: a browser's web origin (trusted only for the browsers Google vets), or an app's key hash. */
        fun origin(ctx: Context, app: CallingAppInfo): String? {
            val allow = ctx.assets.open("privileged_browsers.json").bufferedReader().readText()
            val web = runCatching { app.getOrigin(allow) }.getOrNull()
            if (web != null) return web.removeSuffix("/")
            val cert = app.signingInfo.apkContentsSigners.firstOrNull()?.toByteArray() ?: return null
            return "android:apk-key-hash:" + PwCrypto.b64u(PwCrypto.sha256(cert))
        }

        /** The rpId must be the origin's host or a parent of it (apps are allowed through; we can't fetch asset links offline). */
        fun rpAllowed(origin: String, rpId: String): Boolean {
            if (origin.startsWith("android:")) return true
            val host = origin.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
            return host == rpId || host.endsWith(".$rpId")
        }
    }
}
