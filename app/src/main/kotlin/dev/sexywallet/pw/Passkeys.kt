package dev.sexywallet.pw

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec

/**
 * A software WebAuthn authenticator: ES256 keys that live (encrypted) in the vault, so they back up and will sync
 * like passwords do. Attestation is "none"; flags say user-verified and backup-eligible/backed-up.
 */
object Passkeys {
    /** AAGUID shown to relying parties ("SexyWallet"), random but fixed. */
    private val AAGUID = byteArrayOf(0x5e, 0x77, 0x31, 0x1e, 0x7a, 0x11, 0x4e, 0x70, 0x8a.toByte(), 0x55, 0x3c, 0x0d, 0xe1.toByte(), 0x5e, 0x77, 0x01)

    data class CreateReq(val rpId: String, val rpName: String, val userId: String, val userName: String, val displayName: String,
                         val challenge: String, val exclude: List<String>, val es256: Boolean)
    data class GetReq(val rpId: String, val challenge: String, val allow: List<String>)

    fun parseCreate(json: String): CreateReq {
        val o = options(json)
        val rp = o["rp"]!!.jsonObject; val user = o["user"]!!.jsonObject
        return CreateReq(
            rpId = rp.str("id"), rpName = rp.str("name").ifBlank { rp.str("id") },
            userId = user.str("id"), userName = user.str("name"), displayName = user.str("displayName"),
            challenge = o.str("challenge"),
            exclude = o["excludeCredentials"]?.jsonArray?.map { it.jsonObject.str("id") }.orEmpty(),
            es256 = o["pubKeyCredParams"]?.jsonArray?.any { it.jsonObject["alg"]?.jsonPrimitive?.int == -7 } ?: true,
        )
    }

    /** Some apps (Grok) send the options inside {"publicKey": {...}}, the way navigator.credentials takes them. */
    private fun options(json: String): JsonObject {
        val o = PwJson.parseToJsonElement(json).jsonObject
        return (o["publicKey"] as? JsonObject)?.takeIf { "challenge" in it } ?: o
    }

    fun parseGet(json: String): GetReq {
        val o = options(json)
        return GetReq(o.str("rpId"), o.str("challenge"), o["allowCredentials"]?.jsonArray?.map { it.jsonObject.str("id") }.orEmpty())
    }

    fun clientData(type: String, challenge: String, origin: String, pkg: String?): ByteArray = buildJsonObject {
        put("type", type); put("challenge", challenge); put("origin", origin); put("crossOrigin", false)
        if (pkg != null) put("androidPackageName", pkg)
    }.toString().toByteArray()

    class Created(val passkey: PwPasskey, val responseJson: String)

    /** Makes the key and the registration response. [clientDataHash] from a browser, else we hash our own clientData. */
    fun create(req: CreateReq, origin: String, pkg: String?, clientDataHash: ByteArray?): Created {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pub = kp.public as ECPublicKey
        val credId = PwCrypto.random(16)
        val x = unsigned32(pub.w.affineX.toByteArray()); val y = unsigned32(pub.w.affineY.toByteArray())
        val cose = Cbor.map(listOf(
            Cbor.int(1) to Cbor.int(2), Cbor.int(3) to Cbor.int(-7), Cbor.int(-1) to Cbor.int(1),
            Cbor.int(-2) to Cbor.bytes(x), Cbor.int(-3) to Cbor.bytes(y),
        ))
        val authData = PwCrypto.sha256(req.rpId.toByteArray()) + byteArrayOf(0x5D) + ByteArray(4) +
            AAGUID + byteArrayOf((credId.size shr 8).toByte(), credId.size.toByte()) + credId + cose
        val att = Cbor.map(listOf(
            Cbor.text("fmt") to Cbor.text("none"), Cbor.text("attStmt") to Cbor.map(emptyList()), Cbor.text("authData") to Cbor.bytes(authData),
        ))
        val cd = if (clientDataHash == null) clientData("webauthn.create", req.challenge, origin, pkg) else null
        val id = PwCrypto.b64u(credId)
        val response = buildJsonObject {
            put("id", id); put("rawId", id); put("type", "public-key"); put("authenticatorAttachment", "platform")
            put("response", buildJsonObject {
                put("clientDataJSON", PwCrypto.b64u(cd ?: "{}".toByteArray()))
                put("attestationObject", PwCrypto.b64u(att))
                put("authenticatorData", PwCrypto.b64u(authData))
                put("publicKey", PwCrypto.b64u(pub.encoded)); put("publicKeyAlgorithm", -7)
                put("transports", buildJsonArray { add(JsonPrimitive("internal")); add(JsonPrimitive("hybrid")) })
            })
            put("clientExtensionResults", buildJsonObject { put("credProps", buildJsonObject { put("rk", true) }) })
        }
        val pk = PwPasskey(
            credentialId = id, rpId = req.rpId, userHandle = req.userId, userName = req.userName,
            userDisplayName = req.displayName, privateKey = PwCrypto.b64u(kp.private.encoded),
        )
        return Created(pk, response.toString())
    }

    /**
     * The signature counter to send next. A passkey that has always said 0 keeps saying 0 (synced passkeys, what
     * sites expect). One that came with a count (Bitwarden counts) must keep going up or the site refuses it as a
     * clone: seconds since 1970 go up on every device without having to sync first.
     */
    fun nextCounter(pk: PwPasskey): Long =
        if (pk.counter > 0) maxOf(pk.counter + 1, System.currentTimeMillis() / 1000).coerceAtMost(0xffffffffL) else 0

    /** The assertion for [pk], signed with [counter] (see [nextCounter]). */
    fun assert(pk: PwPasskey, req: GetReq, origin: String, pkg: String?, clientDataHash: ByteArray?, counter: Long = 0): String {
        val authData = PwCrypto.sha256(pk.rpId.toByteArray()) + byteArrayOf(0x1D) +
            java.nio.ByteBuffer.allocate(4).putInt(counter.toInt()).array()
        val cd = if (clientDataHash == null) clientData("webauthn.get", req.challenge, origin, pkg) else null
        val hash = clientDataHash ?: PwCrypto.sha256(cd!!)
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(PwCrypto.b64ud(pk.privateKey)))
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(key); update(authData + hash) }.sign()
        return buildJsonObject {
            put("id", pk.credentialId); put("rawId", pk.credentialId); put("type", "public-key"); put("authenticatorAttachment", "platform")
            put("response", buildJsonObject {
                put("clientDataJSON", PwCrypto.b64u(cd ?: "{}".toByteArray()))
                put("authenticatorData", PwCrypto.b64u(authData))
                put("signature", PwCrypto.b64u(sig))
                put("userHandle", pk.userHandle)
            })
            put("clientExtensionResults", buildJsonObject {})
        }.toString()
    }

    /** Passkeys the vault holds for [rpId], narrowed to [allow] when the site lists credential ids. */
    fun matching(items: List<PwItem>, rpId: String, allow: List<String>): List<Pair<PwItem, PwPasskey>> =
        items.flatMap { i -> i.passkeys.map { i to it } }.filter { (_, p) ->
            p.rpId == rpId && (allow.isEmpty() || allow.any { a -> runCatching { PwCrypto.b64ud(a).contentEquals(PwCrypto.b64ud(p.credentialId)) }.getOrDefault(false) })
        }

    private fun unsigned32(b: ByteArray): ByteArray = when {
        b.size == 32 -> b
        b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
        else -> ByteArray(32 - b.size) + b
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
}

/** The bit of CBOR WebAuthn needs: ints, byte and text strings, maps. Map keys are written in the order given. */
object Cbor {
    private fun head(major: Int, v: Long): ByteArray {
        val m = major shl 5
        return when {
            v < 24 -> byteArrayOf((m or v.toInt()).toByte())
            v < 0x100 -> byteArrayOf((m or 24).toByte(), v.toByte())
            v < 0x10000 -> byteArrayOf((m or 25).toByte(), (v shr 8).toByte(), v.toByte())
            else -> byteArrayOf((m or 26).toByte(), (v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
        }
    }
    fun int(v: Int): ByteArray = if (v >= 0) head(0, v.toLong()) else head(1, (-1 - v).toLong())
    fun bytes(b: ByteArray) = head(2, b.size.toLong()) + b
    fun text(s: String) = s.toByteArray().let { head(3, it.size.toLong()) + it }
    fun map(entries: List<Pair<ByteArray, ByteArray>>): ByteArray {
        val o = ByteArrayOutputStream(); o.write(head(5, entries.size.toLong()))
        entries.forEach { (k, v) -> o.write(k); o.write(v) }
        return o.toByteArray()
    }
}
