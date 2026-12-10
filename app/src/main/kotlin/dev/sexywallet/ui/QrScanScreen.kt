package dev.sexywallet.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as GeoSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sexywallet.services.idqr.IdQr
import dev.sexywallet.services.idqr.IdQrResult
import dev.sexywallet.services.scan.MlKitModel
import dev.sexywallet.services.scan.QrEngine
import dev.sexywallet.services.scan.QrReader
import dev.sexywallet.services.scan.QrReaders
import dev.sexywallet.services.scan.QrSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Scans the QR printed on an Aadhaar or PAN card. ID QR codes are small and dense, so the camera runs at a
 * high analysis resolution and the user gets zoom (pinch, slider, presets), torch, tap-to-focus and exposure.
 * Codes that aren't ID QR codes are ignored with a hint. A saved photo can be used instead.
 */
@Composable
fun QrScanScreen(onCancel: () -> Unit, onResult: (IdQrResult) -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val engine = remember { QrSettings(ctx).engine }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) askCamera.launch(Manifest.permission.CAMERA) }

    // is the chosen engine usable on this phone right now
    var problem by remember { mutableStateOf<String?>(null) }
    var mlkit by remember { mutableStateOf<MlKitModel.State?>(null) }
    LaunchedEffect(engine) {
        problem = when (engine) {
            QrEngine.ZXING -> if (QrReaders.zxingAvailable()) null else "ZXing-C++ isn't available on this phone's processor. Pick ML Kit in Settings"
            QrEngine.MLKIT -> when (val s = MlKitModel.state(ctx).also { mlkit = it }) {
                MlKitModel.State.Ready -> null
                MlKitModel.State.NoPlayServices -> "ML Kit needs Google Play services. Pick ZXing-C++ in Settings"
                is MlKitModel.State.Failed -> s.reason
                else -> "ML Kit's QR model isn't downloaded yet"
            }
        }
    }

    BackHandler(onBack = onCancel)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !granted -> CenteredMessage("Camera access is needed to scan", "Allow camera") { askCamera.launch(Manifest.permission.CAMERA) }
            problem != null -> EngineProblem(problem!!, engine, mlkit, onOpenSettings) { problem = null }
            else -> Scanner(engine, onResult)
        }
        IconButton(onClick = onCancel, modifier = Modifier.statusBarsPadding().padding(8.dp)) {
            Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun Scanner(engine: QrEngine, onResult: (IdQrResult) -> Unit) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val deliver by rememberUpdatedState(onResult)

    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoom by remember { mutableFloatStateOf(0f) }          // linear 0..1
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var torch by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    var readingPhoto by remember { mutableStateOf(false) }
    val focusAt = remember { mutableStateOf<Offset?>(null) }
    val focusRing = remember { Animatable(0f) }

    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    fun accept(texts: List<String>): Boolean {
        if (done || texts.isEmpty()) return false
        for (t in texts) {
            val r = runCatching { IdQr.decode(t) }.getOrNull() ?: continue
            done = true
            scope.launch(Dispatchers.Main) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                deliver(r)
            }
            return true
        }
        hint = "That QR isn't from an Aadhaar or PAN card"
        return false
    }

    // camera + analysis
    DisposableEffect(engine) {
        val analysisThread = Executors.newSingleThreadExecutor()
        var reader: QrReader? = null
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            // ID QR codes are dense: analyse big frames (4:3 uses the whole sensor)
            val resolution = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(2048, 1536), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolution)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            provider.unbindAll()
            val cam = provider.bindToLifecycle(lifecycle, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            camera = cam
            val maxZoom = cam.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
            val r = QrReaders.create(ctx, engine, maxZoom) { ratio -> cam.cameraControl.setZoomRatio(ratio); true }
            reader = r
            analysis.setAnalyzer(analysisThread) { frame ->
                frame.use {
                    if (!done) {
                        val texts = runCatching { runBlocking { r.read(frame) } }.getOrDefault(emptyList())
                        if (texts.isNotEmpty()) accept(texts)
                    }
                }
            }
            cam.cameraInfo.zoomState.observe(lifecycle) { z -> zoom = z.linearZoom; zoomRatio = z.zoomRatio }
        }, ContextCompat.getMainExecutor(ctx))

        onDispose {
            runCatching { providerFuture.get().unbindAll() }
            analysisThread.shutdown()
            analysisThread.awaitTermination(500, TimeUnit.MILLISECONDS)
            reader?.close()
        }
    }

    LaunchedEffect(hint) { if (hint != null) { kotlinx.coroutines.delay(2500); hint = null } }

    // scan from a saved photo
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        readingPhoto = true
        scope.launch {
            val found = withContext(Dispatchers.Default) { readPhoto(ctx, uri, engine) }
            readingPhoto = false
            if (!accept(found)) hint = if (found.isEmpty()) "No QR found in that photo" else hint
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        AndroidView({ previewView }, Modifier.fillMaxSize())

        val boxSide = minOf(maxWidth, maxHeight) * 0.72f
        // viewfinder, gestures (pinch to zoom, tap to focus)
        Box(
            Modifier.fillMaxSize()
                .pointerInput(camera) {
                    detectTransformGestures { _, _, scale, _ ->
                        val cam = camera ?: return@detectTransformGestures
                        val z = cam.cameraInfo.zoomState.value ?: return@detectTransformGestures
                        cam.cameraControl.setZoomRatio((z.zoomRatio * scale).coerceIn(z.minZoomRatio, z.maxZoomRatio))
                    }
                }
                .pointerInput(camera) {
                    detectTapGestures { p ->
                        val cam = camera ?: return@detectTapGestures
                        val point = previewView.meteringPointFactory.createPoint(p.x, p.y)
                        cam.cameraControl.startFocusAndMetering(
                            FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                .setAutoCancelDuration(5, TimeUnit.SECONDS).build(),
                        )
                        focusAt.value = p
                        scope.launch { focusRing.snapTo(1f); focusRing.animateTo(0f, tween(900)) }
                    }
                }
                .drawBehind {
                    val side = boxSide.toPx()
                    val topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f - 40.dp.toPx())
                    val r = 20.dp.toPx()
                    // dim everything outside the square
                    val hole = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(Offset.Zero, size))
                        addRoundRect(RoundRect(Rect(topLeft, GeoSize(side, side)), CornerRadius(r)))
                    }
                    drawPath(hole, Color.Black.copy(alpha = .55f))
                    // corner brackets
                    val len = side * 0.14f
                    val w = 4.dp.toPx()
                    val c = Brass
                    val (x0, y0, x1, y1) = listOf(topLeft.x, topLeft.y, topLeft.x + side, topLeft.y + side)
                    // L-shaped bracket at a corner, arms pointing along +dx and +dy
                    fun bracket(ax: Float, ay: Float, dx: Float, dy: Float) {
                        drawLine(c, Offset(ax, ay), Offset(ax + dx * len, ay), w, StrokeCap.Round)
                        drawLine(c, Offset(ax, ay), Offset(ax, ay + dy * len), w, StrokeCap.Round)
                    }
                    bracket(x0, y0, 1f, 1f); bracket(x1, y0, -1f, 1f); bracket(x0, y1, 1f, -1f); bracket(x1, y1, -1f, -1f)
                    // tap-to-focus ring
                    focusAt.value?.let { p ->
                        if (focusRing.value > 0f) drawCircle(Color.White.copy(alpha = focusRing.value), 34.dp.toPx() * (1.3f - .3f * focusRing.value), p, style = Stroke(2.dp.toPx()))
                    }
                },
        )

        // header text
        Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp, start = 32.dp, end = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Scan the QR on your card", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            Text(
                hint ?: "Aadhaar or PAN. Fill the square with the QR; zoom in if it's small, tap to focus",
                color = if (hint != null) Brass else Color.White.copy(.75f), fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }

        // controls
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                .background(Color.Black.copy(alpha = .55f)).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val maxRatio = camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1f
                listOf(1f, 2f, 4f).filter { it <= maxRatio }.forEach { preset ->
                    val sel = kotlin.math.abs(zoomRatio - preset) < 0.15f
                    Text(
                        "${preset.toInt()}×", color = if (sel) OnBrass else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) Brass else Color.White.copy(.15f))
                            .clickable { camera?.cameraControl?.setZoomRatio(preset) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                CircleButton(if (torch) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff, if (torch) "Torch off" else "Torch on", torch) {
                    torch = !torch
                    camera?.cameraControl?.enableTorch(torch)
                }
                CircleButton(Icons.Outlined.Image, "Scan a saved photo", false) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
            ControlSlider(Icons.Rounded.ZoomIn, "Zoom", zoom, 0f..1f) { camera?.cameraControl?.setLinearZoom(it) }
            val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
            if (range != null && range.upper > range.lower) {
                ControlSlider(Icons.Outlined.WbSunny, "Brightness", exposure, range.lower.toFloat()..range.upper.toFloat()) {
                    exposure = it
                    camera?.cameraControl?.setExposureCompensationIndex(kotlin.math.round(it).toInt())
                }
            }
            Text("${engine.title} · change in Settings", color = Color.White.copy(.5f), fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally))
        }

        if (readingPhoto || done) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(.5f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Brass)
            }
        }
    }
}

/** Saved photos: try the full image, then a downscaled and an upscaled copy (small codes in big photos and vice versa). */
private suspend fun readPhoto(ctx: android.content.Context, uri: Uri, engine: QrEngine): List<String> {
    val bmp = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.copy(Bitmap.Config.ARGB_8888, false)
    }.getOrNull() ?: return emptyList()
    val reader = QrReaders.create(ctx, engine, 1f) { false }
    return try {
        val longest = maxOf(bmp.width, bmp.height)
        val tries = listOf(1f, 2000f / longest, 1.6f).filter { it in 0.1f..2.5f }.distinct()
        for (scale in tries) {
            val b = if (scale == 1f) bmp else Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true)
            val found = runCatching { reader.read(b) }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return found
        }
        emptyList()
    } finally {
        reader.close()
    }
}

@Composable
private fun ControlSlider(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: Float,
                          range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, tint = Color.White.copy(.8f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Slider(
            value = value.coerceIn(range), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Brass, activeTrackColor = Brass, inactiveTrackColor = Color.White.copy(.25f)),
        )
    }
}

@Composable
private fun CircleButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(if (active) Brass else Color.White.copy(.15f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = if (active) OnBrass else Color.White, modifier = Modifier.size(20.dp)) }
}

@Composable
private fun CenteredMessage(text: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(text, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Text(action, color = OnBrass, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Brass).clickable(onClick = onAction)
                .padding(horizontal = 20.dp, vertical = 12.dp))
    }
}

/** The chosen engine can't run yet: explain, and offer the ML Kit download or Settings. */
@Composable
private fun EngineProblem(
    message: String,
    engine: QrEngine,
    mlkit: MlKitModel.State?,
    onOpenSettings: () -> Unit,
    onReady: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(mlkit) }
    val canDownload = engine == QrEngine.MLKIT && (state == MlKitModel.State.Missing || state is MlKitModel.State.Failed)
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(message, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        when (val s = state) {
            is MlKitModel.State.Downloading -> {
                CircularProgressIndicator(color = Brass)
                Spacer(Modifier.height(8.dp))
                Text("Downloading ${s.percent}%", color = Color.White.copy(.7f), fontSize = 13.sp)
            }
            else -> if (canDownload) CenteredButton("Download ML Kit model") {
                scope.launch {
                    state = MlKitModel.State.Downloading(0)
                    val result = MlKitModel.download(ctx) { state = it }
                    state = result
                    if (result == MlKitModel.State.Ready) onReady()
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Open Settings", color = Color.White.copy(.8f), fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, Color.White.copy(.3f), RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenSettings).padding(horizontal = 20.dp, vertical = 12.dp))
    }
}

@Composable
private fun CenteredButton(label: String, onClick: () -> Unit) {
    Text(label, color = OnBrass, fontSize = 15.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Brass).clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp))
}
