package dev.sexywallet

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.sexywallet.data.Demo
import dev.sexywallet.data.Prefs
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.PwState
import dev.sexywallet.pw.WalletBridge
import dev.sexywallet.data.Settings
import dev.sexywallet.data.Vault
import dev.sexywallet.data.WalletItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WalletViewModel(app: Application) : AndroidViewModel(app) {
    private val vault = Vault(app)
    private val prefs = Prefs(app)

    private val _settings = MutableStateFlow(prefs.load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    /**
     * Your own items live in the one encrypted vault ([PwSession]) next to passwords, codes and passkeys; this is
     * the wallet's view of them, in card-stack order. Edits made here update it straight away and are sealed
     * into the vault right after. Empty while the vault is locked.
     */
    private val _items = MutableStateFlow<List<WalletItem>>(emptyList())
    // demo items, in memory only
    private val _demo = MutableStateFlow(Demo.items)

    /** What the wallet shows: the demo set in demo mode, otherwise your own items. */
    val items: StateFlow<List<WalletItem>> = combine(_settings, _items, _demo) { s, real, demo -> if (s.demo) demo else real }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val active get() = if (_settings.value.demo) _demo else _items
    /** Ids whose save hasn't reached the vault yet, so a stale vault emission doesn't undo a fresh edit. */
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, WalletItem>()

    /** Everything is encrypted now, so nothing waits on the old storage-encryption switch. */
    fun needsEncryptionFor(item: WalletItem) = false

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()
    fun consumeToast() { _toast.value = null }

    init {
        PwSession.init(app)
        viewModelScope.launch {
            PwSession.state.collect { st ->
                if (st == PwState.UNLOCKED) { migrate(); _loaded.value = true }
                else { _loaded.value = st == PwState.NONE; inFlight.clear() }
            }
        }
        // the vault's wallet entries, in stack order
        viewModelScope.launch {
            combine(PwSession.items, PwSession.meta) { list, meta -> list to meta.walletOrder }.collect { (list, order) ->
                val rank = order.withIndex().associate { it.value to it.index }
                val fromVault = list.mapNotNull { it.wallet }
                    .sortedWith(compareBy<WalletItem> { rank[it.id] ?: Int.MAX_VALUE }.thenBy { it.createdAt })
                // keep edits that are still on their way in
                val merged = fromVault.map { w -> inFlight[w.id] ?: w } + inFlight.values.filter { f -> fromVault.none { it.id == f.id } }
                _items.value = merged
            }
        }
    }

    /**
     * First unlock after the update: the old wallet file (vault.bin) moves into the encrypted vault and is removed,
     * and cards typed into the password manager join the card stack.
     */
    private suspend fun migrate() {
        val old = withContext(Dispatchers.IO) { runCatching { vault.load() }.getOrElse { e -> _toast.value = "Could not read old wallet items: ${e.message}"; null } }
        val have = PwSession.items.value.associateBy { it.id }
        val moved = old.orEmpty().filter { it.id !in have }.map { WalletBridge.toPw(it, null) }
        val cards = (PwSession.items.value + PwSession.trash.value).filter { it.kind == PwKind.CARD && it.wallet == null }.map(WalletBridge::legacyCard)
        runCatching {
            if (moved.isNotEmpty() || cards.isNotEmpty()) PwSession.upsertAll(moved + cards)
            if (old != null && old.isNotEmpty() && PwSession.meta.value.walletOrder.isEmpty()) PwSession.setWalletOrder(old.map { it.id })
            if (old != null) withContext(Dispatchers.IO) { vault.delete() }
            if (moved.isNotEmpty()) _toast.value = "Moved ${moved.size} wallet item${if (moved.size == 1) "" else "s"} into your encrypted vault"
        }.onFailure { _toast.value = "Couldn't move wallet items: ${it.message}" }
    }

    private fun save(items: List<WalletItem>) {
        if (_settings.value.demo || items.isEmpty()) return
        items.forEach { inFlight[it.id] = it }
        viewModelScope.launch {
            runCatching {
                val have = (PwSession.items.value + PwSession.trash.value).associateBy { it.id }
                PwSession.upsertAll(items.map { WalletBridge.toPw(it, have[it.id]) })
            }.onFailure { _toast.value = if (PwSession.unlocked) "Couldn't save: ${it.message}" else null }
            items.forEach { inFlight.remove(it.id, it) }
        }
    }

    private fun saveOrder() {
        if (_settings.value.demo) return
        val ids = _items.value.map { it.id }
        viewModelScope.launch { runCatching { PwSession.setWalletOrder(ids) } }
    }

    fun updateSettings(transform: (Settings) -> Settings) {
        val old = _settings.value
        var new = transform(old)
        _settings.value = new
        prefs.save(new)
    }

    fun upsert(item: WalletItem) {
        active.update { list ->
            if (list.any { it.id == item.id }) list.map { if (it.id == item.id) item else it } else list + item
        }
        save(listOf(item))
        if (!_settings.value.demo && PwSession.meta.value.walletOrder.none { it == item.id }) saveOrder()
    }

    /** Turns storage encryption on, then saves. Used when an Aadhaar or card needs it. */
    fun enableEncryptionAndSave(item: WalletItem) {
        updateSettings { it.copy(encrypt = true) }
        upsert(item)
    }

    /** To the vault's trash: restorable for 30 days, from Trash in the vault. */
    fun delete(id: String) {
        active.update { list -> list.filterNot { it.id == id } }
        inFlight.remove(id)
        if (!_settings.value.demo) viewModelScope.launch {
            runCatching { PwSession.moveToTrash(id) }.onSuccess { _toast.value = "Moved to trash · restore it from Vault → Trash" }
        }
    }

    /**
     * New order for the items currently shown (maybe a filtered subset). They keep the slots
     * they already occupy in the full list, in the new sequence.
     */
    fun reorder(shownIds: List<String>) {
        active.update { list ->
            val set = shownIds.toSet()
            val byId = list.associateBy { it.id }
            val queue = ArrayDeque(shownIds.mapNotNull { byId[it] })
            list.map { if (it.id in set) queue.removeFirst() else it }
        }
        saveOrder()
    }

    fun export(uri: Uri, password: String) = viewModelScope.launch {
        _toast.value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = vault.exportBackup(_items.value, password)
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                "Exported ${_items.value.size} items"
            }.getOrElse { "Export failed: ${it.message}" }
        }
    }

    private fun read(uri: Uri) = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }

    suspend fun needsPassword(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching { vault.isProtectedBackup(read(uri)) }.getOrDefault(false)
    }

    fun import(uri: Uri, password: String) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) { runCatching { vault.importBackup(read(uri), password) } }
        result.onSuccess { incoming ->
            val ids = incoming.map { it.id }.toSet()
            _items.update { list -> list.filterNot { it.id in ids } + incoming }
            save(incoming); saveOrder()
            _toast.value = "Imported ${incoming.size} items"
        }.onFailure { _toast.value = "Import failed: ${it.message}" }
    }
}
