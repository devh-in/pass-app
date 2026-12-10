package dev.sexywallet.pw

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.util.concurrent.ConcurrentHashMap

/**
 * App settings that follow the person to their other phones, inside the vault's (encrypted) meta: AI (mode, cloud
 * endpoint, key and model), app settings, vault preferences, QR engine, celebrations, Quick Pay, Kotak inbox.
 * Each setting carries when it changed here; the newer one wins, setting by setting.
 *
 * Not synced, on purpose: this phone's lock clock, fingerprint unlock, the pass.devh.in sign-in, and Aadhaar's
 * UIDAI tokens (a refresh token used on two phones logs one of them out). Bank sign-ins already travel inside
 * their wallet items.
 */
object PrefSync {
    private val STORES: Map<String, (String) -> Boolean> = mapOf(
        "ai" to { k -> !k.startsWith("dl_") },   // download ids are this phone's
        "settings" to { _ -> true },
        "pw" to { _ -> true },
        "qr" to { _ -> true },
        "celebrate" to { _ -> true },
        "quickpay" to { _ -> true },
        "kotak_inbox" to { _ -> true },
    )

    private lateinit var app: Context
    private val stamps: SharedPreferences by lazy { app.getSharedPreferences("prefsync", Context.MODE_PRIVATE) }
    // SharedPreferences keeps listeners weakly
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()
    /** Values just written from the vault, so their change events aren't taken for local edits. */
    private val applied = ConcurrentHashMap<String, String>()

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        for ((name, ok) in STORES) {
            val sp = app.getSharedPreferences(name, Context.MODE_PRIVATE)
            val l = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
                if (key == null || !ok(key)) return@OnSharedPreferenceChangeListener
                val full = "$name/$key"
                val now = encode(p.all[key])
                if (applied.remove(full) == now?.let { "${it.first}:${it.second}" } ?: "x:") return@OnSharedPreferenceChangeListener
                stamps.edit().putLong(full, System.currentTimeMillis()).apply()
                PassSync.schedule(4000)
            }
            sp.registerOnSharedPreferenceChangeListener(l)
            listeners += l
        }
    }

    private fun encode(v: Any?): Pair<String, String>? = when (v) {
        is String -> "s" to v
        is Boolean -> "b" to v.toString()
        is Int -> "i" to v.toString()
        is Long -> "l" to v.toString()
        is Float -> "f" to v.toString()
        is Set<*> -> "ss" to PwJson.encodeToString(ListSerializer(String.serializer()), v.filterIsInstance<String>().sorted())
        else -> null
    }

    private fun write(e: SharedPreferences.Editor, key: String, p: SyncedPref) {
        runCatching {
            when (p.type) {
                "s" -> e.putString(key, p.v)
                "b" -> e.putBoolean(key, p.v.toBoolean())
                "i" -> e.putInt(key, p.v.toInt())
                "l" -> e.putLong(key, p.v.toLong())
                "f" -> e.putFloat(key, p.v.toFloat())
                "ss" -> e.putStringSet(key, PwJson.decodeFromString(ListSerializer(String.serializer()), p.v).toSet())
                else -> e.remove(key)
            }
        }
    }

    /** Merges this phone's settings with the vault's. Needs the vault unlocked; called by every sync. */
    suspend fun reconcile() {
        if (!::app.isInitialized || !PwSession.unlocked) return
        PwSession.updateMeta { meta ->
            val out = meta.prefs.toMutableMap()
            for ((name, ok) in STORES) {
                val sp = app.getSharedPreferences(name, Context.MODE_PRIVATE)
                val local = sp.all.filterKeys(ok)
                val edit = sp.edit()
                var wrote = false
                val keys = local.keys + out.keys.filter { it.startsWith("$name/") }.map { it.removePrefix("$name/") } +
                    stamps.all.keys.filter { it.startsWith("$name/") }.map { it.removePrefix("$name/") }
                for (key in keys.toSet().filter(ok)) {
                    val full = "$name/$key"
                    // a value that was here before syncing started counts as older than anything synced
                    val lt = stamps.getLong(full, if (key in local) 1 else 0)
                    val remote = out[full]
                    val rt = remote?.t ?: -1
                    if (lt > rt) {
                        val e = encode(local[key])
                        out[full] = if (e == null) SyncedPref("x", "", lt) else SyncedPref(e.first, e.second, lt)
                    } else if (remote != null && rt > lt) {
                        val cur = encode(local[key])
                        val same = (cur == null && remote.type == "x") || (cur != null && cur.first == remote.type && cur.second == remote.v)
                        if (!same) {
                            applied[full] = "${remote.type}:${remote.v}".let { if (remote.type == "x") "x:" else it }
                            write(edit, key, remote)
                            wrote = true
                        }
                        stamps.edit().putLong(full, rt).apply()
                    }
                }
                if (wrote) edit.apply()
            }
            meta.copy(prefs = out)
        }
    }
}
