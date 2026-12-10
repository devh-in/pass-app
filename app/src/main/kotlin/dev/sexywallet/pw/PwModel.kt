package dev.sexywallet.pw

import kotlinx.serialization.Serializable
import java.util.UUID

/** What a vault entry holds. Logins carry passkeys too. */
@Serializable
enum class PwKind { LOGIN, NOTE, CARD, IDENTITY, SSH, UPI, BANK, ID;
    /** Kinds that live on the wallet's card stack (they carry a [PwItem.wallet]). */
    val isWallet: Boolean get() = this == CARD || this == UPI || this == BANK || this == ID
}

@Serializable
data class PwField(val name: String, val value: String, val hidden: Boolean = false)

/** A WebAuthn credential we hold the private key for (PKCS#8, base64url). */
@Serializable
data class PwPasskey(
    val credentialId: String,          // base64url
    val rpId: String,
    val userHandle: String = "",       // base64url
    val userName: String = "",
    val userDisplayName: String = "",
    val privateKey: String,            // PKCS#8 DER, base64url
    val counter: Long = 0,
    val created: Long = System.currentTimeMillis(),
    val lastUsed: Long = 0,
)

/** Bitwarden's URI match detection. */
@Serializable
enum class UriMatch(val label: String, val hint: String) {
    DEFAULT("Default", "Use the vault's setting"),
    DOMAIN("Base domain", "accounts.google.com fills on mail.google.com"),
    HOST("Host", "Same host and port only"),
    STARTS_WITH("Starts with", "The page's address begins with this"),
    EXACT("Exact", "The page's address is exactly this"),
    REGEX("Regular expression", "Advanced: a pattern the address must match"),
    NEVER("Never", "Don't offer this login for it"),
}

@Serializable
data class PwHistory(val password: String, val changed: Long)

@Serializable
data class PwItem(
    val id: String = UUID.randomUUID().toString(),
    val kind: PwKind = PwKind.LOGIN,
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val uris: List<String> = emptyList(),
    val totp: String = "",
    val notes: String = "",
    val fields: List<PwField> = emptyList(),
    val passkeys: List<PwPasskey> = emptyList(),
    val favorite: Boolean = false,
    val folder: String = "",
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
    val lastUsed: Long = 0,
    val history: List<PwHistory> = emptyList(),
    /** Card: holder, number, expMonth, expYear, code, brand. Identity: name, email, phone, address… kept in [fields]. */
    val card: Map<String, String> = emptyMap(),
    /** When it went to the trash; 0 = live. Trashed items stay 30 days, then go for good. */
    val deletedAt: Long = 0,
    /** Ask for the master password again before showing secrets or filling it. */
    val reprompt: Boolean = false,
    /** How each of [uris] is matched against a site; missing = the vault's default. */
    val uriMatch: Map<String, UriMatch> = emptyMap(),
    /** When [password] last changed (0 = never edited since it was made). */
    val passwordChanged: Long = 0,
    /** A wallet entry (card, UPI, bank, ID) kept whole, so the card stack and bank plugins see exactly what they saved. */
    val wallet: dev.sexywallet.data.WalletItem? = null,
) {
    val trashed: Boolean get() = deletedAt > 0

    /** Hosts (or app packages) this login belongs to, normalised for matching. */
    val hosts: List<String> get() = uris.mapNotNull { hostOf(it) }.distinct()

    val subtitle: String get() = when (kind) {
        PwKind.LOGIN -> username.ifBlank { hosts.firstOrNull().orEmpty() }
        PwKind.CARD -> wallet?.let { w -> listOf(w["kind"], w["number"].takeLast(4).let { if (it.isEmpty()) "" else "•••• $it" }, w["bank"]).filter { it.isNotBlank() }.joinToString(" · ") }
            ?: card["number"]?.takeLast(4)?.let { "•••• $it" } ?: card["brand"].orEmpty()
        PwKind.UPI -> wallet?.let { w -> listOf(w["upi"], w["bank"]).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty()
        PwKind.BANK -> wallet?.let { w -> listOf(w["bank"], w["account"].takeLast(4).let { if (it.isEmpty()) "" else "•••• $it" }).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty()
        PwKind.ID -> wallet?.let { w -> listOf(w["docType"], w["number"].takeLast(4).let { if (it.isEmpty()) "" else "•••• $it" }).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty()
        PwKind.NOTE -> notes.lines().count { it.isNotBlank() }.let { if (it == 1) "Secure note · 1 line" else "Secure note · $it lines" }
        PwKind.IDENTITY -> fields.firstOrNull { it.name.equals("email", true) }?.value ?: username
        PwKind.SSH -> fields.firstOrNull { it.name == "Fingerprint" }?.value.orEmpty()
    }
}

/** The host of a URL ("https://www.github.com/x" → "github.com"), or the package of an androidapp:// URI. */
fun hostOf(uri: String): String? {
    val u = uri.trim()
    if (u.isEmpty()) return null
    if (u.startsWith("androidapp://")) return u.removePrefix("androidapp://").substringBefore('/').lowercase()
    val noScheme = u.substringAfter("://", u)
    val host = noScheme.substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':').lowercase()
    if (host.isBlank() || !host.contains('.')) return host.ifBlank { null }
    return host.removePrefix("www.").removePrefix("m.")
}

private val TWO_PART_TLDS = setOf("co.in", "co.uk", "com.au", "co.jp", "com.br", "co.nz", "org.in", "net.in", "gov.in", "ac.in", "org.uk", "com.sg")

/** The registrable domain ("accounts.google.com" → "google.com"), good enough for matching without a PSL. */
fun baseDomain(host: String): String {
    val parts = host.split('.')
    if (parts.size <= 2) return host
    val last2 = parts.takeLast(2).joinToString(".")
    return if (last2 in TWO_PART_TLDS) parts.takeLast(3).joinToString(".") else last2
}
