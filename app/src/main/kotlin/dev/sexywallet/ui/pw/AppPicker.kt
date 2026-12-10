package dev.sexywallet.ui.pw

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

const val APP_SCHEME = "androidapp://"

data class InstalledApp(val pkg: String, val label: String)

/** Installed apps with a launcher icon, and their icons, read once per process. */
object Apps {
    @Volatile private var list: List<InstalledApp>? = null
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    private val labels = ConcurrentHashMap<String, String>()

    fun all(ctx: Context): List<InstalledApp> = list ?: run {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != ctx.packageName }
            .distinctBy { it.first }
            .map { InstalledApp(it.first, it.second) }
            .sortedBy { it.label.lowercase() }
            .also { l -> list = l; l.forEach { labels[it.pkg] = it.label } }
    }

    fun label(ctx: Context, pkg: String): String? = labels[pkg] ?: runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()?.also { labels[pkg] = it }

    fun icon(ctx: Context, pkg: String): ImageBitmap? = icons[pkg] ?: runCatching {
        ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
    }.getOrNull()?.also { icons[pkg] = it }
}

@Composable
fun AppIcon(pkg: String, size: Dp) {
    val ctx = LocalContext.current
    val img by produceState<ImageBitmap?>(null, pkg) { value = withContext(Dispatchers.IO) { Apps.icon(ctx, pkg) } }
    Box(Modifier.size(size).clip(RoundedCornerShape(size * .28f)), contentAlignment = Alignment.Center) {
        img?.let { Image(it, null, Modifier.size(size)) }
            ?: Icon(Icons.Rounded.Android, null, tint = TextLo, modifier = Modifier.size(size * .7f))
    }
}

/** A login's app, shown as the app itself rather than its androidapp:// address. */
@Composable
fun AppUriRow(uri: String, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    val pkg = uri.removePrefix(APP_SCHEME).substringBefore('/')
    val label = remember(pkg) { Apps.label(ctx, pkg) }
    Row(
        Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(14.dp)).background(Surface1)
            .border(1.dp, Stroke, RoundedCornerShape(14.dp)).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(pkg, 30.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label ?: pkg, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (label != null) Text(pkg, color = TextLo, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.Close, "Remove", tint = TextLo, modifier = Modifier.size(40.dp).clip(CircleShape).press(onClick = onRemove).padding(10.dp))
    }
}

/** Search the phone's apps and pick one. Apps already on the login are left out. */
@Composable
fun AppPickerSheet(taken: Set<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    val apps by produceState<List<InstalledApp>?>(null) { value = withContext(Dispatchers.IO) { Apps.all(ctx) } }
    PwSheet(onDismiss) { closer ->
        Text("Pick an app", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        SearchPill(q, { q = it }, "Search apps")
        Spacer(Modifier.height(8.dp))
        val shown = remember(apps, q, taken) {
            val t = q.trim().lowercase()
            apps.orEmpty().filter { it.pkg !in taken && (t.isEmpty() || t in it.label.lowercase() || t in it.pkg) }
                .sortedBy { if (it.label.lowercase().startsWith(t)) 0 else 1 }
        }
        Box(Modifier.fillMaxWidth().height(420.dp)) {
            when {
                apps == null -> CircularProgressIndicator(color = Brass, strokeWidth = 2.dp, modifier = Modifier.size(28.dp).align(Alignment.Center))
                shown.isEmpty() -> Text("No apps match", color = TextLo, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
                else -> LazyColumn {
                    items(shown, key = { it.pkg }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).press { onPick(a.pkg); closer.close() }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(a.pkg, 40.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.label, color = TextHi, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(a.pkg, color = TextLo, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
