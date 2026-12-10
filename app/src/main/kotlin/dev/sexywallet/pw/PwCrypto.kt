package dev.sexywallet.pw

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Argon2id parameters, stored with the vault so they can be raised later without breaking old files. */
@kotlinx.serialization.Serializable
data class Kdf(
    val alg: String = "argon2id",
    val m: Int = 48 * 1024,   // KiB
    val t: Int = 3,
    val p: Int = 2,
    val salt: String,         // base64
)

object PwCrypto {
    private val rng = SecureRandom()

    fun random(n: Int) = ByteArray(n).also { rng.nextBytes(it) }

    fun argon2id(password: CharArray, salt: ByteArray, m: Int, t: Int, p: Int, len: Int = 32): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt).withMemoryAsKB(m).withIterations(t).withParallelism(p)
            .build()
        val gen = Argon2BytesGenerator().apply { init(params) }
        val out = ByteArray(len)
        val pw = String(password).toByteArray(Charsets.UTF_8)
        try { gen.generateBytes(pw, out) } finally { pw.fill(0) }
        return out
    }

    fun deriveKey(password: CharArray, kdf: Kdf): ByteArray =
        argon2id(password, b64d(kdf.salt), kdf.m, kdf.t, kdf.p)

    /** AES-256-GCM: returns iv(12) ‖ ciphertext+tag. */
    fun seal(key: ByteArray, plain: ByteArray, aad: String): ByteArray {
        val iv = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad.toByteArray())
        return iv + c.doFinal(plain)
    }

    fun open(key: ByteArray, blob: ByteArray, aad: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, blob, 0, 12))
        c.updateAAD(aad.toByteArray())
        return c.doFinal(blob, 12, blob.size - 12)
    }

    /** Compress, then seal: 0x01 ‖ deflate-raw(plain). [unpack] also reads bare JSON from before compression. */
    fun pack(plain: ByteArray): ByteArray {
        val d = java.util.zip.Deflater(9, true)
        try {
            d.setInput(plain); d.finish()
            val out = java.io.ByteArrayOutputStream(plain.size / 2 + 16)
            out.write(1)
            val buf = ByteArray(8192)
            while (!d.finished()) { val n = d.deflate(buf); out.write(buf, 0, n) }
            return out.toByteArray()
        } finally { d.end() }
    }

    fun unpack(b: ByteArray): ByteArray {
        if (b.isEmpty() || b[0] != 1.toByte()) return b
        val inf = java.util.zip.Inflater(true)
        try {
            inf.setInput(b, 1, b.size - 1)
            val out = java.io.ByteArrayOutputStream(b.size * 3)
            val buf = ByteArray(8192)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally { inf.end() }
    }

    /** JSON → compressed → AES-GCM. */
    fun sealJson(key: ByteArray, json: String, aad: String): ByteArray = seal(key, pack(json.toByteArray()), aad)

    fun openJson(key: ByteArray, blob: ByteArray, aad: String): String = String(unpack(open(key, blob, aad)))

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    fun sha256(b: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(b)

    fun b64(b: ByteArray): String = java.util.Base64.getEncoder().encodeToString(b)
    fun b64d(s: String): ByteArray = java.util.Base64.getDecoder().decode(s)
    fun b64u(b: ByteArray): String = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    fun b64ud(s: String): ByteArray = java.util.Base64.getUrlDecoder().decode(s.trimEnd('=').replace('+', '-').replace('/', '_'))
}
