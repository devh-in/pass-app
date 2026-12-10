package dev.sexywallet.pw

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Bitwarden's vault health reports, worked out on the phone: weak, reused, exposed, unsecured sites, missing 2FA codes, old. */
data class Health(
    val weak: List<PwItem>,
    val reused: Map<String, List<PwItem>>,   // password → the logins sharing it
    val unsecured: List<PwItem>,
    val old: List<PwItem>,
    val total: Int,
) {
    val reusedItems: List<PwItem> get() = reused.values.flatten().distinctBy { it.id }
    val issues: Int get() = (weak + reusedItems + unsecured).distinctBy { it.id }.size
    /** 0..100: share of logins with no weak, reused or unsecured problem. */
    val score: Int get() = if (total == 0) 100 else ((total - issues) * 100 / total)
}

object PwHealth {
    private const val YEAR = 365L * 86_400_000L

    fun of(items: List<PwItem>): Health {
        val logins = items.filter { it.kind == PwKind.LOGIN && it.password.isNotEmpty() && !it.trashed }
        return Health(
            weak = logins.filter { PwGenerator.strength(it.password) <= 1 },
            reused = logins.groupBy { it.password }.filter { it.value.size > 1 },
            unsecured = logins.filter { l -> l.uris.any { it.trim().startsWith("http://", true) } },
            old = logins.filter { val t = it.passwordChanged.takeIf { c -> c > 0 } ?: it.created; System.currentTimeMillis() - t > YEAR },
            total = logins.size,
        )
    }

    // ---------------------------------------------------------------- exposed (Have I Been Pwned, k-anonymity)

    private val http by lazy { OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build() }
    /** SHA-1 → times seen in breaches; survives for the process so a second look is instant. */
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02X".format(it) }

    /**
     * How often each login's password appears in known breaches. Only the first five hex characters of each
     * password's SHA-1 leave the phone; the match happens here. Returns item id → count (> 0 only).
     */
    suspend fun exposed(items: List<PwItem>, onProgress: (Int, Int) -> Unit = { _, _ -> }): Map<String, Int> = withContext(Dispatchers.IO) {
        val logins = items.filter { it.kind == PwKind.LOGIN && it.password.isNotEmpty() && !it.trashed }
        val byHash = logins.groupBy { sha1(it.password) }
        val gate = Semaphore(6)
        var done = 0
        coroutineScope {
            byHash.keys.map { h ->
                async {
                    gate.withPermit {
                        if (!seen.containsKey(h)) {
                            val body = http.newCall(Request.Builder().url("https://api.pwnedpasswords.com/range/${h.take(5)}")
                                .header("Add-Padding", "true").build()).execute().use { r -> if (r.isSuccessful) r.body!!.string() else error("HTTP ${r.code}") }
                            val tail = h.drop(5)
                            seen[h] = body.lineSequence().firstOrNull { it.startsWith(tail, true) }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
                        }
                        synchronized(this@PwHealth) { done++; onProgress(done, byHash.size) }
                    }
                }
            }.awaitAll()
        }
        byHash.flatMap { (h, list) -> list.map { it.id to (seen[h] ?: 0) } }.filter { it.second > 0 }.toMap()
    }
}
