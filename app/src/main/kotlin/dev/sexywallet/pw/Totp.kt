package dev.sexywallet.pw

import android.net.Uri
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 6238 codes from a base32 secret or an otpauth:// URI (Steam guard included). */
data class Totp(val secret: ByteArray, val digits: Int = 6, val period: Int = 30, val algo: String = "HmacSHA1", val steam: Boolean = false) {

    fun code(now: Long = System.currentTimeMillis()): String {
        val counter = now / 1000 / period
        val msg = ByteArray(8) { i -> (counter ushr (56 - 8 * i)).toByte() }
        val h = Mac.getInstance(algo).apply { init(SecretKeySpec(secret, algo)) }.doFinal(msg)
        val o = h.last().toInt() and 0xf
        var bin = ((h[o].toInt() and 0x7f) shl 24) or ((h[o + 1].toInt() and 0xff) shl 16) or
            ((h[o + 2].toInt() and 0xff) shl 8) or (h[o + 3].toInt() and 0xff)
        if (steam) {
            val chars = "23456789BCDFGHJKMNPQRTVWXY"
            return buildString { repeat(5) { append(chars[bin % chars.length]); bin /= chars.length } }
        }
        var mod = 1; repeat(digits) { mod *= 10 }
        return (bin % mod).toString().padStart(digits, '0')
    }

    /** Seconds left in this window. */
    fun remaining(now: Long = System.currentTimeMillis()) = period - ((now / 1000) % period).toInt()

    companion object {
        fun parse(raw: String): Totp? = runCatching {
            val s = raw.trim()
            when {
                s.startsWith("otpauth://", true) -> {
                    val u = Uri.parse(s)
                    val algo = when (u.getQueryParameter("algorithm")?.uppercase()) { "SHA256" -> "HmacSHA256"; "SHA512" -> "HmacSHA512"; else -> "HmacSHA1" }
                    Totp(base32(u.getQueryParameter("secret")!!), u.getQueryParameter("digits")?.toIntOrNull() ?: 6,
                        u.getQueryParameter("period")?.toIntOrNull() ?: 30, algo)
                }
                s.startsWith("steam://", true) -> Totp(base32(s.substringAfter("://")), 5, steam = true)
                else -> Totp(base32(s))
            }
        }.getOrNull()?.takeIf { it.secret.isNotEmpty() }

        fun base32(s: String): ByteArray {
            val a = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
            val clean = s.uppercase().filter { it != ' ' && it != '=' && it != '-' }
            var buf = 0; var bits = 0
            val out = java.io.ByteArrayOutputStream()
            for (c in clean) {
                val v = a.indexOf(c); require(v >= 0) { "bad base32" }
                buf = (buf shl 5) or v; bits += 5
                if (bits >= 8) { out.write((buf shr (bits - 8)) and 0xff); bits -= 8 }
            }
            return out.toByteArray()
        }
    }
}
