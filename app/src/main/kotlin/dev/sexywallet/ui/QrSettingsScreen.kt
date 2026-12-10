package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.services.scan.MlKitModel
import dev.sexywallet.services.scan.QrEngine
import dev.sexywallet.services.scan.QrReaders
import dev.sexywallet.services.scan.QrSettings
import kotlinx.coroutines.launch

/** Which engine reads ID QR codes. ZXing-C++ is built in; ML Kit's model is downloaded by Play services. */
@Composable
fun QrSettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { QrSettings(ctx) }
    val scope = rememberCoroutineScope()
    var engine by remember { mutableStateOf(settings.engine) }
    var mlkit by remember { mutableStateOf<MlKitModel.State?>(null) }
    val zxingOk = remember { QrReaders.zxingAvailable() }
    LaunchedEffect(Unit) { mlkit = MlKitModel.state(ctx) }

    Page("QR scanner", onBack, subtitle = "Reads the QR on Aadhaar and PAN cards. Both engines run on this phone; nothing is uploaded.") {
            EngineRow(
                engine = QrEngine.ZXING, selected = engine == QrEngine.ZXING,
                status = if (zxingOk) "Built in" else "Not available on this phone's processor",
                enabled = zxingOk,
            ) { engine = QrEngine.ZXING; settings.engine = engine }
            Spacer(Modifier.height(8.dp))
            val s = mlkit
            EngineRow(
                engine = QrEngine.MLKIT, selected = engine == QrEngine.MLKIT,
                status = when (s) {
                    null -> "Checking"
                    MlKitModel.State.Ready -> "Downloaded"
                    MlKitModel.State.Missing -> "Not downloaded"
                    MlKitModel.State.NoPlayServices -> "Needs Google Play services"
                    is MlKitModel.State.Downloading -> "Downloading ${s.percent}%"
                    is MlKitModel.State.Failed -> s.reason
                },
                enabled = s != MlKitModel.State.NoPlayServices,
                action = if (s == MlKitModel.State.Missing || s is MlKitModel.State.Failed) "Download" else null,
                onAction = {
                    scope.launch {
                        mlkit = MlKitModel.State.Downloading(0)
                        mlkit = MlKitModel.download(ctx) { mlkit = it }
                    }
                },
            ) { engine = QrEngine.MLKIT; settings.engine = engine }
    }
}

@Composable
private fun EngineRow(
    engine: QrEngine,
    selected: Boolean,
    status: String,
    enabled: Boolean,
    action: String? = null,
    onAction: () -> Unit = {},
    onSelect: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, if (selected) Brass.copy(.6f) else Stroke, shape)
            .clickable(enabled = enabled, onClick = onSelect).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp).clip(CircleShape).border(2.dp, if (selected) Brass else TextLo, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(Brass))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(engine.title, color = if (enabled) TextHi else TextLo, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(engine.note, color = TextMid, fontSize = 13.sp, lineHeight = 18.sp)
            Text(status, color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        if (action != null) {
            Text(action, color = Brass, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(horizontal = 8.dp, vertical = 6.dp))
        }
    }
}
