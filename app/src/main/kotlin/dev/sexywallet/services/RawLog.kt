package dev.sexywallet.services

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Every API exchange with one bank, in plaintext (Kotak's sealed bodies decrypted): the last 120 in memory for the
 * in-app viewer, and appended to files/<name>_raw.jsonl (rotated at 4 MB), readable with
 * `adb exec-out run-as dev.sexywallet cat files/<name>_raw.jsonl`.
 */
class RawLog(val name: String) {
    data class Entry(val at: Long, val method: String, val path: String, val code: Int, val request: String, val response: String)

    val entries = CopyOnWriteArrayList<Entry>()

    fun add(method: String, path: String, code: Int, request: String, response: String) {
        val e = Entry(System.currentTimeMillis(), method, path, code, request, response)
        entries.add(0, e)
        while (entries.size > 120) entries.removeAt(entries.size - 1)
        val d = dir ?: return
        runCatching {
            val f = File(d, "${name}_raw.jsonl")
            if (f.length() > 4_000_000) f.renameTo(File(d, "${name}_raw.old.jsonl"))
            f.appendText(json(e).toString() + "\n")
        }
    }

    /** The whole log (file, else memory) as one pretty JSON array, newest first. */
    fun export(): String {
        val f = dir?.let { File(it, "${name}_raw.jsonl") }
        val lines = f?.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.reversed()?.mapNotNull { runCatching { org.json.JSONObject(it) }.getOrNull() }
            ?: entries.map { json(it) }
        val arr = org.json.JSONArray()
        lines.forEach { o ->
            listOf("request", "response").forEach { k ->
                val v = o.optString(k)
                runCatching { if (v.trim().startsWith("[")) org.json.JSONArray(v) else org.json.JSONObject(v) }.getOrNull()?.let { o.put(k, it) }
            }
            arr.put(o)
        }
        return arr.toString(2)
    }

    private fun json(e: Entry) = org.json.JSONObject().put("at", e.at).put("time", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(e.at))
        .put("method", e.method).put("path", e.path).put("code", e.code).put("request", e.request).put("response", e.response)

    companion object {
        @Volatile var dir: File? = null
        val slice = RawLog("slice")
        val kotak = RawLog("kotak")
    }
}
