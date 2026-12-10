package dev.sexywallet.ai

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

enum class AiMode { OFF, LOCAL, CLOUD }

/** Vision-capable models that run fully on the phone through LiteRT-LM. */
enum class LocalModel(val title: String, val note: String, val fileName: String, val sizeBytes: Long, val url: String) {
    GEMMA4_E2B(
        "Gemma 4 E2B", "Faster, lighter. Good for captchas and clear photos",
        "gemma-4-E2B-it.litertlm", 2_588_147_712L,
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
    ),
    GEMMA4_E4B(
        "Gemma 4 E4B", "Slower, more accurate on blurry or busy photos",
        "gemma-4-E4B-it.litertlm", 3_659_530_240L,
        "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
    ),
}

data class CloudConfig(val baseUrl: String, val apiKey: String, val model: String)

class AiSettings(context: Context) {
    private val p = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    var mode: AiMode
        get() = runCatching { AiMode.valueOf(p.getString("mode", AiMode.OFF.name)!!) }.getOrDefault(AiMode.OFF)
        set(v) = p.edit().putString("mode", v.name).apply()

    var localModel: LocalModel
        get() = runCatching { LocalModel.valueOf(p.getString("localModel", LocalModel.GEMMA4_E2B.name)!!) }
            .getOrDefault(LocalModel.GEMMA4_E2B)
        set(v) = p.edit().putString("localModel", v.name).apply()

    var cloud: CloudConfig
        get() = CloudConfig(
            p.getString("baseUrl", DEFAULT_BASE)!!, p.getString("apiKey", "")!!, p.getString("model", DEFAULT_MODEL)!!,
        )
        set(v) = p.edit().putString("baseUrl", v.baseUrl).putString("apiKey", v.apiKey).putString("model", v.model).apply()

    fun downloadId(m: LocalModel) = p.getLong("dl_${m.name}", -1L)
    fun setDownloadId(m: LocalModel, id: Long) = p.edit().putLong("dl_${m.name}", id).apply()

    companion object {
        const val DEFAULT_BASE = "https://generativelanguage.googleapis.com/v1beta/openai/"
        const val DEFAULT_MODEL = "gemini-2.5-flash-lite"
    }
}

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val done: Long, val total: Long) : ModelState
    data object Ready : ModelState
    data class Failed(val reason: String) : ModelState
}

/** Model files are fetched with the system download manager, so they survive the app closing. */
object ModelStore {
    fun file(ctx: Context, m: LocalModel) = File(ctx.getExternalFilesDir("models"), m.fileName)

    fun state(ctx: Context, m: LocalModel): ModelState {
        val settings = AiSettings(ctx)
        val id = settings.downloadId(m)
        if (id >= 0) {
            val dm = ctx.getSystemService(DownloadManager::class.java)
            dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        .takeIf { it > 0 } ?: m.sizeBytes
                    when (status) {
                        DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED ->
                            return ModelState.Downloading(done, total)
                        DownloadManager.STATUS_FAILED -> {
                            val reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            return ModelState.Failed("Download failed ($reason)")
                        }
                    }
                }
            }
        }
        val f = file(ctx, m)
        return if (f.exists() && f.length() == m.sizeBytes) ModelState.Ready else ModelState.Missing
    }

    fun download(ctx: Context, m: LocalModel) {
        val f = file(ctx, m)
        if (f.exists()) f.delete()
        val req = DownloadManager.Request(Uri.parse(m.url))
            .setTitle("${m.title} for ${dev.sexywallet.Extras.APP_NAME}")
            .setDescription("On-device AI model")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, "models", m.fileName)
            .setAllowedOverMetered(true)
        val id = ctx.getSystemService(DownloadManager::class.java).enqueue(req)
        AiSettings(ctx).setDownloadId(m, id)
    }

    fun delete(ctx: Context, m: LocalModel) {
        val settings = AiSettings(ctx)
        val id = settings.downloadId(m)
        if (id >= 0) ctx.getSystemService(DownloadManager::class.java).remove(id)
        settings.setDownloadId(m, -1)
        file(ctx, m).delete()
        LocalAi.unload(file(ctx, m))
    }
}

/** One LiteRT-LM engine kept warm in memory; GPU first, CPU if the GPU path is unavailable. */
object LocalAi {
    private val load = Mutex()
    private val run = Mutex()
    private var engine: Engine? = null
    private var path: String? = null
    var backend: String = ""
        private set

    private suspend fun engine(ctx: Context, f: File): Engine = load.withLock {
        engine?.takeIf { path == f.path }?.let { return it }
        AiRuntime.load(ctx)
        engine?.close()
        engine = null
        val e = try {
            Engine(EngineConfig(f.path, Backend.GPU(), Backend.GPU(), null, 2048, 1, ctx.cacheDir.path))
                .also { it.initialize() }.also { backend = "GPU" }
        } catch (t: Throwable) {
            Log.w("SexyWallet", "GPU init failed, falling back to CPU", t)
            Engine(EngineConfig(f.path, Backend.CPU(), Backend.CPU(), null, 2048, 1, ctx.cacheDir.path))
                .also { it.initialize() }.also { backend = "CPU" }
        }
        engine = e
        path = f.path
        e
    }

    suspend fun ask(ctx: Context, f: File, prompt: String, image: ByteArray?): String = withContext(Dispatchers.IO) {
        val e = engine(ctx, f)
        run.withLock {
            e.createConversation(ConversationConfig(samplerConfig = SamplerConfig(1, 1.0, 0.0, 0))).use { c ->
                val parts = buildList {
                    image?.let { add(Content.ImageBytes(it)) }
                    add(Content.Text(prompt))
                }
                val reply = c.sendMessage(Contents.of(parts))
                reply.contents.contents.filterIsInstance<Content.Text>().joinToString("") { it.text }.trim()
            }
        }
    }

    fun unload(f: File) {
        if (path == f.path) {
            runCatching { engine?.close() }
            engine = null
            path = null
        }
    }
}

/** Any OpenAI-compatible chat completions endpoint with image input (Gemini, OpenAI, OpenRouter, Groq…). */
object CloudAi {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun ask(cfg: CloudConfig, prompt: String, image: ByteArray?): String = withContext(Dispatchers.IO) {
        check(cfg.apiKey.isNotBlank()) { "Add an API key in AI settings" }
        val base = if (cfg.baseUrl.endsWith("/")) cfg.baseUrl else cfg.baseUrl + "/"
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", prompt))
        if (image != null) {
            val b64 = Base64.getEncoder().encodeToString(image)
            content.put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64")))
        }
        val body = JSONObject()
            .put("model", cfg.model)
            .put("temperature", 0)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val req = Request.Builder()
            .url("${base}chat/completions")
            .header("Authorization", "Bearer ${cfg.apiKey}")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        http.newCall(req).execute().use { rsp ->
            val text = rsp.body?.string().orEmpty()
            if (!rsp.isSuccessful) error("Cloud AI ${rsp.code}: ${text.take(200)}")
            JSONObject(text).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim()
        }
    }
}

/** What the rest of the app calls. Picks on-device or cloud from settings. */
object Ai {
    /** null when ready, otherwise why not. */
    fun unavailable(ctx: Context): String? {
        val s = AiSettings(ctx)
        return when (s.mode) {
            AiMode.OFF -> "AI is off. Turn it on in Settings, AI"
            AiMode.LOCAL -> when {
                !AiRuntime.isInstalled(ctx) -> "Download the on-device AI runtime in Settings, AI"
                ModelStore.state(ctx, s.localModel) != ModelState.Ready -> "Download ${s.localModel.title} in Settings, AI"
                else -> null
            }
            AiMode.CLOUD -> if (s.cloud.apiKey.isBlank()) "Add a cloud API key in Settings, AI" else null
        }
    }

    suspend fun ask(ctx: Context, prompt: String, image: ByteArray? = null): String {
        unavailable(ctx)?.let { error(it) }
        val s = AiSettings(ctx)
        return when (s.mode) {
            AiMode.LOCAL -> LocalAi.ask(ctx, ModelStore.file(ctx, s.localModel), prompt, image)
            AiMode.CLOUD -> CloudAi.ask(s.cloud, prompt, image)
            AiMode.OFF -> error("AI is off")
        }
    }

    /** UIDAI captchas are 5 lowercase letters and digits. */
    /** Reads a 5-character captcha. [upper]: the site uses capitals (SBI) rather than lowercase (UIDAI). */
    suspend fun readCaptcha(ctx: Context, image: ByteArray, rules: CaptchaRules): String {
        val reply = ask(ctx, rules.prompt(), image)
        val code = reply.replace(Regex("[^A-Za-z0-9]"), "").let { rules.normalise(it) }
        if (code.length < 4 || (rules.strict && code.length != rules.length)) error("Couldn't read the captcha")
        return code
    }

    /** Pulls a JSON object out of a model reply that may wrap it in prose or code fences. */
    fun jsonFrom(reply: String): JSONObject? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(reply.substring(start, end + 1)) }.getOrNull()
    }
}
