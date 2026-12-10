package dev.sexywallet.services.mail

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

class ImapException(message: String) : IOException(message)

/**
 * A small IMAP4rev1 client: just what reading mail needs. Mailboxes are opened read-only (EXAMINE) and
 * bodies are fetched with BODY.PEEK, so nothing is ever marked read, moved or deleted.
 */
class Imap private constructor(private var socket: Socket, private val host: String) : Closeable {
    private var input: InputStream = BufferedInputStream(socket.getInputStream())
    private var output: OutputStream = socket.getOutputStream()
    private var tag = 0
    private var capabilities: Set<String> = emptySet()

    /** One untagged response. Each literal in [text] is replaced by "{}"; their bytes are in [literals], in order. */
    class Response(val text: String, val literals: List<ByteArray>)

    class Folder(val exists: Int, val uidNext: Long, val uidValidity: Long)

    class Fetched(val uid: Long, val internalDate: Long, val raw: ByteArray)

    companion object {
        /** Connects, upgrades to TLS if asked, and logs in. */
        fun open(account: MailAccount, timeoutMs: Int = 20_000): Imap {
            val plain = Socket().apply {
                connect(InetSocketAddress(account.host, account.port), timeoutMs)
                soTimeout = timeoutMs
            }
            val imap = try {
                Imap(if (account.security == MailSecurity.SSL) tls(plain, account.host) else plain, account.host)
            } catch (t: Throwable) {
                runCatching { plain.close() }; throw t
            }
            try {
                imap.greeting()
                if (account.security == MailSecurity.STARTTLS) imap.startTls()
                imap.login(account.username, account.password)
                imap.capability()
            } catch (t: Throwable) {
                imap.close(); throw t
            }
            return imap
        }

        private fun tls(socket: Socket, host: String): SSLSocket {
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(socket, host, socket.port, true) as SSLSocket
            ssl.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
                ssl.close()
                throw SSLPeerUnverifiedException("The server's certificate isn't for $host")
            }
            return ssl
        }

        private val searchDate = SimpleDateFormat("d-MMM-yyyy", Locale.US)
        private val internalDate = SimpleDateFormat("d-MMM-yyyy HH:mm:ss Z", Locale.US)

        /** IMAP SEARCH date: day granularity, in the server's idea of dates. */
        fun dateArg(millis: Long): String = synchronized(searchDate) { searchDate.format(millis) }

        fun parseInternalDate(s: String): Long =
            runCatching { synchronized(internalDate) { internalDate.parse(s.trim())!!.time } }.getOrDefault(0L)

        /** A quoted string, or null when [s] can't be sent quoted (non-ASCII or line breaks). */
        fun quote(s: String): String? {
            if (s.any { it.code !in 0x20..0x7E }) return null
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        }
    }

    private fun greeting() {
        val line = readResponse().text
        when {
            line.startsWith("* OK", true) -> capabilities = parseCapabilities(line)
            line.startsWith("* PREAUTH", true) -> {}
            else -> throw ImapException("Not an IMAP server: ${line.take(80)}")
        }
    }

    private fun startTls() {
        if (capabilities.isEmpty()) capability()
        if ("STARTTLS" !in capabilities) throw ImapException("The server doesn't offer STARTTLS")
        command("STARTTLS")
        socket = tls(socket, host)
        input = BufferedInputStream(socket.getInputStream())
        output = socket.getOutputStream()
        capabilities = emptySet()
    }

    private fun capability() {
        capabilities = command("CAPABILITY").firstOrNull { it.text.startsWith("* CAPABILITY", true) }
            ?.let { parseCapabilities(it.text) }.orEmpty()
    }

    private fun parseCapabilities(line: String): Set<String> {
        val caps = Regex("""CAPABILITY ([^\]]+)""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1) ?: return emptySet()
        return caps.trim().split(' ').map { it.uppercase() }.toSet()
    }

    private fun login(user: String, password: String) {
        if (capabilities.isEmpty()) capability()
        val u = quote(user)
        val p = quote(password)
        if (u != null && p != null && "LOGINDISABLED" !in capabilities) {
            command("LOGIN $u $p", redact = true)
        } else {
            // SASL PLAIN carries any characters
            val token = Base64.getEncoder().encodeToString("\u0000$user\u0000$password".toByteArray(Charsets.UTF_8))
            command("AUTHENTICATE PLAIN", continuation = token)
        }
    }

    /** Opens the inbox read-only. */
    fun examine(): Folder {
        val lines = command("EXAMINE INBOX")
        var exists = 0
        var uidNext = 0L
        var uidValidity = 0L
        for (l in lines) {
            Regex("""^\* (\d+) EXISTS""", RegexOption.IGNORE_CASE).find(l.text)?.let { exists = it.groupValues[1].toInt() }
            Regex("""\[UIDNEXT (\d+)\]""", RegexOption.IGNORE_CASE).find(l.text)?.let { uidNext = it.groupValues[1].toLong() }
            Regex("""\[UIDVALIDITY (\d+)\]""", RegexOption.IGNORE_CASE).find(l.text)?.let { uidValidity = it.groupValues[1].toLong() }
        }
        return Folder(exists, uidNext, uidValidity)
    }

    /** UID SEARCH with raw IMAP criteria, e.g. `SINCE 1-Nov-2026 FROM "bank.com"`. */
    fun uidSearch(criteria: String): List<Long> =
        command("UID SEARCH $criteria")
            .filter { it.text.startsWith("* SEARCH", true) }
            .flatMap { it.text.substring(8).trim().split(' ').mapNotNull(String::toLongOrNull) }

    /** Messages by UID: the first [maxBytes] of each (enough for the text of almost any mail). */
    fun fetch(uids: List<Long>, maxBytes: Int = 256 * 1024): List<Fetched> {
        if (uids.isEmpty()) return emptyList()
        return command("UID FETCH ${uids.joinToString(",")} (UID INTERNALDATE BODY.PEEK[]<0.$maxBytes>)").mapNotNull { r ->
            if (!Regex("""^\* \d+ FETCH""", RegexOption.IGNORE_CASE).containsMatchIn(r.text)) return@mapNotNull null
            val uid = Regex("""\bUID (\d+)""", RegexOption.IGNORE_CASE).find(r.text)?.groupValues?.get(1)?.toLong()
                ?: return@mapNotNull null
            val date = Regex("""INTERNALDATE "([^"]+)"""", RegexOption.IGNORE_CASE).find(r.text)?.groupValues?.get(1)
            Fetched(uid, date?.let(::parseInternalDate) ?: 0L, r.literals.firstOrNull() ?: ByteArray(0))
        }
    }

    val canIdle get() = "IDLE" in capabilities

    /**
     * Holds the connection open until the server reports new mail (true) or [maxMs] passes (false).
     * The server pushes, so there's no polling delay.
     */
    @Synchronized
    fun idle(maxMs: Int): Boolean {
        val t = "A" + (++tag)
        output.write("$t IDLE\r\n".toByteArray()); output.flush()
        val first = readResponse()
        if (!first.text.startsWith("+")) throw ImapException("IDLE refused: ${first.text.take(60)}")
        val before = socket.soTimeout
        var newMail = false
        socket.soTimeout = maxMs
        try {
            while (!newMail) {
                val r = try { readResponse() } catch (e: java.net.SocketTimeoutException) { break }
                if (Regex("""^\* \d+ (EXISTS|RECENT)""", RegexOption.IGNORE_CASE).containsMatchIn(r.text)) newMail = true
                if (r.text.startsWith("* BYE", true)) throw ImapException("Server closed the connection")
            }
        } finally {
            socket.soTimeout = before
        }
        output.write("DONE\r\n".toByteArray()); output.flush()
        while (true) {
            val r = readResponse()
            if (r.text.startsWith("$t ")) break
        }
        return newMail
    }

    /** Lets the server report new mail; also keeps the connection alive. */
    fun noop() {
        command("NOOP")
    }

    /** Drops the connection without a goodbye; safe from any thread, and unblocks a pending read or IDLE. */
    fun abort() {
        runCatching { socket.close() }
    }

    override fun close() {
        runCatching {
            socket.soTimeout = 2000
            command("LOGOUT")
        }
        runCatching { socket.close() }
    }

    // ---------- protocol ----------

    /** Sends a command and returns its untagged responses. Throws [ImapException] unless it ends OK. */
    @Synchronized
    private fun command(cmd: String, continuation: String? = null, redact: Boolean = false): List<Response> {
        val t = "A" + (++tag)
        output.write("$t $cmd\r\n".toByteArray(Charsets.UTF_8))
        output.flush()
        val untagged = mutableListOf<Response>()
        while (true) {
            val r = readResponse()
            when {
                r.text.startsWith("$t ") -> {
                    val status = r.text.substring(t.length + 1)
                    if (status.startsWith("OK", true)) return untagged
                    val what = if (redact) cmd.substringBefore(' ') else cmd.take(40)
                    throw ImapException(status.substringAfter(' ').ifBlank { "$what failed" }.trim())
                }
                r.text.startsWith("+") -> {
                    output.write(((continuation ?: "") + "\r\n").toByteArray(Charsets.UTF_8))
                    output.flush()
                }
                r.text.startsWith("* BYE", true) && !cmd.startsWith("LOGOUT") ->
                    throw ImapException(r.text.substring(5).trim().ifBlank { "Server closed the connection" })
                else -> untagged += r
            }
        }
    }

    /** One server response, following literals ({n} then n bytes) until the line really ends. */
    private fun readResponse(): Response {
        val text = StringBuilder()
        val literals = mutableListOf<ByteArray>()
        while (true) {
            val line = readLine()
            val m = Regex("""\{(\d+)\+?\}$""").find(line)
            if (m == null) {
                text.append(line)
                return Response(text.toString(), literals)
            }
            text.append(line, 0, m.range.first).append("{}")
            val n = m.groupValues[1].toInt()
            val buf = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = input.read(buf, off, n - off)
                if (r < 0) throw ImapException("Connection closed")
                off += r
            }
            literals += buf
        }
    }

    private fun readLine(): String {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) throw ImapException("Connection closed")
            if (b == '\n'.code) break
            out.write(b)
        }
        val bytes = out.toByteArray()
        val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
        return String(bytes, 0, len, Charsets.UTF_8)
    }
}
