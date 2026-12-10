package dev.sexywallet.pw

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class NeedsPassword(val kind: String) : Exception("This $kind export is password protected")
class ImportError(msg: String) : Exception(msg)

data class ImportResult(val source: String, val items: List<PwItem>, val skipped: Int = 0)

/**
 * Bitwarden (.json plain or password-protected, .csv), 1Password (.1pux, .csv) and any browser CSV (Chrome, Edge,
 * Firefox, Safari): the format is sniffed from the bytes, not the file name.
 */
object PwImport {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(bytes: ByteArray, password: String? = null): ImportResult {
        // a zip: 1Password's .1pux
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return onePux(bytes)
        val text = String(bytes, Charsets.UTF_8).removePrefix("﻿").trim()
        if (text.startsWith("{")) {
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw ImportError("That JSON file couldn't be read") }
            if (root["encrypted"].bool()) {
                if (!root["passwordProtected"].bool())
                    throw ImportError("This Bitwarden export is locked to your Bitwarden account. Export again as \"JSON\" or \"JSON (Password protected)\"")
                if (password.isNullOrEmpty()) throw NeedsPassword("Bitwarden")
                return bitwarden(bitwardenDecrypt(root, password))
            }
            if (root.containsKey("wrappedKey") && root.containsKey("kdf")) return vaultBackup(text, password)
            if (root.containsKey("items") || root.containsKey("folders")) return bitwarden(root)
            throw ImportError("This JSON isn't a Bitwarden export")
        }
        return csv(text)
    }

    // ---------------------------------------------------------------- our own encrypted backup (a .vault file)

    /** Opens a saved vault with the master password it had then, and hands back its items to merge into this one. */
    private fun vaultBackup(text: String, password: String?): ImportResult {
        if (password.isNullOrEmpty()) throw NeedsPassword("SexyWallet")
        val f = runCatching { PwJson.decodeFromString(VaultFile.serializer(), text) }.getOrElse { throw ImportError("That vault backup is damaged") }
        val chars = password.toCharArray()
        val muk = PwCrypto.deriveKey(chars, f.kdf)
        chars.fill(' ')
        val vk = try { PwCrypto.open(muk, PwCrypto.b64d(f.wrappedKey), WRAP_AAD) } catch (e: Exception) { throw WrongPassword() } finally { muk.fill(0) }
        var skipped = 0
        val items = f.items.filter { !it.deleted }.mapNotNull { r ->
            runCatching { PwJson.decodeFromString(PwItem.serializer(), PwCrypto.openJson(vk, PwCrypto.b64d(r.blob), itemAad(r.id))) }
                .onFailure { skipped++ }.getOrNull()
        }
        vk.fill(0)
        return ImportResult("the vault backup", items, skipped)
    }

    // ---------------------------------------------------------------- Bitwarden JSON

    private fun bitwarden(root: JsonObject): ImportResult {
        val folders = root["folders"]?.jsonArray?.associate { it.obj.s("id") to it.obj.s("name") }.orEmpty()
        val out = ArrayList<PwItem>(); var skipped = 0
        for (e in root["items"]?.jsonArray.orEmpty()) {
            val o = e.obj
            val created = iso(o.s("creationDate")) ?: System.currentTimeMillis()
            val updated = iso(o.s("revisionDate")) ?: created
            val fields = o["fields"]?.jsonArray.orEmpty().mapNotNull { f ->
                val fo = f.obj
                val type = fo.s("type").toIntOrNull() ?: 0
                if (type == 3) null else PwField(fo.s("name"), fo.s("value"), hidden = type == 1)
            }
            val history = o["passwordHistory"]?.jsonArray.orEmpty().map { h -> PwHistory(h.obj.s("password"), iso(h.obj.s("lastUsedDate")) ?: 0) }
            val base = PwItem(
                title = o.s("name"), notes = o.s("notes"), favorite = o["favorite"].bool(), reprompt = o.s("reprompt") == "1",
                folder = folders[o.s("folderId")].orEmpty(), created = created, updated = updated, fields = fields, history = history,
            )
            val item = when (o.s("type").toIntOrNull()) {
                1 -> {
                    val l = o["login"]?.obj ?: JsonObject(emptyMap())
                    base.copy(
                        kind = PwKind.LOGIN, username = l.s("username"), password = l.s("password"), totp = l.s("totp"),
                        uris = l["uris"]?.jsonArray.orEmpty().map { it.obj.s("uri") }.filter { it.isNotBlank() },
                        uriMatch = l["uris"]?.jsonArray.orEmpty().mapNotNull { u ->
                            val m = BW_MATCH.getOrNull(u.obj.s("match").toIntOrNull() ?: -1) ?: return@mapNotNull null
                            u.obj.s("uri").takeIf { it.isNotBlank() }?.let { it to m }
                        }.toMap(),
                        passkeys = l["fido2Credentials"]?.jsonArray.orEmpty().mapNotNull { bwPasskey(it.obj) },
                    )
                }
                2 -> base.copy(kind = PwKind.NOTE)
                3 -> {
                    val c = o["card"]?.obj ?: JsonObject(emptyMap())
                    WalletBridge.legacyCard(base.copy(kind = PwKind.CARD, card = mapOf(
                        "holder" to c.s("cardholderName"), "brand" to c.s("brand"), "number" to c.s("number"),
                        "expMonth" to c.s("expMonth"), "expYear" to c.s("expYear"), "code" to c.s("code"),
                    ).filterValues { it.isNotBlank() }))
                }
                4 -> {
                    val i = o["identity"]?.obj ?: JsonObject(emptyMap())
                    val name = listOf(i.s("title"), i.s("firstName"), i.s("middleName"), i.s("lastName")).filter { it.isNotBlank() }.joinToString(" ")
                    val addr = listOf(i.s("address1"), i.s("address2"), i.s("address3"), i.s("city"), i.s("state"), i.s("postalCode"), i.s("country"))
                        .filter { it.isNotBlank() }.joinToString(", ")
                    val idFields = listOf("Name" to name, "Email" to i.s("email"), "Phone" to i.s("phone"), "Company" to i.s("company"),
                        "Address" to addr, "Username" to i.s("username"), "Passport" to i.s("passportNumber"),
                        "Licence" to i.s("licenseNumber"), "SSN" to i.s("ssn"))
                        .filter { it.second.isNotBlank() }.map { PwField(it.first, it.second, hidden = it.first in setOf("SSN", "Passport")) }
                    base.copy(kind = PwKind.IDENTITY, username = i.s("username"), fields = idFields + fields)
                }
                5 -> {
                    val k = o["sshKey"]?.obj ?: JsonObject(emptyMap())
                    base.copy(kind = PwKind.SSH, fields = listOf(
                        PwField("Private key", k.s("privateKey"), true), PwField("Public key", k.s("publicKey")),
                        PwField("Fingerprint", k.s("keyFingerprint")),
                    ).filter { it.value.isNotBlank() } + fields)
                }
                else -> { skipped++; null }
            }
            if (item != null) out += item
        }
        return ImportResult("Bitwarden", out, skipped)
    }

    private fun bwPasskey(o: JsonObject): PwPasskey? = runCatching {
        if (o.s("keyAlgorithm").isNotBlank() && o.s("keyAlgorithm") != "ECDSA") return null
        val raw = o.s("credentialId")
        val id = if (raw.startsWith("b64.")) PwCrypto.b64ud(raw.removePrefix("b64."))
        else runCatching { uuidBytes(raw) }.getOrElse { PwCrypto.b64ud(raw) }
        PwPasskey(
            credentialId = PwCrypto.b64u(id), rpId = o.s("rpId"), userHandle = o.s("userHandle").let { if (it.isBlank()) "" else PwCrypto.b64u(PwCrypto.b64ud(it)) },
            userName = o.s("userName"), userDisplayName = o.s("userDisplayName"),
            privateKey = PwCrypto.b64u(PwCrypto.b64ud(o.s("keyValue"))), counter = o.s("counter").toLongOrNull() ?: 0,
            created = iso(o.s("creationDate")) ?: System.currentTimeMillis(),
        )
    }.getOrNull()

    private fun uuidBytes(s: String): ByteArray {
        val u = java.util.UUID.fromString(s)
        return java.nio.ByteBuffer.allocate(16).putLong(u.mostSignificantBits).putLong(u.leastSignificantBits).array()
    }

    /** A password-protected export: key from the password and the file's salt, then Bitwarden's EncString type 2. */
    private fun bitwardenDecrypt(root: JsonObject, password: String): JsonObject {
        val salt = root.s("salt")
        val iters = root.s("kdfIterations").toIntOrNull() ?: 600000
        val key = when (root.s("kdfType").toIntOrNull() ?: 0) {
            0 -> {
                val f = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                f.generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt.toByteArray(), iters, 256)).encoded
            }
            1 -> PwCrypto.argon2id(password.toCharArray(), PwCrypto.sha256(salt.toByteArray()),
                (root.s("kdfMemory").toIntOrNull() ?: 64) * 1024, iters, root.s("kdfParallelism").toIntOrNull() ?: 4)
            else -> throw ImportError("Unknown key derivation in this export")
        }
        val enc = hkdfExpand(key, "enc"); val mac = hkdfExpand(key, "mac")
        val check = root.s("encKeyValidation_DO_NOT_EDIT")
        if (check.isNotBlank()) runCatching { encString(check, enc, mac) }.getOrElse { throw WrongPassword() }
        val plain = runCatching { encString(root.s("data"), enc, mac) }.getOrElse { throw WrongPassword() }
        return json.parseToJsonElement(String(plain)).jsonObject
    }

    private fun hkdfExpand(prk: ByteArray, info: String): ByteArray =
        PwCrypto.hmacSha256(prk, info.toByteArray() + byteArrayOf(1)).copyOf(32)

    private fun encString(s: String, enc: ByteArray, mac: ByteArray): ByteArray {
        val type = s.substringBefore('.')
        require(type == "2") { "EncString type $type" }
        val (iv, ct, m) = s.substringAfter('.').split('|').map { PwCrypto.b64d(it) }
        require(PwCrypto.hmacSha256(mac, iv + ct).contentEquals(m)) { "mac" }
        return Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(enc, "AES"), IvParameterSpec(iv)) }.doFinal(ct)
    }

    // ---------------------------------------------------------------- 1Password .1pux

    private fun onePux(bytes: ByteArray): ImportResult {
        var data: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name.endsWith("export.data")) { data = z.readBytes().toString(Charsets.UTF_8); break }
            }
        }
        val root = json.parseToJsonElement(data ?: throw ImportError("Not a 1Password export (no export.data inside)")).jsonObject
        val out = ArrayList<PwItem>(); var skipped = 0
        for (acc in root["accounts"]?.jsonArray.orEmpty()) for (vault in acc.obj["vaults"]?.jsonArray.orEmpty()) {
            val vaultName = vault.obj["attrs"]?.obj?.s("name").orEmpty()
            for (e in vault.obj["items"]?.jsonArray.orEmpty()) {
                val it = e.obj
                if (it.s("state") == "archived" || it.s("trashed") == "true") { skipped++; continue }
                val ov = it["overview"]?.obj ?: JsonObject(emptyMap())
                val d = it["details"]?.obj ?: JsonObject(emptyMap())
                var username = ""; var password = ""; var totp = ""
                val fields = ArrayList<PwField>()
                val card = HashMap<String, String>()
                for (lf in d["loginFields"]?.jsonArray.orEmpty()) {
                    val f = lf.obj
                    when (f.s("designation")) {
                        "username" -> username = f.s("value")
                        "password" -> password = f.s("value")
                        else -> if (f.s("value").isNotBlank() && f.s("fieldType") !in setOf("B", "I")) fields += PwField(f.s("name").ifBlank { f.s("id") }, f.s("value"), f.s("fieldType") == "P")
                    }
                }
                d.s("password").takeIf { it.isNotBlank() }?.let { if (password.isBlank()) password = it }
                for (sec in d["sections"]?.jsonArray.orEmpty()) for (sf in sec.obj["fields"]?.jsonArray.orEmpty()) {
                    val f = sf.obj
                    val v = f["value"]?.obj ?: continue
                    val (k, raw) = v.entries.firstOrNull() ?: continue
                    val value = when (raw) {
                        is JsonPrimitive -> raw.contentOrNull.orEmpty()
                        is JsonObject -> raw.values.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.filter { it.isNotBlank() }.joinToString(", ")
                        else -> ""
                    }
                    if (value.isBlank()) continue
                    val title = f.s("title").ifBlank { f.s("id") }
                    when {
                        k == "totp" -> if (totp.isBlank()) totp = value else fields += PwField(title, value, true)
                        k == "creditCardNumber" -> card["number"] = value
                        k == "creditCardType" -> card["brand"] = value
                        f.s("id") == "cardholder" -> card["holder"] = value
                        f.s("id") == "cvv" -> card["code"] = value
                        k == "monthYear" -> { val n = value.padStart(6, '0'); card["expYear"] = n.take(4); card["expMonth"] = n.takeLast(2) }
                        else -> fields += PwField(title, value, hidden = k == "concealed")
                    }
                }
                val urls = (listOfNotNull(ov.s("url").takeIf { it.isNotBlank() }) + ov["urls"]?.jsonArray.orEmpty().map { u -> u.obj.s("url") }).filter { it.isNotBlank() }.distinct()
                val kind = when (it.s("categoryUuid")) {
                    "001", "005" -> PwKind.LOGIN
                    "002" -> PwKind.CARD
                    "003" -> PwKind.NOTE
                    "004" -> PwKind.IDENTITY
                    "114" -> PwKind.SSH
                    else -> if (password.isNotBlank() || username.isNotBlank()) PwKind.LOGIN else PwKind.NOTE
                }
                val created = (it.s("createdAt").toLongOrNull() ?: 0) * 1000
                out += PwItem(
                    kind = kind, title = ov.s("title"), username = username, password = password, totp = totp, uris = urls,
                    notes = d.s("notesPlain"), fields = fields, favorite = (it.s("favIndex").toIntOrNull() ?: 0) > 0,
                    folder = vaultName, card = card, created = if (created > 0) created else System.currentTimeMillis(),
                    updated = ((it.s("updatedAt").toLongOrNull() ?: 0) * 1000).takeIf { it > 0 } ?: System.currentTimeMillis(),
                    history = d["passwordHistory"]?.jsonArray.orEmpty().map { h -> PwHistory(h.obj.s("value"), (h.obj.s("time").toLongOrNull() ?: 0) * 1000) },
                )
            }
        }
        return ImportResult("1Password", out, skipped)
    }

    // ---------------------------------------------------------------- CSV (Bitwarden, 1Password, Chrome, Firefox, Safari…)

    private fun csv(text: String): ImportResult {
        val rows = parseCsv(text)
        if (rows.size < 1) throw ImportError("That file is empty")
        val head = rows[0].map { it.trim().lowercase() }
        fun col(vararg names: String) = names.firstNotNullOfOrNull { n -> head.indexOf(n).takeIf { it >= 0 } } ?: -1
        val cName = col("name", "title", "account", "item name")
        val cUrl = col("login_uri", "url", "website", "web site", "urls", "origin")
        val cUser = col("login_username", "username", "user name", "login", "email")
        val cPass = col("login_password", "password")
        val cTotp = col("login_totp", "otpauth", "totp", "one-time password", "otp")
        val cNotes = col("notes", "note", "notesplain", "comments")
        val cFolder = col("folder", "vault", "group", "tags")
        val cFav = col("favorite", "favourite")
        val cType = col("type")
        val cFields = col("fields")
        if (cPass < 0 && cNotes < 0) throw ImportError("Couldn't find a password column in that CSV")
        val source = when {
            "login_uri" in head -> "Bitwarden"
            "otpauth" in head && "title" in head -> "1Password"
            "httprealm" in head -> "Firefox"
            "note" in head && "url" in head && "name" in head -> "Chrome"
            else -> "CSV"
        }
        fun r(row: List<String>, i: Int) = if (i in row.indices) row[i].trim() else ""
        val out = rows.drop(1).filter { row -> row.any { it.isNotBlank() } }.map { row ->
            val url = r(row, cUrl)
            val type = r(row, cType).lowercase()
            val fields = r(row, cFields).lines().filter { ':' in it }.map { PwField(it.substringBefore(':').trim(), it.substringAfter(':').trim()) }
            PwItem(
                kind = if (type == "note") PwKind.NOTE else PwKind.LOGIN,
                title = r(row, cName).ifBlank { hostOf(url) ?: "Untitled" },
                username = r(row, cUser), password = r(row, cPass), totp = r(row, cTotp),
                uris = url.split(',').map { it.trim() }.filter { it.isNotBlank() },
                notes = r(row, cNotes), folder = r(row, cFolder), favorite = r(row, cFav) in setOf("1", "true", "yes"),
                fields = fields,
            )
        }
        return ImportResult(source, out)
    }

    fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>(); var row = ArrayList<String>(); val cell = StringBuilder()
        var q = false; var i = 0
        while (i < text.length) {
            val c = text[i]
            if (q) {
                if (c == '"') { if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else q = false }
                else cell.append(c)
            } else when (c) {
                '"' -> q = true
                ',' -> { row += cell.toString(); cell.clear() }
                '\r' -> {}
                '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    // ---------------------------------------------------------------- export (Bitwarden JSON, readable by Bitwarden itself)

    fun toBitwardenJson(items: List<PwItem>): String {
        val folders = items.map { it.folder }.filter { it.isNotBlank() }.distinct().associateWith { java.util.UUID.randomUUID().toString() }
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val root = buildJsonObject {
            put("encrypted", false)
            put("folders", buildJsonArray { folders.forEach { (n, id) -> add(buildJsonObject { put("id", id); put("name", n) }) } })
            put("items", buildJsonArray {
                for (it in items.map(WalletBridge::forExport)) add(buildJsonObject {
                    put("id", it.id); put("folderId", folders[it.folder]?.let { JsonPrimitive(it) } ?: JsonNull)
                    put("type", when (it.kind) { PwKind.LOGIN -> 1; PwKind.NOTE, PwKind.UPI, PwKind.BANK, PwKind.ID -> 2; PwKind.CARD -> 3; PwKind.IDENTITY -> 4; PwKind.SSH -> 5 })
                    put("name", it.title); put("notes", it.notes.ifBlank { null }?.let { JsonPrimitive(it) } ?: JsonNull); put("favorite", it.favorite)
                    put("reprompt", if (it.reprompt) 1 else 0)
                    put("creationDate", iso.format(it.created)); put("revisionDate", iso.format(it.updated))
                    put("fields", buildJsonArray { it.fields.forEach { f -> add(buildJsonObject { put("name", f.name); put("value", f.value); put("type", if (f.hidden) 1 else 0) }) } })
                    put("passwordHistory", buildJsonArray { it.history.forEach { h -> add(buildJsonObject { put("lastUsedDate", iso.format(h.changed)); put("password", h.password) }) } })
                    when (it.kind) {
                        PwKind.LOGIN -> put("login", buildJsonObject {
                            put("username", it.username); put("password", it.password); put("totp", it.totp.ifBlank { null }?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("uris", buildJsonArray { it.uris.forEach { u -> add(buildJsonObject {
                                val m = it.uriMatch[u]?.let { r -> BW_MATCH.indexOf(r) }?.takeIf { i -> i >= 0 }
                                put("match", m?.let { i -> JsonPrimitive(i) } ?: JsonNull); put("uri", u)
                            }) } })
                            put("fido2Credentials", buildJsonArray {
                                it.passkeys.forEach { p -> add(buildJsonObject {
                                    put("credentialId", "b64." + p.credentialId); put("keyType", "public-key"); put("keyAlgorithm", "ECDSA")
                                    put("keyCurve", "P-256"); put("keyValue", p.privateKey); put("rpId", p.rpId); put("userHandle", p.userHandle)
                                    put("userName", p.userName); put("counter", p.counter.toString()); put("rpName", p.rpId)
                                    put("userDisplayName", p.userDisplayName); put("discoverable", "true"); put("creationDate", iso.format(p.created))
                                }) }
                            })
                        })
                        PwKind.NOTE -> put("secureNote", buildJsonObject { put("type", 0) })
                        PwKind.CARD -> put("card", buildJsonObject {
                            put("cardholderName", it.card["holder"].orEmpty()); put("brand", it.card["brand"].orEmpty()); put("number", it.card["number"].orEmpty())
                            put("expMonth", it.card["expMonth"].orEmpty()); put("expYear", it.card["expYear"].orEmpty()); put("code", it.card["code"].orEmpty())
                        })
                        PwKind.IDENTITY -> put("identity", buildJsonObject {
                            put("firstName", it.fields.firstOrNull { f -> f.name == "Name" }?.value.orEmpty())
                            put("email", it.fields.firstOrNull { f -> f.name == "Email" }?.value.orEmpty())
                            put("phone", it.fields.firstOrNull { f -> f.name == "Phone" }?.value.orEmpty())
                            put("username", it.username)
                        })
                        PwKind.UPI, PwKind.BANK, PwKind.ID -> put("secureNote", buildJsonObject { put("type", 0) })
                        PwKind.SSH -> put("sshKey", buildJsonObject {
                            put("privateKey", it.fields.firstOrNull { f -> f.name == "Private key" }?.value.orEmpty())
                            put("publicKey", it.fields.firstOrNull { f -> f.name == "Public key" }?.value.orEmpty())
                            put("keyFingerprint", it.fields.firstOrNull { f -> f.name == "Fingerprint" }?.value.orEmpty())
                        })
                    }
                })
            })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), root)
    }

    /** Bitwarden's URI match numbers: 0 domain, 1 host, 2 starts with, 3 exact, 4 regex, 5 never. */
    private val BW_MATCH = listOf(UriMatch.DOMAIN, UriMatch.HOST, UriMatch.STARTS_WITH, UriMatch.EXACT, UriMatch.REGEX, UriMatch.NEVER)

    /** Bitwarden's CSV layout (logins and notes; it has no columns for cards or identities). */
    fun toBitwardenCsv(items: List<PwItem>): String {
        fun q(v: String) = if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
        val sb = StringBuilder("folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n")
        for (i in items.filter { it.kind == PwKind.LOGIN || it.kind == PwKind.NOTE }.map(WalletBridge::forExport)) {
            val fields = i.fields.joinToString("\n") { "${it.name}: ${it.value}" }
            val login = i.kind == PwKind.LOGIN
            sb.append(listOf(i.folder, if (i.favorite) "1" else "", if (login) "login" else "note", i.title, i.notes, fields, if (i.reprompt) "1" else "0",
                if (login) i.uris.joinToString(",") else "", if (login) i.username else "", if (login) i.password else "", if (login) i.totp else "")
                .joinToString(",") { q(it) }).append('\n')
        }
        return sb.toString()
    }

    /** Folds imported entries into what's there: an identical login (same user, password and site) isn't added twice. */
    fun dedupe(existing: List<PwItem>, incoming: List<PwItem>): List<PwItem> {
        fun key(i: PwItem) = listOf(i.kind, i.title.lowercase(), i.username, i.password, i.hosts.sorted(), i.notes.trim(), i.card["number"]).hashCode()
        val have = existing.map(::key).toHashSet()
        return incoming.filter { have.add(key(it)) }
    }

    // ---------------------------------------------------------------- helpers

    private val JsonElement.obj get() = this as? JsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonElement?.bool(): Boolean = (this as? JsonPrimitive)?.contentOrNull == "true"
    private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
    private fun iso(s: String): Long? = if (s.isBlank()) null else runCatching { java.time.Instant.parse(s).toEpochMilli() }.getOrNull()
}
