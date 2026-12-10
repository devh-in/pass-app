package dev.sexywallet.services.mail

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Base64

/** A mail reduced to what services read: who sent it, the subject, when, and its text. */
data class MailMessage(
    val uid: Long,
    val from: String,
    val subject: String,
    val date: Long,
    val text: String,
) {
    /** Everything searchable in one string. */
    val all: String get() = "$from\n$subject\n$text"
}

/**
 * Just enough MIME to get the readable text out of a message: headers with encoded words, nested multiparts,
 * base64 and quoted-printable, any charset, and HTML turned into plain text when there's no plain part.
 */
object Mime {
    private val L1 = Charsets.ISO_8859_1

    private class Part(val headers: Map<String, String>, val body: String)

    fun parse(raw: ByteArray, uid: Long = 0, date: Long = 0): MailMessage {
        val top = split(String(raw, L1))
        return MailMessage(
            uid = uid,
            from = header(top, "from"),
            subject = header(top, "subject"),
            date = date.takeIf { it > 0 } ?: parseDate(top.headers["date"]),
            text = text(top),
        )
    }

    private fun header(p: Part, name: String) = decodeWords(utf8(p.headers[name].orEmpty())).trim()

    /** Headers may carry raw UTF-8 even though they should not; keep it readable when they do. */
    private fun utf8(latin1: String): String {
        val bytes = latin1.toByteArray(L1)
        val decoded = String(bytes, Charsets.UTF_8)
        return if ('�' in decoded) latin1 else decoded
    }

    /** Splits headers from body. [s] holds the raw bytes one char per byte. */
    private fun split(s: String): Part {
        val crlf = s.indexOf("\r\n\r\n")
        val lf = s.indexOf("\n\n")
        val (end, skip) = when {
            crlf >= 0 && (lf < 0 || crlf <= lf) -> crlf to 4
            lf >= 0 -> lf to 2
            else -> s.length to 0
        }
        val headers = LinkedHashMap<String, String>()
        var name: String? = null
        val value = StringBuilder()
        fun flush() {
            name?.let { headers.putIfAbsent(it, value.toString().trim()) }
            name = null; value.clear()
        }
        for (line in s.substring(0, end).split('\n').map { it.trimEnd('\r') }) {
            if (line.isEmpty()) continue
            if ((line[0] == ' ' || line[0] == '\t') && name != null) {
                value.append(' ').append(line.trim())
            } else {
                flush()
                val colon = line.indexOf(':')
                if (colon > 0) { name = line.substring(0, colon).trim().lowercase(); value.append(line.substring(colon + 1)) }
            }
        }
        flush()
        return Part(headers, if (end + skip <= s.length) s.substring(end + skip) else "")
    }

    private class ContentType(val type: String, val params: Map<String, String>)

    private fun contentType(p: Part): ContentType {
        val raw = p.headers["content-type"] ?: return ContentType("text/plain", emptyMap())
        val type = raw.substringBefore(';').trim().lowercase().ifEmpty { "text/plain" }
        val params = Regex("""([\w*-]+)\s*=\s*(?:"((?:[^"\\]|\\.)*)"|([^;\s]+))""").findAll(raw.substringAfter(';', ""))
            .associate { m -> m.groupValues[1].lowercase() to (m.groupValues[2].ifEmpty { m.groupValues[3] }) }
        return ContentType(type, params)
    }

    /** The message's readable text: the first plain-text part, or the first HTML part as text. */
    private fun text(root: Part): String {
        var plain: String? = null
        var html: String? = null
        fun walk(p: Part, depth: Int) {
            if (depth > 8) return
            val ct = contentType(p)
            val attachment = p.headers["content-disposition"].orEmpty().trim().startsWith("attachment", true)
            when {
                ct.type.startsWith("multipart/") -> {
                    val boundary = ct.params["boundary"] ?: return
                    parts(p.body, boundary).forEach { walk(split(it), depth + 1) }
                }
                ct.type == "message/rfc822" -> walk(split(p.body), depth + 1)
                attachment -> {}
                ct.type == "text/plain" && plain == null -> plain = decodeBody(p, ct)
                ct.type == "text/html" && html == null -> html = decodeBody(p, ct)
            }
        }
        walk(root, 0)
        return plain?.takeIf { it.isNotBlank() }?.trim() ?: html?.let(::htmlToText).orEmpty()
    }

    private fun parts(body: String, boundary: String): List<String> {
        val delim = "--$boundary"
        val out = mutableListOf<String>()
        var i = if (body.startsWith(delim)) 0 else body.indexOf("\n$delim").let { if (it < 0) -1 else it + 1 }
        while (i >= 0) {
            val after = i + delim.length
            if (body.startsWith("--", after)) break
            val lineEnd = body.indexOf('\n', after)
            if (lineEnd < 0) break
            val next = body.indexOf("\n$delim", lineEnd)
            val end = if (next < 0) body.length else next
            out += body.substring(lineEnd + 1, end).removeSuffix("\r")
            i = if (next < 0) -1 else next + 1
        }
        return out
    }

    private fun decodeBody(p: Part, ct: ContentType): String {
        val bytes = when (p.headers["content-transfer-encoding"]?.trim()?.lowercase()) {
            "base64" -> base64(p.body)
            "quoted-printable" -> quotedPrintable(p.body, header = false)
            else -> p.body.toByteArray(L1)
        }
        return String(bytes, charset(ct.params["charset"]))
    }

    private fun charset(name: String?): Charset =
        runCatching { Charset.forName(name!!.trim()) }.getOrDefault(Charsets.UTF_8)

    private fun base64(s: String): ByteArray {
        val clean = s.filter { it.isLetterOrDigit() || it == '+' || it == '/' }
        // padding is optional to the decoder; a cut-off body (fetches are capped) may leave one stray char
        val usable = if (clean.length % 4 == 1) clean.dropLast(1) else clean
        return runCatching { Base64.getDecoder().decode(usable) }.getOrDefault(ByteArray(0))
    }

    private fun quotedPrintable(s: String, header: Boolean): ByteArray {
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '=' && s.startsWith("\r\n", i + 1) -> i += 3
                c == '=' && i + 1 < s.length && s[i + 1] == '\n' -> i += 2
                c == '=' && i + 2 < s.length && s[i + 1].isHex() && s[i + 2].isHex() -> {
                    out.write(s.substring(i + 1, i + 3).toInt(16)); i += 3
                }
                c == '_' && header -> { out.write(' '.code); i++ }
                else -> { out.write(c.code and 0xFF); i++ }
            }
        }
        return out.toByteArray()
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'A'..'F' || this in 'a'..'f'

    /** RFC 2047 encoded words, e.g. `=?UTF-8?B?...?=`. Whitespace between adjacent encoded words is dropped. */
    fun decodeWords(s: String): String {
        val word = Regex("""=\?([^?]+)\?([BbQq])\?([^?]*)\?=""")
        return word.replace(s.replace(Regex("""(\?=)\s+(=\?)"""), "$1$2")) { m ->
            val cs = charset(m.groupValues[1].substringBefore('*'))
            val data = m.groupValues[3]
            val bytes = if (m.groupValues[2].equals("B", true)) base64(data) else quotedPrintable(data, header = true)
            String(bytes, cs)
        }
    }

    /** Readable text from mail HTML: no styles or scripts, block elements become line breaks. */
    fun htmlToText(html: String): String {
        var s = html
            .replace(Regex("""(?is)<(style|script|head)\b.*?</\1>"""), " ")
            .replace(Regex("""(?is)<!--.*?-->"""), " ")
            .replace(Regex("""(?i)<br\s*/?>"""), "\n")
            .replace(Regex("""(?i)</(p|div|tr|li|h[1-6]|table|blockquote)>"""), "\n")
            .replace(Regex("""(?i)</t[dh]>"""), " ")
            .replace(Regex("""(?s)<[^>]+>"""), "")
        s = decodeEntities(s)
        return s.lines().map { it.replace(Regex("""[ \t ]+"""), " ").trim() }
            .joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim()
    }

    private val named = mapOf("nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "#39" to "'", "rsquo" to "’", "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "ndash" to "–", "mdash" to "—",
        "rupee" to "₹", "copy" to "©", "zwnj" to "", "zwj" to "")

    private fun decodeEntities(s: String) = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
            e.startsWith("#") -> named[e] ?: e.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) }
            else -> named[e.lowercase()]
        } ?: m.value
    }

    private fun parseDate(s: String?): Long {
        if (s == null) return 0
        val clean = s.substringBefore('(').trim()
        for (f in listOf("EEE, d MMM yyyy HH:mm:ss Z", "d MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm Z")) {
            runCatching { return java.text.SimpleDateFormat(f, java.util.Locale.US).parse(clean)!!.time }
        }
        return 0
    }
}
