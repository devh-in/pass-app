package dev.sexywallet.ai

import android.content.Context
import dev.sexywallet.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlin.coroutines.coroutineContext

/**
 * LiteRT-LM's native library (the on-device AI runtime) isn't in the APK. It is downloaded on demand from
 * Google's Maven repository: only the arm64 library's bytes are fetched out of the published AAR (HTTP range
 * requests against the zip's index), inflated while hashing, and kept only if it matches the SHA-256 and size
 * recorded at build time from the same AAR the app was compiled against.
 *
 * Loading it with System.load before LiteRT-LM is first used makes LiteRT-LM skip its own loading.
 */
object AiRuntime {
    private const val ENTRY = "jni/arm64-v8a/liblitertlm_jni.so"
    private val version = BuildConfig.LITERTLM_VERSION
    private val url = "https://dl.google.com/android/maven2/com/google/ai/edge/litertlm/litertlm-android/" +
        "$version/litertlm-android-$version.aar"

    /** Download size, roughly: the library's compressed bytes. */
    const val APPROX_DOWNLOAD_MB = 10

    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    @Volatile private var loaded = false

    private fun file(ctx: Context) = File(ctx.noBackupFilesDir, "litertlm/$version/liblitertlm_jni.so")

    fun isInstalled(ctx: Context) = file(ctx).length() == BuildConfig.LITERTLM_SO_SIZE

    /** Loads the runtime into the process. Throws if it hasn't been downloaded. */
    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        val f = file(ctx)
        check(isInstalled(ctx)) { "Download the on-device AI runtime in Settings, AI" }
        System.load(f.absolutePath)
        loaded = true
    }

    fun delete(ctx: Context) {
        file(ctx).parentFile?.parentFile?.deleteRecursively()
    }

    /** Downloads and verifies the runtime. [onProgress] gets 0..1. */
    suspend fun install(ctx: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (isInstalled(ctx)) return@withContext
        val entry = locate()
        val target = file(ctx)
        target.parentFile!!.mkdirs()
        val tmp = File(target.parentFile, "download.tmp")
        val md = MessageDigest.getInstance("SHA-256")

        // the local header's extra field can differ from the central directory's, so ask for some slack
        val end = entry.headerOffset + 30 + entry.nameLength + 1024 + entry.compressedSize
        range(entry.headerOffset, end).use { body ->
            val input = body.byteStream()
            val header = input.readExactly(30)
            check(header.u32(0) == 0x04034b50L) { "Unexpected download" }
            input.skipExactly((header.u16(26) + header.u16(28)).toLong())

            val counted = CountingStream(input, entry.compressedSize) { onProgress(it) }
            val inflated = if (entry.method == 8) InflaterInputStream(counted, Inflater(true), 1 shl 16) else counted
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var written = 0L
                while (written < entry.size) {
                    coroutineContext.ensureActive()
                    val n = inflated.read(buf, 0, minOf(buf.size.toLong(), entry.size - written).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    md.update(buf, 0, n)
                    written += n
                }
            }
        }

        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (tmp.length() != BuildConfig.LITERTLM_SO_SIZE || sha != BuildConfig.LITERTLM_SO_SHA256) {
            tmp.delete()
            error("The downloaded runtime didn't match the expected checksum")
        }
        check(tmp.renameTo(target)) { "Couldn't save the runtime" }
        onProgress(1f)
    }

    // ---------- reading one entry of a remote zip ----------

    private class Entry(val method: Int, val compressedSize: Long, val size: Long, val nameLength: Int, val headerOffset: Long)

    /** Finds [ENTRY] using the zip's end record and central directory, fetched with range requests. */
    private fun locate(): Entry {
        val tail = range(suffix = 65_557).use { it.bytes() }
        var eocd = -1
        for (i in tail.size - 22 downTo 0) if (tail.u32(i) == 0x06054b50L) { eocd = i; break }
        check(eocd >= 0) { "Couldn't read the runtime package" }
        val cdSize = tail.u32(eocd + 12)
        val cdOffset = tail.u32(eocd + 16)

        val cd = range(cdOffset, cdOffset + cdSize - 1).use { it.bytes() }
        var p = 0
        while (p + 46 <= cd.size && cd.u32(p) == 0x02014b50L) {
            val nameLen = cd.u16(p + 28)
            val extraLen = cd.u16(p + 30)
            val commentLen = cd.u16(p + 32)
            val name = String(cd, p + 46, nameLen, Charsets.UTF_8)
            if (name == ENTRY) {
                return Entry(
                    method = cd.u16(p + 10),
                    compressedSize = cd.u32(p + 20),
                    size = cd.u32(p + 24),
                    nameLength = nameLen,
                    headerOffset = cd.u32(p + 42),
                )
            }
            p += 46 + nameLen + extraLen + commentLen
        }
        error("The runtime package has no arm64 library")
    }

    private fun range(from: Long = -1, to: Long = -1, suffix: Int = 0): okhttp3.ResponseBody {
        val header = if (suffix > 0) "bytes=-$suffix" else "bytes=$from-$to"
        val rsp = http.newCall(Request.Builder().url(url).header("Range", header).build()).execute()
        if (rsp.code != 206) {
            rsp.close()
            error("Download server didn't accept the request (${rsp.code})")
        }
        return rsp.body!!
    }

    private fun ByteArray.u16(i: Int) = (this[i].toInt() and 0xFF) or ((this[i + 1].toInt() and 0xFF) shl 8)
    private fun ByteArray.u32(i: Int) = (u16(i).toLong()) or (u16(i + 2).toLong() shl 16)

    private fun InputStream.readExactly(n: Int): ByteArray {
        val b = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = read(b, off, n - off)
            check(r > 0) { "Download ended early" }
            off += r
        }
        return b
    }

    private fun InputStream.skipExactly(n: Long) {
        var left = n
        while (left > 0) {
            val s = skip(left)
            if (s <= 0) { check(read() >= 0) { "Download ended early" }; left-- } else left -= s
        }
    }

    /** Reports how much of the compressed entry has been read. */
    private class CountingStream(private val inner: InputStream, private val total: Long, private val report: (Float) -> Unit) : InputStream() {
        private var count = 0L
        private var lastReported = -1
        override fun read(): Int = inner.read().also { if (it >= 0) bump(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it > 0) bump(it) }
        private fun bump(n: Int) {
            count += n
            val pct = (count * 100 / total).toInt()
            if (pct != lastReported) { lastReported = pct; report(pct / 100f) }
        }
    }
}
