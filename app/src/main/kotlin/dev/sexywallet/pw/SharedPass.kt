package dev.sexywallet.pw

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import javax.crypto.KeyAgreement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Pass for teams on the phone: the items of the account's shared collections, read-only, for autofill.
 * Same scheme as pass.devh.in (pass/extension/lib/teams.ts): a P-256 key pair per account (private key
 * sealed by the vault key), the collection key wrapped per member (ECDH with an ephemeral key → HKDF-SHA256
 * → AES-GCM), items sealed by the collection key. Collections are made and shared on the web.
 */
object SharedPass {
    private const val PRIV_AAD = "devh-pass:privkey:v1"
    private fun wrapInfo(c: String) = "devh-pass:wrap:v1:$c"
    private fun itemAad(c: String, id: String) = "devh-pass:shared:v1:$c:$id"
    private fun metaAad(c: String) = "devh-pass:shared-meta:v1:$c"

    private val _items = MutableStateFlow<List<PwItem>>(emptyList())
    val items: StateFlow<List<PwItem>> = _items

    fun clear() { _items.value = emptyList(); mine = null; cols = emptyMap(); orig = emptyMap(); lastCall = null }

    private class Col(val key: ByteArray, val gen: Long, val role: String, val name: String)
    @Volatile private var cols: Map<String, Col> = emptyMap()
    @Volatile private var orig: Map<String, PwItem> = emptyMap()
    @Volatile private var lastCall: (suspend (String, String, ByteArray?) -> ByteArray?)? = null

    fun isShared(id: String) = id.startsWith("s~")

    /** The account's role in the collection of a shared item: owner, manager, editor or viewer. */
    fun role(id: String): String? = cols[id.split("~").getOrNull(1)]?.role

    fun canEdit(id: String) = role(id).let { it != null && it != "viewer" }

    private fun target(id: String): Triple<String, String, Col> {
        val parts = id.split("~")
        val c = cols[parts.getOrNull(1)] ?: error("This shared collection is gone")
        if (c.role == "viewer") error("You can only view this shared collection")
        return Triple(parts[1], parts.getOrNull(2) ?: error("Bad id"), c)
    }

    private suspend fun post(cid: String, c: Col, entry: JsonObject) {
        val call = lastCall ?: error("Not synced yet")
        val body = buildJsonObject {
            put("gen", c.gen)
            put("items", kotlinx.serialization.json.JsonArray(listOf(entry)))
        }
        call("POST", "/api/collections/$cid/items", body.toString().toByteArray()) ?: error("The server refused the change")
    }

    /** Saves an edit of a shared item back to its collection (editors and up). */
    suspend fun save(item: PwItem): PwItem {
        val (cid, iid, c) = target(item.id)
        val before = orig[item.id]
        val now = System.currentTimeMillis()
        val changed = before != null && before.password.isNotEmpty() && before.password != item.password
        val next = item.copy(
            id = iid, folder = before?.folder.orEmpty(), favorite = before?.favorite ?: false, updated = now,
            history = if (changed) (listOf(PwHistory(before!!.password, now)) + item.history).distinctBy { it.password }.take(10) else item.history,
            passwordChanged = if (changed) now else item.passwordChanged,
        )
        val blob = PwCrypto.b64(PwCrypto.sealJson(c.key, PwJson.encodeToString(PwItem.serializer(), next), itemAad(cid, iid)))
        post(cid, c, buildJsonObject { put("id", iid); put("updated", now); put("deleted", false); put("blob", blob) })
        orig = orig + (item.id to next)
        val shown = next.copy(id = item.id, folder = c.name, favorite = false)
        _items.value = _items.value.map { if (it.id == item.id) shown else it }
        return shown
    }

    /** Deletes a shared item for everyone in the collection (editors and up). */
    suspend fun delete(id: String) {
        val (cid, iid, c) = target(id)
        post(cid, c, buildJsonObject { put("id", iid); put("updated", System.currentTimeMillis()); put("deleted", true) })
        orig = orig - id
        _items.value = _items.value.filter { it.id != id }
    }

    fun get(id: String): PwItem? = _items.value.firstOrNull { it.id == id }

    private class Mine(val account: String, val pub: ByteArray, val priv: PrivateKey)
    private var mine: Mine? = null

    private val p256: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun rawOf(k: PublicKey): ByteArray {
        val w = (k as ECPublicKey).w
        fun b32(b: BigInteger) = b.toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else ByteArray(32 - it.size) + it }
        return byteArrayOf(4) + b32(w.affineX) + b32(w.affineY)
    }

    private fun publicOf(raw: ByteArray): PublicKey {
        require(raw.size == 65 && raw[0] == 4.toByte()) { "bad public key" }
        val pt = ECPoint(BigInteger(1, raw.copyOfRange(1, 33)), BigInteger(1, raw.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(pt, p256))
    }

    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
        val prk = PwCrypto.hmacSha256(salt, ikm)
        return PwCrypto.hmacSha256(prk, info + byteArrayOf(1)).copyOf(32)
    }

    private fun kek(priv: PrivateKey, theirs: ByteArray, salt: ByteArray, collection: String): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(priv)
        ka.doPhase(publicOf(theirs), true)
        return hkdf(ka.generateSecret(), salt, wrapInfo(collection).toByteArray())
    }

    private fun unwrap(m: Mine, wrapped: String, collection: String): ByteArray {
        val w = PwCrypto.b64d(wrapped)
        val eph = w.copyOfRange(0, 65)
        val k = kek(m.priv, eph, eph + m.pub, collection)
        return PwCrypto.open(k, w.copyOfRange(65, w.size), "${wrapInfo(collection)}:${m.account}")
    }

    /** Our key pair: opened, or made and uploaded the first time (like the web does). */
    private suspend fun keys(account: String, vk: ByteArray, call: suspend (String, String, ByteArray?) -> ByteArray?): Mine? {
        mine?.takeIf { it.account == account }?.let { return it }
        val body = call("GET", "/api/keys", null) ?: return null
        val o = Json.parseToJsonElement(String(body)).jsonObject
        val pub = o["public"]?.jsonPrimitive?.contentOrNull
        val sealed = o["sealed"]?.jsonPrimitive?.contentOrNull
        if (pub != null && sealed != null) {
            val ok = runCatching {
                val pkcs8 = PwCrypto.open(vk, PwCrypto.b64d(sealed), PRIV_AAD)
                Mine(account, PwCrypto.b64d(pub), KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(pkcs8)))
            }.getOrNull()
            if (ok != null) return ok.also { mine = it }
        }
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val raw = rawOf(kp.public)
        val req = buildJsonObject {
            put("public", PwCrypto.b64(raw))
            put("sealed", PwCrypto.b64(PwCrypto.seal(vk, kp.private.encoded, PRIV_AAD)))
            put("replace", pub != null)
        }
        call("PUT", "/api/keys", req.toString().toByteArray()) ?: return null
        return Mine(account, raw, kp.private).also { mine = it }
    }

    /** Fetch every shared collection's items. [call] is PassSync's authenticated request (null = signed out). */
    suspend fun refresh(account: String, vk: ByteArray, call: suspend (String, String, ByteArray?) -> ByteArray?) {
        val m = keys(account, vk, call) ?: return
        lastCall = call
        val list = Json.parseToJsonElement(String(call("GET", "/api/collections", null) ?: return)).jsonObject["collections"]?.jsonArray ?: return
        val out = ArrayList<PwItem>()
        val newCols = HashMap<String, Col>()
        val newOrig = HashMap<String, PwItem>()
        for (c in list) {
            val co = c as JsonObject
            val id = co["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val ck = runCatching { unwrap(m, co["wrapped"]!!.jsonPrimitive.content, id) }.getOrNull() ?: continue
            val name = runCatching {
                Json.parseToJsonElement(PwCrypto.openJson(ck, PwCrypto.b64d(co["meta"]!!.jsonPrimitive.content), metaAad(id))).jsonObject["name"]!!.jsonPrimitive.content
            }.getOrDefault("Shared")
            newCols[id] = Col(ck, co["gen"]?.jsonPrimitive?.longOrNull ?: 1, co["role"]?.jsonPrimitive?.contentOrNull ?: "viewer", name)
            val its = Json.parseToJsonElement(String(call("GET", "/api/collections/$id/items?since=0", null) ?: continue)).jsonObject["items"]?.jsonArray ?: continue
            for (i in its) {
                val io = i as JsonObject
                if (io["deleted"]?.jsonPrimitive?.contentOrNull == "true") continue
                val iid = io["id"]?.jsonPrimitive?.contentOrNull ?: continue
                val blob = io["blob"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() } ?: continue
                val item = runCatching { PwJson.decodeFromString(PwItem.serializer(), PwCrypto.openJson(ck, PwCrypto.b64d(blob), itemAad(id, iid))) }.getOrNull() ?: continue
                newOrig["s~$id~$iid"] = item
                out += item.copy(id = "s~$id~$iid", folder = name, favorite = false)
            }
        }
        cols = newCols
        orig = newOrig
        _items.value = out
    }
}
