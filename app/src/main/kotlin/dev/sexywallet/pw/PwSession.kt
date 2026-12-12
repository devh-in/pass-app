package dev.sexywallet.pw

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class PwState { NONE, LOCKED, UNLOCKED }

class WrongPassword : Exception("That's not the master password")

/**
 * The open vault, process-wide, so the app, the autofill service and the passkey provider share one unlock.
 * The vault key and the decrypted items live only in memory and are dropped on lock.
 */
object PwSession {
    private lateinit var app: Context
    private val store by lazy { PwStore(app) }
    private val mutex = Mutex()
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(PwState.NONE)
    val state: StateFlow<PwState> = _state.asStateFlow()
    private val _items = MutableStateFlow<List<PwItem>>(emptyList())
    /** Live items (tombstones and trash left out), newest first. */
    val items: StateFlow<List<PwItem>> = _items.asStateFlow()
    private val _trash = MutableStateFlow<List<PwItem>>(emptyList())
    /** Items in the trash, most recently deleted first. */
    val trash: StateFlow<List<PwItem>> = _trash.asStateFlow()
    private val _meta = MutableStateFlow(VaultMeta())
    val meta: StateFlow<VaultMeta> = _meta.asStateFlow()

    /** Every folder: the named ones plus any an item uses, sorted. */
    fun folders(items: List<PwItem> = _items.value, meta: VaultMeta = _meta.value): List<String> =
        (meta.folders + items.map { it.folder }).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }

    const val TRASH_DAYS = 30

    private var vaultKey: ByteArray? = null
    private var file: VaultFile? = null

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        _state.value = if (store.exists()) PwState.LOCKED else PwState.NONE
        PassSync.init(app)
    }

    val unlocked get() = _state.value == PwState.UNLOCKED

    // ---------------------------------------------------------------- settings

    private val sp by lazy { app.getSharedPreferences("pw", Context.MODE_PRIVATE) }
    /** Seconds after leaving the app before the vault locks itself; 0 = as soon as it leaves, -1 = only when the phone restarts. */
    var lockAfter: Int
        get() = sp.getInt("lockAfter", 300)
        set(v) { sp.edit().putInt("lockAfter", v).apply(); touch() }
    var accessibility: Boolean
        get() = sp.getBoolean("a11y", false)
        set(v) { sp.edit().putBoolean("a11y", v).apply() }

    /** Passkeys show in the system sign-in sheet while locked, and one fingerprint there signs in. */
    var quickPasskeys: Boolean
        get() = sp.getBoolean("quickPasskeys", true)
        set(v) {
            sp.edit().putBoolean("quickPasskeys", v).apply()
            if (v) { if (unlocked) PasskeyIndex.write(app, _items.value) } else PasskeyIndex.clear(app)
        }

    /** Seconds before a copied secret is wiped from the clipboard; 0 = never. */
    var clipboardClear: Int
        get() = sp.getInt("clipClear", 60)
        set(v) { sp.edit().putInt("clipClear", v).apply() }
    /** Website icons next to logins (fetched once per site, then cached). */
    var showIcons: Boolean
        get() = sp.getBoolean("icons", true)
        set(v) { sp.edit().putBoolean("icons", v).apply() }
    /** How URIs without their own rule are matched. */
    var defaultMatch: UriMatch
        get() = runCatching { UriMatch.valueOf(sp.getString("match", "DOMAIN")!!) }.getOrDefault(UriMatch.DOMAIN).let { if (it == UriMatch.DEFAULT) UriMatch.DOMAIN else it }
        set(v) { sp.edit().putString("match", v.name).apply() }
    /** After a login is filled, its one-time code goes to the clipboard. */
    var copyTotp: Boolean
        get() = sp.getBoolean("copyTotp", true)
        set(v) { sp.edit().putBoolean("copyTotp", v).apply() }
    /** Offer to save new sign-ins seen by autofill. */
    var askToSave: Boolean
        get() = sp.getBoolean("askSave", true)
        set(v) { sp.edit().putBoolean("askSave", v).apply() }
    /** Sites and apps autofill stays quiet on (hosts or package names). */
    var blocked: Set<String>
        get() = sp.getStringSet("blocked", emptySet())!!.toSet()
        set(v) { sp.edit().putStringSet("blocked", v).apply() }
    /** The generator's last settings. */
    var genOptions: GenOptions
        get() = sp.getString("gen", null)?.let { runCatching { PwJson.decodeFromString(GenOptions.serializer(), it) }.getOrNull() } ?: GenOptions()
        set(v) { sp.edit().putString("gen", PwJson.encodeToString(GenOptions.serializer(), v)).apply() }
    /** Email or domain the username generator last used. */
    var genEmail: String
        get() = sp.getString("genEmail", "")!!
        set(v) { sp.edit().putString("genEmail", v).apply() }

    /** How items are ordered in lists. */
    var sort: String
        get() = sp.getString("sort", "name")!!
        set(v) { sp.edit().putString("sort", v).apply() }

    // ---------------------------------------------------------------- PIN unlock

    /** A PIN wraps the vault key (Argon2id, then AES-GCM). Five wrong tries and it's gone; the master password still works. */
    private var pinMemory: Pair<String, String>? = null   // salt, wrapped — when the PIN lasts only until the app restarts
    val pinSet: Boolean get() = pinMemory != null || sp.contains("pinWrap")
    /** The PIN survives a restart; off means the master password is needed once per app start, like Bitwarden. */
    val pinPersists: Boolean get() = sp.contains("pinWrap")
    var pinFails: Int
        get() = sp.getInt("pinFails", 0)
        private set(v) { sp.edit().putInt("pinFails", v).apply() }
    private fun pinKey(pin: String, salt: ByteArray) = PwCrypto.argon2id(pin.toCharArray(), salt, 32 * 1024, 3, 1)
    private const val PIN_AAD = "sexywallet:pin:v1"

    suspend fun setPin(pin: String, persist: Boolean) = withContext(Dispatchers.Default) {
        val vk = vaultKey ?: error("Locked")
        val salt = PwCrypto.random(16)
        val k = pinKey(pin, salt)
        val wrapped = PwCrypto.b64(PwCrypto.seal(k, vk, PIN_AAD)); k.fill(0)
        clearPin()
        if (persist) sp.edit().putString("pinSalt", PwCrypto.b64(salt)).putString("pinWrap", wrapped).apply()
        else pinMemory = PwCrypto.b64(salt) to wrapped
    }

    fun clearPin() { pinMemory = null; sp.edit().remove("pinSalt").remove("pinWrap").remove("pinFails").apply() }

    class WrongPin(val left: Int) : Exception(if (left > 0) "Wrong PIN · $left ${if (left == 1) "try" else "tries"} left" else "Too many tries. Use your master password")

    suspend fun unlockWithPin(pin: String) = withContext(Dispatchers.Default) {
        val (salt, wrapped) = pinMemory ?: (sp.getString("pinSalt", null) to sp.getString("pinWrap", null)).let { (a, b) -> if (a != null && b != null) a to b else null }
            ?: error("No PIN set")
        val k = pinKey(pin, PwCrypto.b64d(salt))
        val vk = try { PwCrypto.open(k, PwCrypto.b64d(wrapped), PIN_AAD) } catch (e: Exception) {
            val left = 5 - (pinFails + 1)
            if (left <= 0) clearPin() else pinFails += 1
            throw WrongPin(left.coerceAtLeast(0))
        } finally { k.fill(0) }
        pinFails = 0
        mutex.withLock { open(store.read() ?: error("Vault file is unreadable"), vk) }
        withContext(Dispatchers.Main) { touch() }
    }

    /** Keeps the locked-sheet list in step with the vault. */
    private fun reindex() { if (quickPasskeys) PasskeyIndex.write(app, _items.value) }

    private val lockTask = Runnable { lock() }

    /** The app is on screen: nothing locks while someone is using it (say, typing a new entry). */
    private var foreground = false
    /** One trip out that shouldn't lock: a file picker or a system settings page the vault itself opened. */
    private var keepOnce = false

    fun keepThroughNextLeave() { keepOnce = true }

    /** Called by the app as it comes and goes; the countdown only runs while it's away. */
    fun foreground(on: Boolean) {
        foreground = on
        main.removeCallbacks(lockTask)
        if (on) { keepOnce = false; return }
        if (!unlocked || lockAfter < 0) return
        val secs = if (keepOnce) maxOf(lockAfter, 600) else lockAfter
        keepOnce = false
        if (secs == 0) lock() else main.postDelayed(lockTask, secs * 1000L)
    }

    /** Something used the vault from outside the app (autofill, passkeys): restart the countdown. */
    fun touch() {
        main.removeCallbacks(lockTask)
        if (unlocked && !foreground && lockAfter >= 0) main.postDelayed(lockTask, lockAfter.coerceAtLeast(15) * 1000L)
    }

    // ---------------------------------------------------------------- lifecycle

    suspend fun create(master: CharArray) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val kdf = Kdf(salt = PwCrypto.b64(PwCrypto.random(16)))
            val muk = PwCrypto.deriveKey(master, kdf)
            val vk = PwCrypto.random(32)
            val f = VaultFile(kdf = kdf, wrappedKey = PwCrypto.b64(PwCrypto.seal(muk, vk, WRAP_AAD)))
            muk.fill(0)
            store.write(f)
            file = f; vaultKey = vk; _items.value = emptyList()
            _state.value = PwState.UNLOCKED
        }
        touch()
    }

    /** Takes [f] (a vault fetched from pass.devh.in, already opened with [vk]) as this phone's vault. Only when there is none. */
    internal suspend fun adopt(f: VaultFile, vk: ByteArray) {
        withContext(Dispatchers.Default) {
            mutex.withLock {
                check(!store.exists()) { "This phone already has a vault" }
                store.write(f)
                open(f, vk)
            }
        }
        withContext(Dispatchers.Main) { touch() }
    }

    suspend fun unlock(master: CharArray) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val f = store.read() ?: error("Vault file is unreadable")
            val muk = PwCrypto.deriveKey(master, f.kdf)
            val vk = try { PwCrypto.open(muk, PwCrypto.b64d(f.wrappedKey), WRAP_AAD) } catch (e: Exception) { throw WrongPassword() } finally { muk.fill(0) }
            open(f, vk)
        }
        withContext(Dispatchers.Main) { touch() }
    }

    /** Decrypts everything under [vk], empties trash older than [TRASH_DAYS], and opens the session. Call under [mutex]. */
    private fun open(f0: VaultFile, vk: ByteArray) {
        var f = f0
        val all = decodeItems(f, vk)
        val cutoff = System.currentTimeMillis() - TRASH_DAYS * 86_400_000L
        val expired = all.filter { it.trashed && it.deletedAt < cutoff }.map { it.id }.toSet()
        if (expired.isNotEmpty()) {
            val rev = f.rev + 1
            f = f.copy(rev = rev, items = f.items.map { if (it.id in expired) tombstone(it, rev) else it })
            store.write(f)
        }
        file = f; vaultKey = vk
        _meta.value = decodeMeta(f, vk)
        publish(all.filter { it.id !in expired })
        _state.value = PwState.UNLOCKED
        reindex()
        changed()
    }

    internal fun decodeItem(vk: ByteArray, r: Record): PwItem? =
        if (r.deleted || r.blob.isEmpty() || r.id == META_ID) null
        else runCatching { PwJson.decodeFromString(PwItem.serializer(), PwCrypto.openJson(vk, PwCrypto.b64d(r.blob), itemAad(r.id))) }.getOrNull()

    internal fun sealItem(vk: ByteArray, it: PwItem): String =
        PwCrypto.b64(PwCrypto.sealJson(vk, PwJson.encodeToString(PwItem.serializer(), it), itemAad(it.id)))

    internal fun decodeMeta(f: VaultFile, vk: ByteArray): VaultMeta = if (f.meta.isEmpty()) VaultMeta() else runCatching {
        PwJson.decodeFromString(VaultMeta.serializer(), PwCrypto.openJson(vk, PwCrypto.b64d(f.meta), META_AAD))
    }.getOrDefault(VaultMeta())

    internal fun sealMeta(vk: ByteArray, m: VaultMeta): String =
        PwCrypto.b64(PwCrypto.sealJson(vk, PwJson.encodeToString(VaultMeta.serializer(), m), META_AAD))

    private fun decodeItems(f: VaultFile, vk: ByteArray): List<PwItem> = f.items.mapNotNull { decodeItem(vk, it) }

    /** A deletion that remembers where the server was, so it syncs as a change. */
    private fun tombstone(r: Record, rev: Long) = Record(r.id, rev, System.currentTimeMillis(), true, "", srev = r.srev, dirty = true)

    // ---------------------------------------------------------------- for sync

    /** Told after every change to the vault file (sync schedules a push). */
    @Volatile var onChange: (() -> Unit)? = null
    private fun changed() { onChange?.invoke() }

    /** The open file, for reading sync state. */
    internal val current: VaultFile? get() = file

    class Edit(val file: VaultFile?, val key: ByteArray? = null)

    /**
     * Runs [block] on the open vault under the vault lock. A returned file is written and the session reloaded from
     * it (with a new vault key, when the vault was swapped for the server's).
     */
    internal suspend fun <T> edit(block: suspend (VaultFile, ByteArray) -> Pair<Edit, T>): T = withContext(Dispatchers.Default) {
        mutex.withLock {
            val f = file ?: error("Locked")
            val vk = vaultKey ?: error("Locked")
            val (e, r) = block(f, vk)
            val nf = e.file
            if (nf != null) {
                store.write(nf)
                val nk = e.key ?: vk
                if (e.key != null && !e.key.contentEquals(vk)) vk.fill(0)
                file = nf; vaultKey = nk
                _meta.value = decodeMeta(nf, nk)
                publish(decodeItems(nf, nk))
                reindex()
            }
            r
        }
    }

    /** Splits the decrypted list into live items and trash. */
    private fun publish(all: Collection<PwItem>) {
        _items.value = all.filter { !it.trashed }.sortedByDescending { it.updated }
        _trash.value = all.filter { it.trashed }.sortedByDescending { it.deletedAt }
    }

    /** Checks [master] without changing state (for re-prompts and settings). */
    suspend fun verify(master: CharArray): Boolean = withContext(Dispatchers.Default) {
        val f = store.read() ?: return@withContext false
        val muk = PwCrypto.deriveKey(master, f.kdf)
        runCatching { PwCrypto.open(muk, PwCrypto.b64d(f.wrappedKey), WRAP_AAD) }.isSuccess.also { muk.fill(0) }
    }

    fun lock() {
        main.removeCallbacks(lockTask)
        vaultKey?.fill(0); vaultKey = null; file = null
        _items.value = emptyList(); _trash.value = emptyList(); _meta.value = VaultMeta()
        SharedPass.clear()
        if (::app.isInitialized) _state.value = if (store.exists()) PwState.LOCKED else PwState.NONE
    }

    suspend fun changeMaster(old: CharArray, new: CharArray) = withContext(Dispatchers.Default) {
        if (!verify(old)) throw WrongPassword()
        mutex.withLock {
            val f = file ?: error("Locked")
            val vk = vaultKey ?: error("Locked")
            val kdf = Kdf(salt = PwCrypto.b64(PwCrypto.random(16)))
            val muk = PwCrypto.deriveKey(new, kdf)
            // the server has to hear about it, with proof of the key it holds now
            val sync = f.sync?.let { it.copy(rekeyFrom = it.rekeyFrom.ifEmpty { f.wrappedKey }) }
            val nf = f.copy(kdf = kdf, wrappedKey = PwCrypto.b64(PwCrypto.seal(muk, vk, WRAP_AAD)), rev = f.rev + 1, sync = sync)
            muk.fill(0)
            store.write(nf); file = nf
        }
        changed()
    }

    /** Deletes the vault entirely. */
    fun wipe() {
        lock(); store.delete(); PwBiometric.disable(app); PasskeyIndex.clear(app); clearPin(); _state.value = PwState.NONE
    }

    // ---------------------------------------------------------------- edits

    suspend fun upsert(vararg items: PwItem) = upsertAll(items.toList())

    suspend fun upsertAll(all: List<PwItem>) = withContext(Dispatchers.Default) {
        // Items of shared collections go back to their collection, not to this vault.
        val (shared, items) = all.partition { SharedPass.isShared(it.id) }
        for (s in shared) SharedPass.save(s)
        if (items.isEmpty()) return@withContext
        mutex.withLock {
            val f = file ?: error("Locked")
            val vk = vaultKey ?: error("Locked")
            val rev = f.rev + 1
            val byId = f.items.associateBy { it.id }.toMutableMap()
            val now = System.currentTimeMillis()
            val live = (_items.value + _trash.value).associateBy { it.id }.toMutableMap()
            for (raw in items) {
                val old = live[raw.id]
                val changed = old != null && old.password != raw.password
                val hist = if (changed && old!!.password.isNotEmpty()) (listOf(PwHistory(old.password, now)) + raw.history).distinctBy { it.password }.take(10) else raw.history
                val it = raw.copy(history = hist, passwordChanged = if (changed) now else raw.passwordChanged)
                live[it.id] = it
                byId[it.id] = Record(it.id, rev, it.updated, false, sealItem(vk, it), srev = byId[it.id]?.srev ?: 0, dirty = true)
            }
            val nf = f.copy(rev = rev, items = byId.values.toList())
            store.write(nf); file = nf
            publish(live.values)
            reindex()
        }
        changed()
        withContext(Dispatchers.Main) { touch() }
    }

    /** Gone for good: the record becomes a tombstone. */
    suspend fun delete(id: String) = if (SharedPass.isShared(id)) SharedPass.delete(id) else purge(listOf(id))

    suspend fun purge(ids: Collection<String>) = withContext(Dispatchers.Default) {
        val set = ids.toSet()
        mutex.withLock {
            val f = file ?: error("Locked")
            val rev = f.rev + 1
            val nf = f.copy(rev = rev, items = f.items.map { if (it.id in set) tombstone(it, rev) else it })
            store.write(nf); file = nf
            publish((_items.value + _trash.value).filter { it.id !in set })
            reindex()
        }
        changed()
    }

    /** To the trash: out of lists, autofill and passkeys, restorable for [TRASH_DAYS] days. */
    suspend fun moveToTrash(vararg ids: String) {
        ids.filter { SharedPass.isShared(it) }.forEach { SharedPass.delete(it) }
        val now = System.currentTimeMillis()
        upsertAll(_items.value.filter { it.id in ids }.map { it.copy(deletedAt = now) })
    }

    suspend fun restore(vararg ids: String) = upsertAll(_trash.value.filter { it.id in ids }.map { it.copy(deletedAt = 0, updated = System.currentTimeMillis()) })

    suspend fun emptyTrash() = purge(_trash.value.map { it.id })

    /** A copy with a new id, "– copy" on the name and no passkeys (those can't be shared between entries). */
    suspend fun clone(item: PwItem): PwItem {
        val now = System.currentTimeMillis()
        val c = item.copy(id = java.util.UUID.randomUUID().toString(), title = item.title + " – copy", passkeys = emptyList(),
            created = now, updated = now, lastUsed = 0, history = emptyList(), favorite = false, passwordChanged = 0)
        upsert(c); return c
    }

    // ---------------------------------------------------------------- folders and vault data

    /** Changes the synced meta (marks it for upload); nothing when [f] returns the same. */
    internal suspend fun updateMeta(f: (VaultMeta) -> VaultMeta) {
        if (!unlocked) return
        val m = f(_meta.value)
        if (m != _meta.value) writeMeta(m)
    }

    private suspend fun writeMeta(m: VaultMeta) = withContext(Dispatchers.Default) {
        mutex.withLock {
            val f = file ?: error("Locked")
            val vk = vaultKey ?: error("Locked")
            val nf = f.copy(rev = f.rev + 1, meta = sealMeta(vk, m), sync = f.sync?.copy(metaDirty = true))
            store.write(nf); file = nf; _meta.value = m
        }
        changed()
    }

    suspend fun addFolder(name: String) {
        val n = name.trim(); if (n.isEmpty() || folders().any { it.equals(n, true) }) return
        writeMeta(_meta.value.copy(folders = _meta.value.folders + n))
    }

    /** Renames a folder and moves its items along. */
    suspend fun renameFolder(old: String, new: String) {
        val n = new.trim(); if (n.isEmpty() || n == old) return
        writeMeta(_meta.value.copy(folders = (_meta.value.folders.filter { !it.equals(old, true) } + n).distinctBy { it.lowercase() }))
        upsertAll((_items.value + _trash.value).filter { it.folder.equals(old, true) }.map { it.copy(folder = n) })
    }

    /** Deletes a folder; its items stay, with no folder. */
    suspend fun deleteFolder(name: String) {
        writeMeta(_meta.value.copy(folders = _meta.value.folders.filter { !it.equals(name, true) }))
        upsertAll((_items.value + _trash.value).filter { it.folder.equals(name, true) }.map { it.copy(folder = "") })
    }

    suspend fun moveToFolder(ids: Collection<String>, folder: String) {
        if (folder.isNotBlank()) addFolder(folder)
        upsertAll(_items.value.filter { it.id in ids }.map { it.copy(folder = folder.trim()) })
    }

    /** Remembers a generated password (last 100), like Bitwarden's generator history. */
    suspend fun remember(generated: String) {
        if (!unlocked || generated.isBlank()) return
        val g = (listOf(PwHistory(generated, System.currentTimeMillis())) + _meta.value.generated).distinctBy { it.password }.take(100)
        writeMeta(_meta.value.copy(generated = g))
    }

    suspend fun clearGenerated() = writeMeta(_meta.value.copy(generated = emptyList()))

    suspend fun setWalletOrder(ids: List<String>) { if (ids != _meta.value.walletOrder) writeMeta(_meta.value.copy(walletOrder = ids)) }

    /** Marks an item as just used (sorts it up in autofill suggestions). Not a content change, so no history. */
    suspend fun used(id: String) {
        val it = _items.value.firstOrNull { x -> x.id == id } ?: return
        upsert(it.copy(lastUsed = System.currentTimeMillis()))
        if (copyTotp && it.totp.isNotBlank()) Totp.parse(it.totp)?.let { t ->
            withContext(Dispatchers.Main) { PwClipboard.copy(app, "One-time code", t.code(), sensitive = true, toast = true) }
        }
    }

    fun get(id: String) = _items.value.firstOrNull { it.id == id } ?: _trash.value.firstOrNull { it.id == id } ?: SharedPass.get(id)

    /** What autofill offers: own items, then the shared collections' (read-only). */
    fun fillable(): List<PwItem> = _items.value + SharedPass.items.value

    /** A copy of the vault key while unlocked (for sealing the sharing key pair). */
    internal fun keyCopy(): ByteArray? = vaultKey?.copyOf()

    /** The encrypted vault file as is, for an offline backup (only the master password opens it). */
    fun rawVault(): ByteArray = store.raw()

    /** Replace the vault with a backup file. The backup's own master password is then the one to use. */
    fun restore(bytes: ByteArray) {
        val v = PwJson.decodeFromString(VaultFile.serializer(), String(bytes))
        lock(); store.write(v); PwBiometric.disable(app); PasskeyIndex.clear(app); clearPin(); _state.value = PwState.LOCKED
    }
}
