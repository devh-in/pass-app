package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.ai.Ai
import dev.sexywallet.ai.AiMode
import dev.sexywallet.ai.AiSettings
import dev.sexywallet.ai.CloudConfig
import dev.sexywallet.ai.LocalAi
import dev.sexywallet.ai.LocalModel
import dev.sexywallet.ai.ModelState
import dev.sexywallet.ai.ModelStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AiScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { AiSettings(ctx) }
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(settings.mode) }
    var selected by remember { mutableStateOf(settings.localModel) }
    var cloud by remember { mutableStateOf(settings.cloud) }
    var states by remember { mutableStateOf(LocalModel.entries.associateWith { ModelStore.state(ctx, it) }) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }

    // poll download progress
    LaunchedEffect(Unit) {
        while (true) {
            states = LocalModel.entries.associateWith { ModelStore.state(ctx, it) }
            delay(700)
        }
    }

    Page(
        "AI", onBack,
        subtitle = (if (dev.sexywallet.Extras.UIDAI) "Reads UIDAI captchas and fills cards from a photo. " else "Fills cards and IDs from a photo. ") + "On-device keeps everything on this phone. " +
            "Cloud sends the image to the provider you choose.",
    ) {
                Segmented(
                    listOf("Off" to AiMode.OFF, "On-device" to AiMode.LOCAL, "Cloud" to AiMode.CLOUD), mode,
                ) { mode = it; settings.mode = it; testResult = null }

                if (mode == AiMode.LOCAL) {
                    SectionLabel("Runtime")
                    RuntimeRow()
                    SectionLabel("Model")
                    LocalModel.entries.forEach { m ->
                        ModelRow(
                            model = m,
                            state = states[m] ?: ModelState.Missing,
                            selected = m == selected,
                            onSelect = { selected = m; settings.localModel = m; testResult = null },
                            onDownload = { ModelStore.download(ctx, m); states = states + (m to ModelStore.state(ctx, m)) },
                            onDelete = { ModelStore.delete(ctx, m); states = states + (m to ModelStore.state(ctx, m)) },
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text("Downloads from Hugging Face over Wi-Fi or mobile data and keeps going in the background.",
                        color = TextLo, fontSize = 12.sp, lineHeight = 16.sp)
                }

                if (mode == AiMode.CLOUD) {
                    SectionLabel("Provider")
                    Text("Any OpenAI-compatible endpoint with image input: Gemini, OpenAI, OpenRouter, Groq and others.",
                        color = TextLo, fontSize = 12.sp, lineHeight = 16.sp)
                    Spacer(Modifier.height(12.dp))
                    TextInput("Base URL", cloud.baseUrl, kind = TextKind.URI) { cloud = cloud.copy(baseUrl = it.trim()); settings.cloud = cloud }
                    Spacer(Modifier.height(12.dp))
                    TextInput("API key", cloud.apiKey, kind = TextKind.SECRET) { cloud = cloud.copy(apiKey = it.trim()); settings.cloud = cloud }
                    Spacer(Modifier.height(12.dp))
                    TextInput("Model", cloud.model, kind = TextKind.URI) { cloud = cloud.copy(model = it.trim()); settings.cloud = cloud }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "Gemini" to CloudConfig(AiSettings.DEFAULT_BASE, cloud.apiKey, AiSettings.DEFAULT_MODEL),
                            "OpenAI" to CloudConfig("https://api.openai.com/v1/", cloud.apiKey, "gpt-4.1-mini"),
                            "OpenRouter" to CloudConfig("https://openrouter.ai/api/v1/", cloud.apiKey, "google/gemini-2.5-flash-lite"),
                        ).forEach { (name, preset) ->
                            Text(name, color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, Stroke, RoundedCornerShape(8.dp))
                                    .clickable { cloud = preset; settings.cloud = preset }.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                }

                if (mode != AiMode.OFF) {
                    Spacer(Modifier.height(24.dp))
                    val unavailable = Ai.unavailable(ctx)
                    Box(
                        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (unavailable == null && !testing) Surface2 else Surface1)
                            .border(1.dp, Stroke, RoundedCornerShape(12.dp))
                            .clickable(enabled = unavailable == null && !testing) {
                                testing = true
                                testResult = null
                                scope.launch {
                                    val t0 = System.currentTimeMillis()
                                    testResult = runCatching {
                                        val reply = Ai.ask(ctx, "Reply with exactly: ready")
                                        val ms = System.currentTimeMillis() - t0
                                        val where = if (mode == AiMode.LOCAL) " on ${LocalAi.backend}" else ""
                                        "Replied “${reply.take(40)}” in ${"%.1f".format(ms / 1000f)} s$where"
                                    }.getOrElse { "Failed: ${it.message}" }
                                    testing = false
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (testing) Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = Brass, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (mode == AiMode.LOCAL) "Loading model and asking" else "Asking", color = TextMid, fontSize = 14.sp)
                        } else Text("Test", color = if (unavailable == null) TextHi else TextLo, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    (testResult ?: unavailable?.let {
                        if (mode == AiMode.LOCAL) "Download a model above to use it" else "Add an API key above to use it"
                    })?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = if (it.startsWith("Failed")) Negative else TextMid, fontSize = 13.sp)
                    }
                }
    }
}

/** LiteRT-LM's native library: downloaded once, shared by every model. */
@Composable
private fun RuntimeRow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(dev.sexywallet.ai.AiRuntime.isInstalled(ctx)) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Stroke, shape).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("LiteRT-LM", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    "About ${dev.sexywallet.ai.AiRuntime.APPROX_DOWNLOAD_MB} MB from Google's Maven repository, checked before use",
                    color = TextMid, fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
            Spacer(Modifier.width(8.dp))
            val download: () -> Unit = {
                error = null
                progress = 0f
                scope.launch {
                    runCatching { dev.sexywallet.ai.AiRuntime.install(ctx) { progress = it } }
                        .onFailure { error = it.message ?: "Download failed" }
                    progress = null
                    installed = dev.sexywallet.ai.AiRuntime.isInstalled(ctx)
                }
            }
            val delete: () -> Unit = { dev.sexywallet.ai.AiRuntime.delete(ctx); installed = false }
            val (label, action) = when {
                progress != null -> "" to {}
                installed -> "Delete" to delete
                else -> "Download" to download
            }
            if (label.isNotEmpty()) Text(label, color = if (label == "Download") Brass else TextMid, fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = action).padding(horizontal = 8.dp, vertical = 6.dp))
        }
        progress?.let {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = { it }, color = Brass, trackColor = Surface2, modifier = Modifier.fillMaxWidth())
            Text("${(it * 100).toInt()}%", style = Mono, color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (installed && progress == null) Text("Downloaded", color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        error?.let { Text(it, color = Negative, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
private fun ModelRow(
    model: LocalModel,
    state: ModelState,
    selected: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Surface1)
            .border(1.dp, if (selected) Brass.copy(.6f) else Stroke, shape).clickable(onClick = onSelect).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(18.dp).clip(CircleShape).border(2.dp, if (selected) Brass else TextLo, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(Brass)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(model.title, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("${"%.1f".format(model.sizeBytes / 1e9)} GB · ${model.note}", color = TextMid, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Spacer(Modifier.width(8.dp))
            val (label, action) = when (state) {
                ModelState.Missing, is ModelState.Failed -> "Download" to onDownload
                is ModelState.Downloading -> "Cancel" to onDelete
                ModelState.Ready -> "Delete" to onDelete
            }
            Text(label, color = if (label == "Download") Brass else TextMid, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = action).padding(horizontal = 8.dp, vertical = 6.dp))
        }
        when (state) {
            is ModelState.Downloading -> {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { if (state.total > 0) state.done.toFloat() / state.total else 0f },
                    color = Brass, trackColor = Surface2, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text("${"%.2f".format(state.done / 1e9)} of ${"%.1f".format(state.total / 1e9)} GB", style = Mono, color = TextLo, fontSize = 12.sp)
            }
            ModelState.Ready -> Text("Downloaded", color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(start = 30.dp, top = 4.dp))
            is ModelState.Failed -> Text(state.reason, color = Negative, fontSize = 12.sp, modifier = Modifier.padding(start = 30.dp, top = 4.dp))
            ModelState.Missing -> {}
        }
    }
}
