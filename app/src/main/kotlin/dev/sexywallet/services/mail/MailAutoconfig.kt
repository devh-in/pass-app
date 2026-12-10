package dev.sexywallet.services.mail

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** IMAP server settings for an address. */
data class MailServer(val host: String, val port: Int, val security: MailSecurity, val username: String)

/**
 * Finds IMAP settings from an email address, the way desktop mail clients do: the domain's own autoconfig
 * file (mailcow, Stalwart, Mail-in-a-Box and most hosts publish one), then Thunderbird's provider database,
 * then common host names that answer IMAPS on 993.
 */
object MailAutoconfig {
    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()

    suspend fun discover(email: String): MailServer? = withContext(Dispatchers.IO) {
        val domain = email.substringAfter('@', "").trim().lowercase()
        if (domain.isEmpty() || '.' !in domain) return@withContext null
        val q = URLEncoder.encode(email, "UTF-8")
        val urls = listOf(
            "https://autoconfig.$domain/mail/config-v1.1.xml?emailaddress=$q",
            "https://$domain/.well-known/autoconfig/mail/config-v1.1.xml?emailaddress=$q",
            "https://autoconfig.thunderbird.net/v1.1/$domain",
        )
        for (u in urls) fetch(u)?.let { xml -> fromXml(xml, email)?.let { return@withContext it } }
        probe(listOf("imap.$domain", "mail.$domain", domain), email)
    }

    private fun fetch(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.string() else null }
    }.getOrNull()

    /** Reads the first IMAP server from a Thunderbird-style autoconfig file. */
    fun fromXml(xml: String, email: String): MailServer? {
        val block = Regex("""(?s)<incomingServer\s+type="imap">(.*?)</incomingServer>""").find(xml)?.groupValues?.get(1) ?: return null
        fun tag(name: String) = Regex("""<$name>\s*([^<]*?)\s*</$name>""").find(block)?.groupValues?.get(1)
        val host = tag("hostname") ?: return null
        val security = when (tag("socketType")?.uppercase()) {
            "SSL" -> MailSecurity.SSL
            "STARTTLS" -> MailSecurity.STARTTLS
            "PLAIN" -> MailSecurity.NONE
            else -> MailSecurity.SSL
        }
        val port = tag("port")?.toIntOrNull() ?: security.defaultPort
        val user = (tag("username") ?: "%EMAILADDRESS%")
            .replace("%EMAILADDRESS%", email)
            .replace("%EMAILLOCALPART%", email.substringBefore('@'))
            .replace("%EMAILDOMAIN%", email.substringAfter('@'))
        return MailServer(host.replace("%EMAILDOMAIN%", email.substringAfter('@')), port, security, user)
    }

    /** The first host that completes a TLS handshake on 993. */
    private suspend fun probe(hosts: List<String>, email: String): MailServer? = coroutineScope {
        hosts.map { h -> async { h.takeIf { answersImaps(it) } } }.awaitAll().firstNotNullOfOrNull { it }
            ?.let { MailServer(it, 993, MailSecurity.SSL, email) }
    }

    private fun answersImaps(host: String): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, 993), 4000)
            s.soTimeout = 4000
            (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(s, host, 993, false).use { ssl ->
                (ssl as SSLSocket).startHandshake()
                ssl.getInputStream().bufferedReader().readLine()?.startsWith("* OK") == true
            }
        }
    }.getOrDefault(false)
}
