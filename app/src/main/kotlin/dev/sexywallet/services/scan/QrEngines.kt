package dev.sexywallet.services.scan

import android.content.Context
import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import zxingcpp.BarcodeReader
import kotlin.coroutines.resume

/** The QR decoders the scanner can use. The user picks one in Settings. */
enum class QrEngine(val title: String, val note: String) {
    ZXING("ZXing-C++", "Open source, runs on this phone, works without Google"),
    MLKIT("ML Kit", "Google's on-device model, downloaded through Play services"),
}

class QrSettings(context: Context) {
    private val p = context.getSharedPreferences("qr", Context.MODE_PRIVATE)
    var engine: QrEngine
        get() = runCatching { QrEngine.valueOf(p.getString("engine", QrEngine.ZXING.name)!!) }.getOrDefault(QrEngine.ZXING)
        set(v) = p.edit().putString("engine", v.name).apply()
}

/** Decodes QR codes from camera frames or still images. One instance per scanning session. */
interface QrReader : AutoCloseable {
    /** All QR texts found in the frame. Called on the analysis thread; must not keep [frame]. */
    suspend fun read(frame: ImageProxy): List<String>
    suspend fun read(bitmap: Bitmap): List<String>
}

object QrReaders {
    /** [onZoomSuggestion] lets the engine ask the camera to zoom in on a small code (ML Kit only). */
    fun create(context: Context, engine: QrEngine, maxZoom: Float, onZoomSuggestion: (Float) -> Boolean): QrReader =
        when (engine) {
            QrEngine.ZXING -> ZxingReader()
            QrEngine.MLKIT -> MlKitReader(maxZoom, onZoomSuggestion)
        }

    /** ZXing-C++ ships only for arm64-v8a. */
    fun zxingAvailable(): Boolean = runCatching { BarcodeReader(); true }.getOrDefault(false)
}

private class ZxingReader : QrReader {
    private val reader = BarcodeReader(
        BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
        ),
    )

    override suspend fun read(frame: ImageProxy) = reader.read(frame).mapNotNull { it.text }
    override suspend fun read(bitmap: Bitmap) = reader.read(bitmap).mapNotNull { it.text }
    override fun close() {}
}

private class MlKitReader(maxZoom: Float, onZoomSuggestion: (Float) -> Boolean) : QrReader {
    private val scanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .setZoomSuggestionOptions(
                ZoomSuggestionOptions.Builder { ratio -> onZoomSuggestion(ratio) }.setMaxSupportedZoomRatio(maxZoom).build(),
            )
            .build(),
    )

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    override suspend fun read(frame: ImageProxy): List<String> {
        val media = frame.image ?: return emptyList()
        return scanner.process(InputImage.fromMediaImage(media, frame.imageInfo.rotationDegrees)).await().mapNotNull { it.rawValue }
    }

    override suspend fun read(bitmap: Bitmap) =
        scanner.process(InputImage.fromBitmap(bitmap, 0)).await().mapNotNull { it.rawValue }

    override fun close() = scanner.close()
}

/** ML Kit's barcode model isn't in the APK; Play services downloads it on request. */
object MlKitModel {
    sealed interface State {
        data object NoPlayServices : State
        data object Missing : State
        data class Downloading(val percent: Int) : State
        data object Ready : State
        data class Failed(val reason: String) : State
    }

    private fun scanner() = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )

    fun hasPlayServices(context: Context) =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

    suspend fun state(context: Context): State {
        if (!hasPlayServices(context)) return State.NoPlayServices
        return runCatching {
            val s = scanner()
            val ok = ModuleInstall.getClient(context).areModulesAvailable(s).await().areModulesAvailable()
            s.close()
            if (ok) State.Ready else State.Missing
        }.getOrElse { State.Failed(it.message ?: "Couldn't check") }
    }

    /** Requests the download and reports progress until it finishes. */
    suspend fun download(context: Context, onProgress: (State) -> Unit): State = suspendCancellableCoroutine { cont ->
        val s = scanner()
        val client = ModuleInstall.getClient(context)
        val listener = object : com.google.android.gms.common.moduleinstall.InstallStatusListener {
            override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                val progress = update.progressInfo
                when (update.installState) {
                    ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> finish(State.Ready)
                    ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
                    ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> finish(State.Failed("Download didn't finish"))
                    else -> if (progress != null && progress.totalBytesToDownload > 0) {
                        onProgress(State.Downloading((progress.bytesDownloaded * 100 / progress.totalBytesToDownload).toInt()))
                    } else onProgress(State.Downloading(0))
                }
            }

            fun finish(result: State) {
                client.unregisterListener(this)
                s.close()
                if (cont.isActive) cont.resume(result)
            }
        }
        client.installModules(ModuleInstallRequest.newBuilder().addApi(s).setListener(listener).build())
            .addOnSuccessListener { if (it.areModulesAlreadyInstalled()) listener.finish(State.Ready) }
            .addOnFailureListener { listener.finish(State.Failed(it.message ?: "Download failed")) }
        cont.invokeOnCancellation { client.unregisterListener(listener) }
    }
}
