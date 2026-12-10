package dev.sexywallet.ui.pw

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import dev.sexywallet.pw.PwSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Website icons, as Bitwarden shows them: fetched once per site from Bitwarden's icon service, kept on disk for a
 * month. A site with no icon is remembered too, so it isn't asked again. Only the host name is sent.
 */
object Favicons {
    private val mem = LruCache<String, ImageBitmap>(256)
    private val miss = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val http by lazy { OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).build() }
    private val locks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private const val TTL = 30L * 86_400_000L

    fun cached(host: String): ImageBitmap? = mem.get(host)

    suspend fun load(ctx: Context, host: String): ImageBitmap? {
        if (host.isBlank() || '.' !in host || host in miss) return null
        mem.get(host)?.let { return it }
        return locks.getOrPut(host) { Mutex() }.withLock {
            mem.get(host)?.let { return@withLock it }
            withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "favicons").apply { mkdirs() }
                val f = File(dir, host.replace(Regex("[^a-z0-9.-]"), "_") + ".png")
                val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < TTL
                val bytes = if (fresh) f.readBytes() else runCatching {
                    http.newCall(Request.Builder().url("https://icons.bitwarden.net/$host/icon.png").build()).execute().use { r ->
                        if (r.isSuccessful) r.body!!.bytes() else ByteArray(0)
                    }
                }.getOrNull()?.also { runCatching { f.writeBytes(it) } }
                val bmp = bytes?.takeIf { it.isNotEmpty() }?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
                    // Bitwarden's "no icon" placeholder is a tiny grey glyph; anything under 16px reads as noise next to a monogram
                    ?.takeIf { it.width >= 16 }
                if (bmp == null) { miss += host; null } else bmp.asImageBitmap().also { mem.put(host, it) }
            }
        }
    }

    fun clear(ctx: Context) { mem.evictAll(); miss.clear(); File(ctx.cacheDir, "favicons").deleteRecursively() }
}

@Composable
fun rememberFavicon(host: String?): ImageBitmap? {
    val ctx = LocalContext.current
    val on = PwSession.showIcons
    val icon by produceState(host?.let { Favicons.cached(it) }, host, on) {
        value = if (host == null || !on) null else Favicons.load(ctx, host)
    }
    return icon
}
