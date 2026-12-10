package dev.sexywallet.nfc

import android.nfc.tech.IsoDep
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EmvCard(
    val pan: String,
    /** MMYY digits, the format the editor keeps. */
    val expiry: String,
    val holder: String,
    val label: String,
) {
    val kind: String
        get() = when {
            label.contains("debit", true) -> "Debit"
            label.contains("credit", true) -> "Credit"
            label.contains("prepaid", true) -> "Prepaid"
            else -> ""
        }
}

/**
 * Reads the public data a contactless EMV card hands to any terminal: PAN, expiry and
 * sometimes the cardholder name. CVV and PIN never leave the chip, so they can't be read.
 */
object EmvReader {
    private val KNOWN_AIDS = listOf(
        "A0000000031010", // Visa
        "A0000000041010", // Mastercard
        "A0000005241010", // RuPay
        "A0000000043060", // Maestro
        "A00000002501",   // Amex
        "A0000001523010", // Discover / Diners
        "A0000000651010", // JCB
        "A0000000032010", // Visa Electron
    )

    fun read(iso: IsoDep): EmvCard {
        iso.connect()
        iso.timeout = 5000
        try {
            val aids = selectPpse(iso).ifEmpty { KNOWN_AIDS.map(::hex) }
            var lastError: Exception? = null
            for (aid in aids) {
                try {
                    readApplication(iso, aid)?.let { return it }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IllegalStateException("No card number found on this card")
        } finally {
            runCatching { iso.close() }
        }
    }

    private fun selectPpse(iso: IsoDep): List<ByteArray> {
        val resp = transceive(iso, apduSelect("2PAY.SYS.DDF01".toByteArray())) ?: return emptyList()
        return Tlv.findAll(resp, 0x4F).map { it.value }
    }

    private fun readApplication(iso: IsoDep, aid: ByteArray): EmvCard? {
        val fci = transceive(iso, apduSelect(aid)) ?: return null
        val label = Tlv.find(fci, 0x50)?.value?.decodeToString()?.trim().orEmpty()
        val pdol = Tlv.find(fci, 0x9F38)?.value

        val found = Found()
        val gpo = transceive(iso, apduGpo(pdolData(pdol)))
        val afl: ByteArray? = when {
            gpo == null -> null
            gpo.isNotEmpty() && gpo[0] == 0x80.toByte() -> Tlv.parse(gpo).firstOrNull()?.value?.let {
                if (it.size > 2) it.copyOfRange(2, it.size) else null
            }
            else -> {
                found.scan(gpo)
                Tlv.find(gpo, 0x94)?.value
            }
        }

        if (afl != null && afl.size % 4 == 0) {
            for (i in afl.indices step 4) {
                val sfi = (afl[i].toInt() and 0xFF) shr 3
                val first = afl[i + 1].toInt() and 0xFF
                val last = afl[i + 2].toInt() and 0xFF
                for (rec in first..last) {
                    transceive(iso, apduReadRecord(sfi, rec))?.let(found::scan)
                }
            }
        }
        if (found.pan.isEmpty()) {
            // Some cards answer GPO oddly; walk the usual record files.
            loop@ for (sfi in 1..4) for (rec in 1..6) {
                val r = transceive(iso, apduReadRecord(sfi, rec)) ?: continue
                found.scan(r)
                if (found.pan.isNotEmpty() && found.expiry.isNotEmpty()) break@loop
            }
        }
        if (found.pan.isEmpty()) return null
        return EmvCard(found.pan, found.expiry, found.holder, found.label.ifEmpty { label })
    }

    private class Found {
        var pan = ""; var expiry = ""; var holder = ""; var label = ""

        fun scan(data: ByteArray) {
            for (t in Tlv.flatten(Tlv.parse(data))) when (t.tag) {
                0x5A -> if (pan.isEmpty()) pan = t.value.toHex().trimEnd('F', 'f')
                0x5F24 -> if (expiry.isEmpty() && t.value.size >= 2) {
                    val yymm = t.value.toHex().take(4) // YYMMDD
                    expiry = yymm.substring(2, 4) + yymm.substring(0, 2)
                }
                0x57, 0x9F6B -> {
                    val s = t.value.toHex()
                    val d = s.indexOfFirst { it == 'D' || it == 'd' }
                    if (d > 0) {
                        if (pan.isEmpty()) pan = s.substring(0, d)
                        if (expiry.isEmpty() && s.length >= d + 5) {
                            val yymm = s.substring(d + 1, d + 5)
                            expiry = yymm.substring(2, 4) + yymm.substring(0, 2)
                        }
                    }
                }
                0x5F20 -> if (holder.isEmpty()) {
                    val n = t.value.decodeToString().trim().trim('/').replace('/', ' ').trim()
                    if (n.isNotEmpty() && n.any(Char::isLetter)) holder = n
                }
                0x50 -> if (label.isEmpty()) label = t.value.decodeToString().trim()
            }
        }
    }

    // ---------------- APDUs ----------------

    private fun apduSelect(aid: ByteArray) = byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid + 0x00

    private fun apduGpo(pdolData: ByteArray): ByteArray {
        val cmd = byteArrayOf(0x83.toByte(), pdolData.size.toByte()) + pdolData
        return byteArrayOf(0x80.toByte(), 0xA8.toByte(), 0x00, 0x00, cmd.size.toByte()) + cmd + 0x00
    }

    private fun apduReadRecord(sfi: Int, rec: Int) =
        byteArrayOf(0x00, 0xB2.toByte(), rec.toByte(), ((sfi shl 3) or 4).toByte(), 0x00)

    /** Fill the card's requested terminal data with plausible values for a zero-amount read. */
    private fun pdolData(pdol: ByteArray?): ByteArray {
        if (pdol == null) return ByteArray(0)
        val out = ArrayList<Byte>()
        var i = 0
        while (i < pdol.size) {
            var tag = pdol[i].toInt() and 0xFF
            i++
            if (tag and 0x1F == 0x1F) {
                do { tag = (tag shl 8) or (pdol[i].toInt() and 0xFF); i++ } while (pdol[i - 1].toInt() and 0x80 != 0)
            }
            val len = pdol[i].toInt() and 0xFF
            i++
            val v = when (tag) {
                0x9F66 -> hex("36004000")                 // terminal transaction qualifiers
                0x9F1A, 0x5F2A -> hex("0356")              // India, INR
                0x9A -> hex(SimpleDateFormat("yyMMdd", Locale.US).format(Date()))
                0x9F37 -> ByteArray(len).also { SecureRandom().nextBytes(it) }
                0x9F35 -> byteArrayOf(0x22)
                0x9F33 -> hex("E0F8C8")
                0x9F40 -> hex("6000F0A001")
                0x9F02 -> hex("000000000100")
                else -> ByteArray(len)
            }
            val fixed = ByteArray(len)
            System.arraycopy(v, 0, fixed, 0, minOf(len, v.size))
            fixed.forEach(out::add)
        }
        return out.toByteArray()
    }

    /** Sends an APDU, follows 61xx / 6Cxx, and returns the body only on 9000. */
    private fun transceive(iso: IsoDep, apdu: ByteArray): ByteArray? {
        var resp = iso.transceive(apdu)
        if (resp.size < 2) return null
        var sw1 = resp[resp.size - 2].toInt() and 0xFF
        var sw2 = resp[resp.size - 1].toInt() and 0xFF
        if (sw1 == 0x6C) {
            val retry = apdu.copyOf(); retry[retry.size - 1] = sw2.toByte()
            resp = iso.transceive(retry)
            sw1 = resp[resp.size - 2].toInt() and 0xFF; sw2 = resp[resp.size - 1].toInt() and 0xFF
        }
        var body = resp.copyOfRange(0, resp.size - 2)
        while (sw1 == 0x61) {
            val more = iso.transceive(byteArrayOf(0x00, 0xC0.toByte(), 0x00, 0x00, sw2.toByte()))
            body += more.copyOfRange(0, more.size - 2)
            sw1 = more[more.size - 2].toInt() and 0xFF; sw2 = more[more.size - 1].toInt() and 0xFF
        }
        return if (sw1 == 0x90 && sw2 == 0x00) body else null
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun ByteArray.toHex() = joinToString("") { "%02X".format(it) }
}

/** Minimal BER-TLV parser, enough for EMV responses. */
object Tlv {
    class Node(val tag: Int, val value: ByteArray, val constructed: Boolean, val children: List<Node>)

    fun parse(data: ByteArray): List<Node> {
        val out = ArrayList<Node>()
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            if (b0 == 0x00 || b0 == 0xFF) { i++; continue }
            var tag = b0
            i++
            if (b0 and 0x1F == 0x1F) {
                while (i < data.size) {
                    val b = data[i].toInt() and 0xFF
                    tag = (tag shl 8) or b; i++
                    if (b and 0x80 == 0) break
                }
            }
            if (i >= data.size) break
            var len = data[i].toInt() and 0xFF
            i++
            if (len and 0x80 != 0) {
                val n = len and 0x7F
                len = 0
                repeat(n) { if (i < data.size) { len = (len shl 8) or (data[i].toInt() and 0xFF); i++ } }
            }
            if (len < 0 || i + len > data.size) break
            val value = data.copyOfRange(i, i + len)
            i += len
            val constructed = (b0 and 0x20) != 0
            out += Node(tag, value, constructed, if (constructed) runCatching { parse(value) }.getOrDefault(emptyList()) else emptyList())
        }
        return out
    }

    fun flatten(nodes: List<Node>): List<Node> = nodes.flatMap { listOf(it) + flatten(it.children) }
    fun find(data: ByteArray, tag: Int) = flatten(parse(data)).firstOrNull { it.tag == tag }
    fun findAll(data: ByteArray, tag: Int) = flatten(parse(data)).filter { it.tag == tag }
}
