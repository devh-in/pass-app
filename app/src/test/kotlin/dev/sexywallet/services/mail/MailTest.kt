package dev.sexywallet.services.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class MailTest {

    private val multipart = """
        From: =?UTF-8?B?VUlEQUk=?= <noreply@uidai.gov.in>
        Subject: =?utf-8?Q?OTP_for_Aadhaar_=E2=80=93_login?=
        Date: Sun, 22 Nov 2026 10:15:00 +0530
        MIME-Version: 1.0
        Content-Type: multipart/alternative;
         boundary="b1"

        --b1
        Content-Type: text/html; charset=utf-8
        Content-Transfer-Encoding: quoted-printable

        <html><head><style>p{color:red}</style></head><body><p>Dear resident,</p><p>123456 is your OTP =
        for Aadhaar&nbsp;login.</p></body></html>
        --b1
        Content-Type: application/pdf
        Content-Disposition: attachment; filename="x.pdf"
        Content-Transfer-Encoding: base64

        JVBERi0xLjQK
        --b1--
    """.trimIndent().replace("\n", "\r\n")

    @Test
    fun parsesHeadersAndHtmlFallback() {
        val m = Mime.parse(multipart.toByteArray(Charsets.ISO_8859_1))
        assertEquals("UIDAI <noreply@uidai.gov.in>", m.from)
        assertEquals("OTP for Aadhaar – login", m.subject)
        assertTrue(m.date > 0)
        assertEquals("Dear resident,\n123456 is your OTP for Aadhaar login.", m.text)
    }

    @Test
    fun prefersPlainAndDecodesBase64Charset() {
        val body = java.util.Base64.getMimeEncoder().encodeToString("₹5,000 debited from A/c XX1234".toByteArray())
        val raw = """
            From: alerts@bank.example
            Subject: Debit alert
            Content-Type: multipart/mixed; boundary=outer

            --outer
            Content-Type: multipart/alternative; boundary="inner"

            --inner
            Content-Type: text/plain; charset="UTF-8"
            Content-Transfer-Encoding: base64

            $body
            --inner
            Content-Type: text/html

            <b>ignored</b>
            --inner--
            --outer--
        """.trimIndent()
        val m = Mime.parse(raw.toByteArray(Charsets.UTF_8))
        assertEquals("₹5,000 debited from A/c XX1234", m.text)
    }

    @Test
    fun matchesSenders() {
        val m = MailMessage(1, "HDFC Bank InstaAlerts <alerts@hdfcbank.bank.in>", "", 0, "")
        assertEquals("alerts@hdfcbank.bank.in", m.address())
        assertTrue(m.isFrom(listOf("alerts@hdfcbank.bank.in")))
        assertTrue(m.isFrom(listOf("bank.in")))
        assertTrue(m.isFrom(listOf("@hdfcbank.bank.in")))
        assertTrue(!m.isFrom(listOf("hdfcbank.net", "news@hdfcbank.bank.in")))
        assertEquals(listOf("a@x.com", "y.org"), MailLink.parseSenders(" A@x.com,  y.org ,"))
    }

    @Test
    fun autoconfigXml() {
        val xml = """<clientConfig><emailProvider id="x"><incomingServer type="pop3"><hostname>pop.x</hostname></incomingServer>
            <incomingServer type="imap"><hostname>mail.example.org</hostname><port>143</port><socketType>STARTTLS</socketType>
            <username>%EMAILLOCALPART%</username></incomingServer></emailProvider></clientConfig>"""
        val s = MailAutoconfig.fromXml(xml, "me@example.org")!!
        assertEquals(MailServer("mail.example.org", 143, MailSecurity.STARTTLS, "me"), s)
    }

    /** A scripted server: checks the client's commands and answers with literals the way Dovecot does. */
    @Test
    fun talksImap() {
        val message = multipart.toByteArray(Charsets.ISO_8859_1)
        val server = ServerSocket(0)
        val seen = mutableListOf<String>()
        val t = thread {
            server.accept().use { s ->
                val r = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val w = s.getOutputStream()
                fun send(x: String) { w.write(x.toByteArray(Charsets.ISO_8859_1)); w.flush() }
                send("* OK [CAPABILITY IMAP4rev1 AUTH=PLAIN] ready\r\n")
                while (true) {
                    val line = r.readLine() ?: break
                    seen += line
                    val (tag, cmd) = line.split(' ', limit = 2)
                    when {
                        cmd.startsWith("LOGIN") -> send("$tag OK Logged in\r\n")
                        cmd == "CAPABILITY" -> send("* CAPABILITY IMAP4rev1 IDLE\r\n$tag OK done\r\n")
                        cmd == "IDLE" -> {
                            send("+ idling\r\n")
                            Thread.sleep(100)
                            send("* 3 EXISTS\r\n")
                            seen += r.readLine()
                            send("$tag OK idle done\r\n")
                        }
                        cmd.startsWith("EXAMINE") -> send(
                            "* 2 EXISTS\r\n* OK [UIDVALIDITY 77] ok\r\n* OK [UIDNEXT 43] ok\r\n$tag OK [READ-ONLY] done\r\n",
                        )
                        cmd.startsWith("UID SEARCH") -> send("* SEARCH 41 42\r\n$tag OK done\r\n")
                        cmd.startsWith("UID FETCH") -> {
                            send("* 2 FETCH (UID 42 INTERNALDATE \"22-Nov-2026 10:15:02 +0530\" BODY[]<0> {${message.size}}\r\n")
                            w.write(message)
                            send(")\r\n$tag OK done\r\n")
                        }
                        cmd.startsWith("LOGOUT") -> { send("* BYE bye\r\n$tag OK done\r\n"); break }
                        else -> send("$tag BAD unknown\r\n")
                    }
                }
            }
        }
        val acc = MailAccount(email = "me@x", host = "127.0.0.1", port = server.localPort, security = MailSecurity.NONE,
            password = "p\"w")
        val imap = Imap.open(acc)
        val f = imap.examine()
        assertEquals(43L, f.uidNext)
        assertEquals(2, f.exists)
        assertEquals(listOf(41L, 42L), imap.uidSearch("SINCE ${Imap.dateArg(0)}"))
        assertTrue(imap.canIdle)
        assertTrue(imap.idle(5000))
        val got = imap.fetch(listOf(42))
        imap.close()
        t.join(2000)
        server.close()

        assertEquals(1, got.size)
        assertEquals(42L, got[0].uid)
        assertTrue(got[0].internalDate > 0)
        assertTrue(Mime.parse(got[0].raw).text.contains("123456"))
        assertEquals("A1 LOGIN \"me@x\" \"p\\\"w\"", seen[0])
        assertTrue(seen.any { it.contains("BODY.PEEK[]") })
        assertTrue("A3 EXAMINE INBOX" in seen)
        assertTrue("DONE" in seen)
    }
}
