package dev.sexywallet.services.mail

import android.content.Context
import dev.sexywallet.data.KeystoreBox
import dev.sexywallet.data.WalletItem
import dev.sexywallet.services.DebugLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class MailSecurity(val label: String, val defaultPort: Int) {
    SSL("SSL/TLS", 993),
    STARTTLS("STARTTLS", 143),
    NONE("None", 143),
}

/** An IMAP mailbox the app may read: for OTPs during sign-ins, and later for statements and transactions. */
@Serializable
data class MailAccount(
    val id: String = UUID.randomUUID().toString(),
    val email: String,
    val host: String,
    val port: Int = 993,
    val security: MailSecurity = MailSecurity.SSL,
    val username: String = email,
    val password: String,
)

/** Items name the mailbox they use in this field. */
const val MAILBOX_FIELD = "mailbox"

/** What a card reads from its mailbox. Each has its own senders, stored comma-separated in [field]. */
enum class MailPurpose(val field: String, val label: String) {
    OTP("mailFromOtp", "OTPs from"),
    TRANSACTIONS("mailFromTxn", "Transactions from"),
    STATEMENTS("mailFromStatement", "Statements from"),
}

/** A card's mail setup: its mailbox and the senders it trusts for each purpose. */
class MailLink(val mailbox: MailAccount?, private val senders: Map<MailPurpose, List<String>>) {
    fun senders(p: MailPurpose) = senders[p].orEmpty()

    companion object {
        val NONE = MailLink(null, emptyMap())
        fun parseSenders(s: String) = s.split(',', ' ', ';', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    }
}

fun WalletItem.mailbox(): MailAccount? = this[MAILBOX_FIELD].takeIf { it.isNotEmpty() }?.let(Mailboxes::get)

fun WalletItem.mailLink() = MailLink(mailbox(), MailPurpose.entries.associateWith { MailLink.parseSenders(this[it.field]) })

/** The bare address out of a From header: `Bank <alerts@bank.com>` gives `alerts@bank.com`. */
fun MailMessage.address(): String =
    (Regex("""<([^>]+)>""").find(from)?.groupValues?.get(1) ?: from).trim().lowercase()

/** True when the sender is one of [senders]: a full address, or a domain (subdomains count). */
fun MailMessage.isFrom(senders: List<String>): Boolean {
    val addr = address()
    val domain = addr.substringAfter('@')
    return senders.any { s -> if (s.indexOf('@') > 0) addr == s else domain == s.removePrefix("@") || domain.endsWith("." + s.removePrefix("@")) }
}

/**
 * The configured mailboxes. Passwords are in here, so the file is always sealed with a Keystore key,
 * whether or not storage encryption is on for the wallet.
 */
object Mailboxes {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val box = KeystoreBox("sexywallet_mail_key", "SWM1".encodeToByteArray())
    private lateinit var file: File
    private val _all = MutableStateFlow<List<MailAccount>>(emptyList())
    val all: StateFlow<List<MailAccount>> = _all.asStateFlow()

    @Synchronized
    fun init(ctx: Context) {
        if (::file.isInitialized) return
        file = File(ctx.applicationContext.filesDir, "mail.bin")
        _all.value = runCatching {
            if (file.exists()) json.decodeFromString<List<MailAccount>>(box.open(file.readBytes()).decodeToString()) else emptyList()
        }.getOrElse {
            DebugLog.line("mailboxes unreadable: ${it.message}")
            file.renameTo(File(file.parentFile, "mail.unreadable"))
            emptyList()
        }
    }

    fun get(id: String) = _all.value.firstOrNull { it.id == id }

    @Synchronized
    fun save(account: MailAccount) {
        val list = _all.value
        persist(if (list.any { it.id == account.id }) list.map { if (it.id == account.id) account else it } else list + account)
    }

    @Synchronized
    fun delete(id: String) = persist(_all.value.filterNot { it.id == id })

    private fun persist(list: List<MailAccount>) {
        val tmp = File(file.parentFile, "mail.tmp")
        tmp.writeBytes(box.seal(json.encodeToString(list).encodeToByteArray()))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        _all.value = list
    }
}
