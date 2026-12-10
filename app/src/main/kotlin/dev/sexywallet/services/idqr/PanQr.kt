package dev.sexywallet.services.idqr

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import java.util.zip.Inflater

/**
 * PAN / e-PAN "Enhanced 2.0 Secure QR" (Protean). Ported from OPANqr (MIT, github.com/serv0id/OPANqr):
 * the digits are 4-digit groups of 13-bit values, bit-packed into a structure of blocks; one blob holds
 * the zlib-compressed PII, another a WebP photo with a mangled header. Signed with ECDSA P-384.
 */
object PanSecureQr : IdQrDecoder {
    override val format = "PAN Secure QR"

    private const val BLOB = 5
    private const val BLOB_PII = 0x0302
    private const val BLOB_IMAGE = 0x0102

    private val VERSIONS_KEY_1 = setOf(0x1E, 0x20)
    private val VERSIONS_KEY_2 = setOf(0x1F, 0x21)
    private val VERSIONS = VERSIONS_KEY_1 + VERSIONS_KEY_2 + setOf(0x9990, 0x998F, 0x998E, 0x998D)

    private const val KEY_1 = "AwEAA0VDQ1UAAAABAAwxLjMuMTMyLjAuMzQAYwRhBI1vbBVnA1KE/T1UpdQYzG6LLot++cuCP5DdEdeKtedw5G8RKAhU0KbNXVUwym8CSw" +
        "UyzdAPC98DAgvkJGOZA/x+cnJOWhVvYTqJvy+IlcOgjSe9kqs0O7zEBy26UmvlIw=="
    private const val KEY_2 = "AwEAA0VDQ1UAAAABAAwxLjMuMTMyLjAuMzQAYwRhBJ+fsFQNaIohp5JnCmGArWA5i25WAKHqFYnOEpRYsVmxK/O2W7iIy2T9x3vkZHaZm6" +
        "61w93VNc/99coCSzL92c1x9y5zxQPJCUztH2kT/EwGphLgvKKe2tK/rKMjNDMpSA=="

    override fun accepts(text: String): Boolean {
        if (!QrText.isDigits(text) || text.length % 4 != 0 || text.length < 400) return false
        return runCatching { Outer.parse(unpack(text)).version in VERSIONS }.getOrDefault(false)
    }

    override fun decode(text: String): IdQrResult {
        val outer = Outer.parse(unpack(text))
        require(outer.version in VERSIONS && outer.reserved3 <= 6) { "This PAN QR could not be validated" }

        var pii: Map<String, String> = emptyMap()
        var photo: QrPhoto? = null
        for (block in outer.blocks) {
            if (block.controlType != BLOB || block.data.size < 2) continue
            val id = ((block.data[0].toInt() and 0xFF) shl 8) or (block.data[1].toInt() and 0xFF)
            val body = block.data.copyOfRange(2, block.data.size)
            when (id) {
                BLOB_PII -> pii = parsePii(inflate(body))
                BLOB_IMAGE -> photo = QrPhoto(fixWebpHeader(body), QrPhoto.Type.WEBP)
            }
        }
        require(pii.isNotEmpty()) { "PAN QR has no details" }

        val key = when (outer.version) {
            in VERSIONS_KEY_1 -> KEY_1
            in VERSIONS_KEY_2 -> KEY_2
            else -> null
        }
        val verified = key?.let { runCatching { verify(it, outer.message, outer.signature) }.getOrDefault(false) }

        val fields = buildMap {
            put("docType", "PAN")
            put("number", pii["PAN"].orEmpty())
            put("name", pii["Name"].orEmpty())
            put("fatherName", pii["FName"].orEmpty())
            put("dob", QrText.date(pii["DOB"].orEmpty()))
        }.filterValues { it.isNotEmpty() }

        return IdQrResult("PAN", fields, photo, verified, format)
    }

    // ---------- unpacking: 4-digit groups, each a 13-bit value, packed least significant bit first ----------

    internal fun unpack(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        var acc = 0
        var bits = 0
        for (i in text.indices step 4) {
            var v = text.substring(i, i + 4).toInt()
            var n = 13
            if (bits > 0 && bits + n >= 8) {
                out.write((acc or (v shl bits)) and 0xFF)
                v = v shr (8 - bits)
                n -= 8 - bits
                acc = 0
                bits = 0
            }
            while (n >= 8) {
                out.write(v and 0xFF)
                v = v shr 8
                n -= 8
            }
            if (n > 0) {
                acc = ((v shl bits) or acc) and 0xFF
                bits += n
            }
        }
        return out.toByteArray()
    }

    // ---------- outer structure ----------

    private class Block(val controlType: Int, val data: ByteArray)

    private class Outer(
        val version: Int,
        val reserved3: Int,
        val blocks: List<Block>,
        val message: ByteArray,
        val signature: ByteArray,
    ) {
        companion object {
            fun parse(b: ByteArray): Outer {
                val r = Reader(b)
                r.u8() // code type
                r.u8() // reserved
                val version = r.u32()
                r.u8()
                val reserved3 = r.u16()
                val blocks = ArrayList<Block>()
                repeat(2) { repeat(r.u8()) { blocks += r.block() } }
                val messageEnd = r.pos
                require(r.u8() == 0x01) { "Unexpected PAN QR layout" }
                r.u8() // signature scheme
                r.skip(2)
                val sigLength = r.u16()
                return Outer(version, reserved3, blocks, b.copyOfRange(0, messageEnd), r.bytes(sigLength))
            }
        }
    }

    private class Reader(private val b: ByteArray) {
        var pos = 0
        fun u8() = b[pos++].toInt() and 0xFF
        fun u16() = (u8() shl 8) or u8()
        fun u32() = (u16() shl 16) or u16()
        fun skip(n: Int) { pos += n }
        fun bytes(n: Int): ByteArray {
            require(pos + n <= b.size) { "PAN QR is truncated" }
            return b.copyOfRange(pos, pos + n).also { pos += n }
        }

        /**
         * A block: one metadata byte read with its bits reversed (3-bit control type, a flag for a 2-byte
         * length, a 4-bit character set), then the length and the data.
         */
        fun block(): Block {
            val m = u8()
            fun bit(i: Int) = (m shr i) and 1
            val control = (bit(0) shl 2) or (bit(1) shl 1) or bit(2)
            val longLength = bit(3) == 1
            val length = if (longLength) u16() else u8()
            return Block(control, bytes(length))
        }
    }

    // ---------- blobs ----------

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
            out.write(buf, 0, n)
        }
        inflater.end()
        return out.toByteArray()
    }

    /** PII text values are stored as 0x08 0x02 <length> <bytes>, in the order PAN, name, father's name, DOB. */
    private fun parsePii(data: ByteArray): Map<String, String> {
        val values = ArrayList<String>()
        var i = 0
        while (i + 2 < data.size) {
            if (data[i] == 0x08.toByte() && data[i + 1] == 0x02.toByte()) {
                val len = data[i + 2].toInt() and 0xFF
                val start = i + 3
                if (start + len <= data.size) {
                    values += String(data, start, len, Charsets.UTF_8)
                    i = start + len
                    continue
                }
            }
            i++
        }
        return listOf("PAN", "Name", "FName", "DOB").zip(values).toMap()
    }

    /** The photo's RIFF/WEBP/VP8 header is overwritten; restore it, keeping the stored length. */
    private fun fixWebpHeader(img: ByteArray): ByteArray {
        val out = ByteArray(img.size)
        System.arraycopy("RIFF".toByteArray(), 0, out, 0, 4)
        System.arraycopy(img, 2, out, 4, 4)
        System.arraycopy("WEBP".toByteArray(), 0, out, 8, 4)
        System.arraycopy("VP8 ".toByteArray(), 0, out, 12, 4)
        System.arraycopy(img, 16, out, 16, img.size - 16)
        return out
    }

    // ---------- signature ----------

    /**
     * Key blob: 03 01, 2 bytes, "ECC", 5 bytes, curve OID (length-prefixed), key (length-prefixed) whose
     * last 97 bytes are the uncompressed P-384 point. The signature is raw r||s.
     */
    private fun verify(keyB64: String, message: ByteArray, signature: ByteArray): Boolean {
        val r = Reader(Base64.getDecoder().decode(keyB64))
        r.skip(2 + 2 + 3 + 5)
        r.skip(r.u16())
        val key = r.bytes(r.u16())
        val point = key.copyOfRange(key.size - 97, key.size)
        require(point[0] == 0x04.toByte()) { "Unsupported key" }
        val x = BigInteger(1, point.copyOfRange(1, 49))
        val y = BigInteger(1, point.copyOfRange(49, 97))

        val params = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp384r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
        val pub = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params))
        return Signature.getInstance("SHA384withECDSA").run {
            initVerify(pub)
            update(message)
            verify(rawToDer(signature))
        }
    }

    private fun rawToDer(raw: ByteArray): ByteArray {
        val half = raw.size / 2
        fun int(bytes: ByteArray): ByteArray {
            var b = bytes.dropWhile { it == 0.toByte() }.toByteArray()
            if (b.isEmpty()) b = byteArrayOf(0)
            if (b[0] < 0) b = byteArrayOf(0) + b
            return byteArrayOf(0x02, b.size.toByte()) + b
        }
        val body = int(raw.copyOfRange(0, half)) + int(raw.copyOfRange(half, raw.size))
        val len = if (body.size < 128) byteArrayOf(body.size.toByte()) else byteArrayOf(0x81.toByte(), body.size.toByte())
        return byteArrayOf(0x30) + len + body
    }
}
