package dev.sexywallet.services.idqr

/**
 * QR codes printed on Indian ID documents. Each format is a plugin ([IdQrDecoder]); [IdQr.decode]
 * picks the one that recognises the scanned text. Plain JVM code, no Android types, so it is unit-testable.
 */
object IdQr {
    val decoders: List<IdQrDecoder> = listOf(AadhaarXmlQr, AadhaarSecureQr, PanSecureQr)

    fun decode(scanned: String): IdQrResult {
        val text = scanned.trim()
        val decoder = decoders.firstOrNull { runCatching { it.accepts(text) }.getOrDefault(false) }
            ?: throw IllegalArgumentException("Not an Aadhaar or PAN QR code")
        return decoder.decode(text)
    }
}

interface IdQrDecoder {
    /** Shown to the user, e.g. "Aadhaar Secure QR". */
    val format: String

    /** Cheap check: does this text look like this decoder's format. */
    fun accepts(text: String): Boolean

    fun decode(text: String): IdQrResult
}

/** A photo as stored in the QR. Converting it to something displayable is the app's job. */
class QrPhoto(val bytes: ByteArray, val type: Type) {
    enum class Type { WEBP, JPEG2000 }
}

class IdQrResult(
    /** Wallet document type: "Aadhaar" or "PAN". */
    val docType: String,
    /** Values keyed by the wallet's ID field keys (number, name, dob, gender, address, ...). */
    val fields: Map<String, String>,
    val photo: QrPhoto?,
    /** true or false when the issuer's signature was checked; null when it can't be checked offline. */
    val verified: Boolean?,
    val format: String,
    /** True when the QR carries only part of the document number (Aadhaar Secure QR: last 4 digits). */
    val partialNumber: Boolean = false,
)

/** Shared helpers for the decoders. */
internal object QrText {
    fun isDigits(s: String) = s.isNotEmpty() && s.all { it in '0'..'9' }

    fun gender(code: String): String = when (code.trim().uppercase()) {
        "M", "MALE" -> "Male"
        "F", "FEMALE" -> "Female"
        "T", "TRANSGENDER" -> "Transgender"
        else -> code.trim()
    }

    /** "19-08-2004", "19/08/2004" or "2004-08-19" to the wallet's DD/MM/YYYY. */
    fun date(raw: String): String {
        val s = raw.trim()
        Regex("""^(\d{2})[-/.](\d{2})[-/.](\d{4})$""").find(s)?.destructured?.let { (d, m, y) -> return "$d/$m/$y" }
        Regex("""^(\d{4})[-/.](\d{2})[-/.](\d{2})$""").find(s)?.destructured?.let { (y, m, d) -> return "$d/$m/$y" }
        return s
    }

    fun address(vararg parts: String): String =
        parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
}
