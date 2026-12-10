package dev.sexywallet.services.idqr

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.util.zip.GZIPInputStream

/**
 * Aadhaar Secure QR (UIDAI): a base-10 integer wrapping a gzip stream. Inside, 0xFF-delimited ISO-8859-1
 * text fields, then the JPEG 2000 photo, optional SHA-256 hashes of email and mobile, and a 256-byte
 * RSA-SHA256 signature. The newer layout starts with a "V2" field and adds the mobile's last 4 digits.
 * The QR carries only the last 4 digits of the Aadhaar number.
 */
object AadhaarSecureQr : IdQrDecoder {
    override val format = "Aadhaar Secure QR"

    private const val SIGNATURE = 256
    private const val HASH = 32

    // a JPEG 2000 photo starts with either a raw codestream (SOC + SIZ) or a JP2 signature box
    private val J2K_CODESTREAM = byteArrayOf(0xFF.toByte(), 0x4F, 0xFF.toByte(), 0x51)
    private val JP2_BOX = byteArrayOf(0, 0, 0, 0x0C, 0x6A, 0x50, 0x20, 0x20)

    override fun accepts(text: String): Boolean {
        if (!QrText.isDigits(text) || text.length < 100) return false
        val raw = toBytes(text)
        return raw.size > 2 && raw[0] == 0x1F.toByte() && raw[1] == 0x8B.toByte()
    }

    override fun decode(text: String): IdQrResult {
        val data = GZIPInputStream(ByteArrayInputStream(toBytes(text))).use { it.readBytes() }

        val photoStart = indexOf(data, J2K_CODESTREAM).takeIf { it >= 0 } ?: indexOf(data, JP2_BOX)
        require(photoStart > 0) { "Aadhaar QR has no photo" }
        // text fields end at the last 0xFF delimiter before the photo
        val textEnd = photoStart - 1
        val values = String(data, 0, textEnd, Charsets.ISO_8859_1).split('ÿ')

        val v2 = values.firstOrNull() == "V2"
        val f = if (v2) values.drop(1) else values
        fun at(i: Int) = f.getOrNull(i).orEmpty().trim()

        val indicator = at(0).toIntOrNull() ?: 0
        val reference = at(1)
        val hashes = (if (indicator == 1 || indicator == 3) HASH else 0) + (if (indicator == 2 || indicator == 3) HASH else 0)
        val photoEnd = data.size - SIGNATURE - hashes
        require(photoEnd > photoStart) { "Aadhaar QR is truncated" }

        val fields = buildMap {
            put("docType", "Aadhaar")
            put("number", reference.take(4))
            put("name", at(2))
            put("dob", QrText.date(at(3)))
            put("gender", QrText.gender(at(4)))
            put(
                "address",
                QrText.address(
                    at(5), at(8), at(13), at(7), at(9), at(15), at(11), at(14), at(6), at(12), at(10),
                ),
            )
            if (v2 && at(16).isNotEmpty()) put("extra", "Mobile •• ${at(16)}")
        }.filterValues { it.isNotEmpty() }

        return IdQrResult(
            docType = "Aadhaar",
            fields = fields,
            photo = QrPhoto(data.copyOfRange(photoStart, photoEnd), QrPhoto.Type.JPEG2000),
            // UIDAI's signing certificate isn't bundled, so the signature isn't checked offline
            verified = null,
            format = if (v2) "$format (V2)" else format,
            partialNumber = true,
        )
    }

    private fun toBytes(digits: String): ByteArray {
        val bytes = BigInteger(digits).toByteArray()
        // BigInteger adds a leading 0x00 sign byte when the top bit is set
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
    }

    private fun indexOf(data: ByteArray, pattern: ByteArray): Int {
        outer@ for (i in 0..data.size - pattern.size) {
            for (j in pattern.indices) if (data[i + j] != pattern[j]) continue@outer
            return i
        }
        return -1
    }
}

/**
 * The old Aadhaar QR: plain XML, e.g. `<PrintLetterBarcodeData uid="..." name="..." gender="M" yob="1990" .../>`.
 * Carries the full number but no photo or signature.
 */
object AadhaarXmlQr : IdQrDecoder {
    override val format = "Aadhaar QR (XML)"

    override fun accepts(text: String) = text.contains("<PrintLetterBarcodeData", ignoreCase = true)

    override fun decode(text: String): IdQrResult {
        val a = Regex("""(\w+)\s*=\s*(?:"([^"]*)"|'([^']*)')""").findAll(text)
            .associate { m -> m.groupValues[1].lowercase() to unescape(m.groupValues[2].ifEmpty { m.groupValues[3] }) }
        fun at(k: String) = a[k].orEmpty().trim()

        val fields = buildMap {
            put("docType", "Aadhaar")
            put("number", at("uid").filter { it.isDigit() })
            put("name", at("name"))
            put("dob", if (at("dob").isNotEmpty()) QrText.date(at("dob")) else at("yob"))
            put("gender", QrText.gender(at("gender")))
            put(
                "address",
                QrText.address(
                    at("co"), at("house"), at("street"), at("lm"), at("loc"), at("vtc"), at("po"),
                    at("subdist"), at("dist"), at("state"), at("pc"),
                ),
            )
        }.filterValues { it.isNotEmpty() }

        return IdQrResult("Aadhaar", fields, photo = null, verified = null, format = format)
    }

    private fun unescape(s: String) = s
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
