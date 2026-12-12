package dev.sexywallet.pw

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import dev.sexywallet.services.DebugLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.concurrent.TimeUnit

/**
 * Sync with pass.devh.in: the same vault on every phone and on the web.
 *
 * The server only ever sees sealed records (each item compressed, then AES-GCM under the vault key) and the wrapped
 * vault key; the master password never leaves a device. Each record carries the server revision it was last in step
 * with ([Record.srev]) and whether it changed here since ([Record.dirty]). A sync pulls what changed on the server,
 * merges it (both sides changed the same item → a conflict the person settles, see [resolve]), then pushes what
 * changed here.
 *
 * Signing in works at any time: when the account already holds a different vault (another phone's, made before),
 * the person chooses to merge the two (with that vault's master password), keep the server's, or keep this phone's.
 */
object PassSync {
    const val BASE = "https://pass.devh.in"
    private lateinit var app: Context
    private val sp by lazy { app.getSharedPreferences("pass", Context.MODE_PRIVATE) }
    private val http by lazy { OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).build() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = Mutex()
    private var pending: Job? = null
    // defaults included: the web reads the Argon2 parameters from the keys
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

    data class ConflictView(val id: String, val mine: PwItem?, val theirs: PwItem?, val theirsDeleted: Boolean)

    /** The account holds another vault: what came down, kept until the person decides. */
    class MergeOffer(val keys: WireKeys, val rev: Long, val records: List<WireRecord>) {
        val items: Int get() = records.count { !it.deleted && it.id != META_ID }
    }

    enum class MergeMode { MERGE, TAKE_SERVER, TAKE_PHONE }

    data class Ui(
        val signedIn: Boolean = false,
        val emails: List<String> = emptyList(),
        val busy: Boolean = false,
        val lastSync: Long = 0,
        val error: String? = null,
        val merge: MergeOffer? = null,
        val conflicts: List<ConflictView> = emptyList(),
        val size: Long = 0,
        /** null: no limit (stored in the person's devh Drive). */
        val quota: Long? = null,
        val store: String = "",
        /** The master password was changed on another device and is now the one here too. */
        val masterChanged: Boolean = false,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private val token: String? get() = sp.getString("token", null)
    private val account: String get() = sp.getString("account", "").orEmpty()

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        PrefSync.init(app)
        _ui.update {
            it.copy(signedIn = token != null, emails = sp.getString("emails", "").orEmpty().split('\n').filter { e -> e.isNotBlank() },
                lastSync = sp.getLong("lastSync", 0), size = sp.getLong("size", 0), quota = sp.getLong("quota", -1).takeIf { q -> q >= 0 },
                store = sp.getString("store", "").orEmpty())
        }
        PwSession.onChange = { schedule(2500) }
        scope.launch {
            PwSession.state.collect { s ->
                if (s == PwState.UNLOCKED) schedule(0)
                else _ui.update { it.copy(conflicts = emptyList(), merge = null) }
            }
        }
        // a slow heartbeat while the vault is open; edits and unlocks sync straight away
        scope.launch {
            while (true) {
                delay(5 * 60_000L)
                if (PwSession.unlocked) schedule(0)
            }
        }
    }

    /** The app came to the front. */
    fun resumed() {
        if (PwSession.unlocked && System.currentTimeMillis() - _ui.value.lastSync > 60_000) schedule(0)
    }

    fun schedule(delayMs: Long) {
        if (token == null) return
        // a newer request only replaces one still waiting; a sync that has started runs to its end
        // (its own changes ask for another one, which queues behind it)
        pending?.cancel()
        pending = scope.launch {
            delay(delayMs)
            scope.launch { syncNow() }
        }
    }

    // ---------------------------------------------------------------- signing in

    /** Opens the browser at pass.devh.in's sign-in (devh Verify). It comes back to [PassAuthActivity]. */
    fun signIn(ctx: Context) {
        init(ctx)
        val nonce = PwCrypto.b64u(PwCrypto.random(24))
        sp.edit().putString("nonce", nonce).apply()
        val device = listOf(Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, Build.MODEL).distinct().joinToString(" ")
        val uri = Uri.parse("$BASE/auth/app").buildUpon().appendQueryParameter("nonce", nonce).appendQueryParameter("device", device)
            .apply { if (dev.sexywallet.BuildConfig.PASS_APP.isNotEmpty()) appendQueryParameter("to", dev.sexywallet.BuildConfig.PASS_APP) }.build()
        PwSession.keepThroughNextLeave()
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Trades the code from the browser for this phone's token. */
    suspend fun finishSignIn(code: String): String? = withContext(Dispatchers.IO) {
        val nonce = sp.getString("nonce", null) ?: return@withContext "Start signing in from ${dev.sexywallet.Extras.APP_NAME}"
        val body = buildJsonObject { put("code", code); put("nonce", nonce) }.toString().toRequestBody(JSON)
        val r = runCatching { http.newCall(Request.Builder().url("$BASE/api/app/token").post(body).build()).execute() }.getOrElse { return@withContext "No connection" }
        r.use {
            if (!it.isSuccessful) return@withContext "Sign-in expired. Try again."
            val o = json.parseToJsonElement(it.body!!.string()).jsonObject
            sp.edit().putString("token", o["token"]!!.jsonPrimitive.content).putString("account", o["account"]!!.jsonPrimitive.content).remove("nonce").apply()
        }
        _ui.update { it.copy(signedIn = true, error = null) }
        refreshMe()
        schedule(0)
        null
    }

    /**
     * A phone with no vault (new, or its data cleared) takes the account's vault from pass.devh.in, opened with
     * that vault's master password. Throws [WrongPassword], or [SyncStop] when there's nothing to restore.
     */
    suspend fun restore(master: CharArray) {
        val p = withContext(Dispatchers.IO) { pull(0) } ?: throw SyncStop("No connection")
        val k = p.keys ?: throw SyncStop("This account has no vault on pass.devh.in yet")
        val vk = withContext(Dispatchers.Default) {
            val muk = PwCrypto.deriveKey(master, k.kdf)
            try { PwCrypto.open(muk, PwCrypto.b64d(k.wrappedKey), WRAP_AAD) } catch (e: Exception) { throw WrongPassword() } finally { muk.fill(0) }
        }
        val metaRec = p.records.firstOrNull { it.id == META_ID }
        val f = VaultFile(
            vaultId = k.vaultId, kdf = k.kdf, wrappedKey = k.wrappedKey, rev = 1,
            items = p.records.filter { it.id != META_ID }.map { r -> Record(r.id, 1, r.updated, r.deleted, PwCrypto.b64(r.blob), srev = r.rev, dirty = false) },
            meta = metaRec?.let { PwCrypto.b64(it.blob) }.orEmpty(),
            sync = SyncState(account = account, serverRev = p.rev, metaSrev = metaRec?.rev ?: 0, metaDirty = false),
        )
        PwSession.adopt(f, vk)
        sp.edit().putLong("lastSync", System.currentTimeMillis()).apply()
        _ui.update { it.copy(lastSync = System.currentTimeMillis(), error = null) }
    }

    /** Adds another address to the account (in the browser). */
    fun addAddress(ctx: Context) = scope.launch {
        val r = call("POST", "/api/link-ticket" + dev.sexywallet.BuildConfig.PASS_APP.let { if (it.isEmpty()) "" else "?app=$it" }, ByteArray(0)) ?: return@launch
        val url = json.parseToJsonElement(r.second.decodeToString()).jsonObject["url"]!!.jsonPrimitive.content
        withContext(Dispatchers.Main) {
            PwSession.keepThroughNextLeave()
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun signOut() = scope.launch {
        runCatching { call("POST", "/auth/logout", ByteArray(0)) }
        forget()
    }

    private fun forget() {
        sp.edit().clear().apply()
        _ui.value = Ui()
    }

    suspend fun refreshMe() {
        val r = call("GET", "/api/me", null) ?: return
        val o = json.parseToJsonElement(r.second.decodeToString()).jsonObject
        val emails = o["emails"]!!.jsonArray.map { it.jsonPrimitive.content }
        val quota = o["quota"]?.jsonPrimitive?.longOrNull
        val size = o["size"]?.jsonPrimitive?.long ?: 0
        val store = o["store"]?.jsonPrimitive?.contentOrNull.orEmpty()
        sp.edit().putString("emails", emails.joinToString("\n")).putLong("size", size).putLong("quota", quota ?: -1).putString("store", store)
            .putString("account", o["account"]?.jsonPrimitive?.contentOrNull ?: account).apply()
        _ui.update { it.copy(emails = emails, size = size, quota = quota, store = store) }
    }

    // ---------------------------------------------------------------- the sync

    fun dismissError() = _ui.update { it.copy(error = null, masterChanged = false) }

    suspend fun syncNow() {
        if (token == null || !PwSession.unlocked) return
        running.withLock {
            _ui.update { it.copy(busy = true) }
            try {
                run()
                runCatching {
                    val vk = PwSession.keyCopy()
                    if (vk != null) try {
                        SharedPass.refresh(account, vk) { m, p, b -> call(m, p, b, allowErrors = true)?.takeIf { it.first in 200..299 }?.second }
                    } finally { vk.fill(0) }
                }.onFailure { DebugLog.line("shared collections: ${it.javaClass.simpleName}: ${it.message}") }
                val now = System.currentTimeMillis()
                sp.edit().putLong("lastSync", now).apply()
                _ui.update { it.copy(lastSync = now, error = if (it.error?.startsWith("No connection") == true) null else it.error) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: SyncStop) {
                _ui.update { it.copy(error = e.message) }
            } catch (e: Exception) {
                DebugLog.line("pass sync: ${e.javaClass.simpleName}: ${e.message}")
                _ui.update { it.copy(error = if (e is java.io.IOException) "No connection" else "Sync failed: ${e.message}") }
            } finally {
                _ui.update { it.copy(busy = false) }
                refreshConflicts()
            }
        }
        runCatching { refreshMe() }
    }

    private class SyncStop(msg: String) : Exception(msg)

    private suspend fun run() {
        repeat(4) {
            // which server revision we're at, and for which account
            val (since, vaultId) = PwSession.edit { f, _ ->
                val s = f.sync
                if (s == null || s.account != account) {
                    // first sync with this account: everything here is new to it
                    PwSession.Edit(f.copy(sync = SyncState(account = account), conflicts = emptyList(),
                        items = f.items.map { r -> r.copy(srev = 0, dirty = !r.deleted) })) to (0L to f.vaultId)
                } else PwSession.Edit(null) to (s.serverRev to f.vaultId)
            }
            var pulled = pull(since)
            if (pulled != null && pulled.keys != null && pulled.keys.vaultId != vaultId) {
                if (since != 0L) pulled = pull(0)
                val k = pulled!!.keys!!
                _ui.update { it.copy(merge = MergeOffer(k, pulled.rev, pulled.records)) }
                return
            }
            if (pulled != null) {
                if (pulled.keys == null) markAllForUpload(pulled.rev) else apply(pulled)
            }
            // settings: take newer ones from the vault, put newer local ones in it
            runCatching { PrefSync.reconcile() }
            if (push() != PushResult.Again) return
        }
    }

    private enum class PushResult { Nothing, Done, Again }

    /** Applies what came down. Call with the server's revision and records. */
    private suspend fun apply(p: Pulled) {
        val changedMaster = PwSession.edit { f, vk ->
            val byId = f.items.associateBy { it.id }.toMutableMap()
            val conflicts = f.conflicts.associateBy { it.id }.toMutableMap()
            var sync = f.sync ?: SyncState(account = account)
            var meta = f.meta
            var kdf = f.kdf
            var wrapped = f.wrappedKey
            var masterChanged = false
            val k = p.keys!!
            if (k.wrappedKey != f.wrappedKey && sync.rekeyFrom.isEmpty()) {
                // the master password changed on another device: same vault key, new wrapping
                kdf = k.kdf; wrapped = k.wrappedKey; masterChanged = true
            }
            val rev = f.rev + 1
            var touched = masterChanged
            for (r in p.records) {
                if (r.id == META_ID) {
                    if (sync.metaSrev >= r.rev) continue
                    if (!sync.metaDirty || meta.isEmpty()) {
                        meta = PwCrypto.b64(r.blob); sync = sync.copy(metaSrev = r.rev, metaDirty = false)
                    } else {
                        // both changed folders or the card order: keep the union, send it back up
                        val theirs = runCatching { PwJson.decodeFromString(VaultMeta.serializer(), PwCrypto.openJson(vk, r.blob, META_AAD)) }.getOrNull()
                        val mine = PwSession.decodeMeta(f.copy(meta = meta), vk)
                        meta = PwSession.sealMeta(vk, if (theirs == null) mine else mergeMeta(theirs, mine))
                        sync = sync.copy(metaSrev = r.rev, metaDirty = true)
                    }
                    touched = true
                    continue
                }
                val l = byId[r.id]
                if (l != null && l.srev >= r.rev) continue // already have it (our own push coming back)
                val remote = Record(r.id, rev, r.updated, r.deleted, PwCrypto.b64(r.blob), srev = r.rev, dirty = false)
                touched = true
                if (l == null || !l.dirty) {
                    byId[r.id] = remote; conflicts.remove(r.id); continue
                }
                // changed on both sides
                val mine = PwSession.decodeItem(vk, l)
                val theirs = PwSession.decodeItem(vk, remote)
                when {
                    mine == null && theirs == null -> byId[r.id] = remote                           // both deleted
                    mine != null && theirs != null && same(mine, theirs) -> byId[r.id] = remote
                    theirs == null -> byId[r.id] = l.copy(srev = r.rev)                               // deleted there, edited here: keep the edit
                    mine == null -> { byId[r.id] = remote; conflicts.remove(r.id) }                    // deleted here, edited there: keep the edit
                    else -> conflicts[r.id] = Record(r.id, r.rev, r.updated, r.deleted, PwCrypto.b64(r.blob))
                }
            }
            sync = sync.copy(serverRev = p.rev)
            val nf = f.copy(rev = if (touched) rev else f.rev, items = byId.values.toList(), conflicts = conflicts.values.toList(),
                meta = meta, kdf = kdf, wrappedKey = wrapped, sync = sync)
            PwSession.Edit(nf) to masterChanged
        }
        if (changedMaster) {
            // the fingerprint and PIN wrap the vault key itself, which didn't change: they keep working
            _ui.update { it.copy(masterChanged = true) }
        }
    }

    /** The server has no vault: everything here goes up, keys first. */
    private suspend fun markAllForUpload(serverRev: Long) = PwSession.edit { f, _ ->
        PwSession.Edit(f.copy(
            items = f.items.map { r -> r.copy(srev = 0, dirty = !r.deleted) },
            conflicts = emptyList(),
            sync = (f.sync ?: SyncState(account = account)).copy(serverRev = serverRev, sendKeys = true, metaSrev = 0, metaDirty = true, rekeyFrom = ""),
        )) to Unit
    }

    private class Batch(val vaultId: String, val keys: WireKeys?, val rekey: String?, val records: List<WireRecord>, val localRevs: Map<String, Long>, val meta: String?, val serverRev: Long)

    private suspend fun push(): PushResult {
        val b = PwSession.edit { f, _ ->
            val s = f.sync ?: SyncState(account = account)
            val skip = f.conflicts.map { it.id }.toSet()
            val recs = f.items.filter { it.dirty && it.id !in skip }.map { r ->
                WireRecord(r.id, r.srev, r.updated, r.deleted, if (r.deleted) ByteArray(0) else PwCrypto.b64d(r.blob))
            }.toMutableList()
            val meta = if (s.metaDirty && f.meta.isNotEmpty()) f.meta else null
            if (meta != null) recs += WireRecord(META_ID, s.metaSrev, 0, false, PwCrypto.b64d(meta))
            val keys = if (s.sendKeys || s.rekeyFrom.isNotEmpty()) WireKeys(f.vaultId, f.kdf, f.wrappedKey) else null
            PwSession.Edit(null) to Batch(f.vaultId, keys, s.rekeyFrom.ifEmpty { null }, recs, f.items.associate { it.id to it.rev }, meta, s.serverRev)
        }
        if (b.records.isEmpty() && b.keys == null) return PushResult.Nothing
        val head = buildJsonObject {
            put("vaultId", b.vaultId)
            if (b.keys != null) put("keys", json.encodeToJsonElement(WireKeys.serializer(), b.keys))
            if (b.rekey != null) put("rekey", b.rekey)
        }
        val r = call("POST", "/api/vault", encode("PSP1", head, b.records), allowErrors = true) ?: return PushResult.Nothing
        val (code, body) = r
        val err = runCatching { json.parseToJsonElement(body.decodeToString()).jsonObject }.getOrNull()
        val errCode = err?.get("error")?.jsonPrimitive?.contentOrNull
        when {
            code == 200 -> {}
            code == 409 && errCode == "no_vault" -> { markAllForUpload(b.serverRev); return PushResult.Again }
            code == 409 && errCode == "other_vault" -> return PushResult.Again
            code == 409 && errCode == "keys_changed" -> {
                PwSession.edit { f, _ -> PwSession.Edit(f.copy(sync = f.sync?.copy(rekeyFrom = ""))) to Unit }
                return PushResult.Again
            }
            code == 413 -> throw SyncStop(err?.get("message")?.jsonPrimitive?.contentOrNull ?: "Too large for pass.devh.in")
            else -> throw SyncStop(err?.get("message")?.jsonPrimitive?.contentOrNull ?: "pass.devh.in answered $code")
        }
        val o = err!!
        val rev = o["rev"]!!.jsonPrimitive.long
        val accepted = o["accepted"]!!.jsonArray.associate { it.jsonObject["id"]!!.jsonPrimitive.content to it.jsonObject["rev"]!!.jsonPrimitive.long }
        val conflicts = o["conflicts"]!!.jsonArray.size
        PwSession.edit { f, _ ->
            var s = f.sync ?: SyncState(account = account)
            val items = f.items.map { rec ->
                val ar = accepted[rec.id] ?: return@map rec
                // edited again while the push was out: in step at ar, still dirty
                rec.copy(srev = ar, dirty = rec.dirty && rec.rev != b.localRevs[rec.id])
            }
            accepted[META_ID]?.let { ar -> s = s.copy(metaSrev = ar, metaDirty = s.metaDirty && f.meta != b.meta) }
            if (b.keys != null) s = s.copy(sendKeys = false, rekeyFrom = if (f.wrappedKey == b.keys.wrappedKey) "" else s.rekeyFrom)
            // nobody else wrote in between: we're at the new revision without pulling
            if (rev == b.serverRev + 1) s = s.copy(serverRev = rev)
            PwSession.Edit(f.copy(items = items, sync = s)) to Unit
        }
        o["size"]?.jsonPrimitive?.longOrNull?.let { sz -> _ui.update { it.copy(size = sz) } }
        // someone else wrote meanwhile, or our change clashed: pull and go again
        return if (conflicts > 0 || rev != b.serverRev + 1) PushResult.Again else PushResult.Done
    }

    /** Same content, ignoring bookkeeping that changes on every use. */
    private fun same(a: PwItem, b: PwItem) = norm(a) == norm(b)
    private fun norm(i: PwItem) = i.copy(updated = 0, lastUsed = 0, passkeys = i.passkeys.map { it.copy(counter = 0, lastUsed = 0) })

    private fun mergeMeta(a: VaultMeta, b: VaultMeta) = VaultMeta(
        folders = (a.folders + b.folders).distinctBy { it.lowercase() },
        generated = (a.generated + b.generated).distinctBy { it.password }.sortedByDescending { it.changed }.take(100),
        walletOrder = (a.walletOrder + b.walletOrder).distinct(),
        prefs = (a.prefs.keys + b.prefs.keys).associateWith { k -> listOfNotNull(a.prefs[k], b.prefs[k]).maxBy { it.t } },
    )

    // ---------------------------------------------------------------- conflicts

    private suspend fun refreshConflicts() {
        if (!PwSession.unlocked) return
        val views = runCatching {
            PwSession.edit { f, vk ->
                val byId = f.items.associateBy { it.id }
                PwSession.Edit(null) to f.conflicts.map { c ->
                    ConflictView(c.id, byId[c.id]?.let { PwSession.decodeItem(vk, it) }, PwSession.decodeItem(vk, c), c.deleted)
                }
            }
        }.getOrDefault(emptyList())
        _ui.update { it.copy(conflicts = views) }
    }

    enum class Choice { MINE, THEIRS, BOTH }

    /**
     * Settles a conflict: keep this phone's version (it overwrites the server's), the server's, or both (this
     * phone's becomes a new item called [renameMine]).
     */
    suspend fun resolve(id: String, choice: Choice, renameMine: String = "") {
        PwSession.edit { f, vk ->
            val c = f.conflicts.firstOrNull { it.id == id } ?: return@edit PwSession.Edit(null) to Unit
            val rev = f.rev + 1
            val theirs = Record(c.id, rev, c.updated, c.deleted, c.blob, srev = c.rev, dirty = false)
            val items = f.items.associateBy { it.id }.toMutableMap()
            val mineRec = items[id]
            when (choice) {
                Choice.MINE -> if (mineRec != null) items[id] = mineRec.copy(srev = c.rev, dirty = true, rev = rev)
                Choice.THEIRS -> items[id] = theirs
                Choice.BOTH -> {
                    items[id] = theirs
                    val mine = mineRec?.let { PwSession.decodeItem(vk, it) }
                    val other = PwSession.decodeItem(vk, theirs)
                    if (mine != null) {
                        val taken = other?.passkeys?.map { it.credentialId }?.toSet().orEmpty()
                        val newId = java.util.UUID.randomUUID().toString()
                        val fixed = mine.copy(id = newId, title = renameMine.ifBlank { mine.title + " (this phone)" },
                            passkeys = mine.passkeys.filter { it.credentialId !in taken }, updated = System.currentTimeMillis(),
                            wallet = mine.wallet?.copy(id = newId, title = renameMine.ifBlank { mine.wallet.title + " (this phone)" }))
                        items[fixed.id] = Record(fixed.id, rev, fixed.updated, false, PwSession.sealItem(vk, fixed), srev = 0, dirty = true)
                    }
                }
            }
            PwSession.Edit(f.copy(rev = rev, items = items.values.toList(), conflicts = f.conflicts.filter { it.id != id })) to Unit
        }
        refreshConflicts()
        schedule(0)
    }

    // ---------------------------------------------------------------- another vault on the account

    /**
     * The account has a vault other than this phone's. [MergeMode.MERGE]: this phone joins it, bringing its items
     * along (needs that vault's master password, which becomes the one here). [MergeMode.TAKE_SERVER]: this phone's
     * items are replaced by it. [MergeMode.TAKE_PHONE]: the server's copy is deleted and this phone's uploaded.
     * Throws [WrongPassword].
     */
    suspend fun settleVault(mode: MergeMode, password: CharArray?) {
        val offer = _ui.value.merge ?: return
        if (mode == MergeMode.TAKE_PHONE) {
            call("DELETE", "/api/vault", null) ?: throw SyncStop("No connection")
            _ui.update { it.copy(merge = null) }
            PwSession.edit { f, _ -> PwSession.Edit(f.copy(sync = SyncState(account = account))) to Unit }
            syncNow()
            return
        }
        val rvk = withContext(Dispatchers.Default) {
            val muk = PwCrypto.deriveKey(password!!, offer.keys.kdf)
            try { PwCrypto.open(muk, PwCrypto.b64d(offer.keys.wrappedKey), WRAP_AAD) } catch (e: Exception) { throw WrongPassword() } finally { muk.fill(0) }
        }
        PwSession.edit { f, vk ->
            val rev = f.rev + 1
            val remote = offer.records.filter { it.id != META_ID }.associate { r ->
                r.id to Record(r.id, rev, r.updated, r.deleted, PwCrypto.b64(r.blob), srev = r.rev, dirty = false)
            }.toMutableMap()
            val remoteItems = remote.values.mapNotNull { PwSession.decodeItem(rvk, it) }
            val metaRec = offer.records.firstOrNull { it.id == META_ID }
            val theirMeta = metaRec?.let { runCatching { PwJson.decodeFromString(VaultMeta.serializer(), PwCrypto.openJson(rvk, it.blob, META_AAD)) }.getOrNull() } ?: VaultMeta()
            var meta = theirMeta
            val conflicts = mutableListOf<Record>()
            if (mode == MergeMode.MERGE) {
                val mine = f.items.mapNotNull { PwSession.decodeItem(vk, it) }
                val prints = remoteItems.map { fingerprint(it) }.toSet()
                val byId = remoteItems.associateBy { it.id }
                for (m in mine) {
                    val there = byId[m.id]
                    when {
                        there != null && same(there, m) -> {}
                        there != null -> {
                            // the same item, changed apart: the server's stays, this phone's waits as a conflict
                            conflicts += remote[m.id]!!.let { Record(it.id, it.srev, it.updated, it.deleted, it.blob) }
                            remote[m.id] = Record(m.id, rev, m.updated, false, PwSession.sealItem(rvk, m), srev = 0, dirty = true)
                        }
                        fingerprint(m) in prints -> {}                     // already there under another id
                        else -> remote[m.id] = Record(m.id, rev, m.updated, false, PwSession.sealItem(rvk, m), srev = 0, dirty = true)
                    }
                }
                meta = mergeMeta(theirMeta, PwSession.decodeMeta(f, vk))
            }
            val nf = f.copy(
                vaultId = offer.keys.vaultId, kdf = offer.keys.kdf, wrappedKey = offer.keys.wrappedKey, rev = rev,
                items = remote.values.toList(), conflicts = conflicts,
                meta = PwSession.sealMeta(rvk, meta),
                sync = SyncState(account = account, serverRev = offer.rev, metaSrev = metaRec?.rev ?: 0, metaDirty = meta != theirMeta),
            )
            PwSession.Edit(nf, rvk) to Unit
        }
        password?.fill(' ')
        // the fingerprint and PIN sealed the old vault key
        PwBiometric.disable(app)
        PwSession.clearPin()
        _ui.update { it.copy(merge = null) }
        syncNow()
    }

    /** What makes two items "the same thing" across vaults that gave them different ids. */
    private fun fingerprint(i: PwItem): String = listOf(
        i.kind.name, i.title.trim().lowercase(), i.username.trim().lowercase(), i.password, i.totp.trim(), i.notes.trim(),
        i.uris.map { hostOf(it) ?: it }.sorted().joinToString(","),
        i.wallet?.fields?.filterKeys { !it.startsWith("_") && !it.endsWith("Data") }?.toSortedMap()?.toString().orEmpty(),
    ).joinToString("\u0001")

    // ---------------------------------------------------------------- the wire

    @Serializable
    data class WireKeys(val vaultId: String, val kdf: Kdf, val wrappedKey: String)

    class WireRecord(val id: String, val rev: Long, val updated: Long, val deleted: Boolean, val blob: ByteArray)

    private class Pulled(val rev: Long, val keys: WireKeys?, val full: Boolean, val records: List<WireRecord>)

    private val JSON = "application/json".toMediaType()
    private val OCTETS = "application/octet-stream".toMediaType()

    /** Returns (status, body) or null when signed out. Throws IOException without a connection. */
    private suspend fun call(method: String, path: String, body: ByteArray?, allowErrors: Boolean = false): Pair<Int, ByteArray>? = withContext(Dispatchers.IO) {
        val t = token ?: return@withContext null
        val rb = body?.toRequestBody(if (path == "/api/vault") OCTETS else JSON)
        // PUT with no body isn't allowed by OkHttp; nothing sends one.
        val req = Request.Builder().url(BASE + path).header("Authorization", "Bearer $t").method(method, rb ?: if (method == "POST") ByteArray(0).toRequestBody(JSON) else null).build()
        http.newCall(req).execute().use { r ->
            if (r.code == 401) {
                forget()
                throw SyncStop("Signed out of pass.devh.in. Sign in again to keep syncing.")
            }
            val bytes = r.body?.bytes() ?: ByteArray(0)
            if (!r.isSuccessful && !allowErrors) throw SyncStop("pass.devh.in answered ${r.code}")
            r.code to bytes
        }
    }

    private suspend fun pull(since: Long): Pulled? {
        val (code, body) = call("GET", "/api/vault?since=$since", null) ?: return null
        if (code == 204) return null
        return decode(body)
    }

    private fun encode(magic: String, header: JsonObject, records: List<WireRecord>): ByteArray {
        val bo = ByteArrayOutputStream(records.sumOf { it.blob.size + it.id.length + 23 } + 256)
        val o = DataOutputStream(bo)
        o.write(magic.toByteArray())
        val h = header.toString().toByteArray()
        o.writeInt(h.size); o.write(h)
        o.writeInt(records.size)
        for (r in records) {
            val id = r.id.toByteArray()
            o.writeShort(id.size); o.write(id)
            o.writeLong(r.rev); o.writeLong(r.updated)
            o.writeByte(if (r.deleted) 1 else 0)
            o.writeInt(r.blob.size); o.write(r.blob)
        }
        o.flush()
        return bo.toByteArray()
    }

    private fun decode(b: ByteArray): Pulled {
        val i = DataInputStream(b.inputStream())
        val magic = ByteArray(4).also { i.readFully(it) }
        require(String(magic) == "PSV1") { "not a vault" }
        val h = ByteArray(i.readInt()).also { i.readFully(it) }
        val head = json.parseToJsonElement(String(h)).jsonObject
        val n = i.readInt()
        val recs = ArrayList<WireRecord>(n)
        repeat(n) {
            val id = ByteArray(i.readUnsignedShort()).also { i.readFully(it) }
            val rev = i.readLong(); val updated = i.readLong()
            val deleted = (i.readByte().toInt() and 1) == 1
            val blob = ByteArray(i.readInt()).also { i.readFully(it) }
            recs += WireRecord(String(id), rev, updated, deleted, blob)
        }
        return Pulled(
            rev = head["rev"]?.jsonPrimitive?.long ?: 0,
            keys = head["keys"]?.let { json.decodeFromJsonElement(WireKeys.serializer(), it) },
            full = head["full"]?.jsonPrimitive?.contentOrNull == "true",
            records = recs,
        )
    }
}
