package dev.sexywallet.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import dev.sexywallet.data.WalletItem
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.io.File

/** Earlier photos of an item, newest first, as a JSON array of base64 JPEGs: what "Restore" brings back. */
const val PHOTO_HISTORY = "photoHistory"
/** Earlier photos kept besides the current one: four slots in all. */
private const val KEEP = 3

fun WalletItem.photoHistory(): List<String> = runCatching {
    val a = JSONArray(this[PHOTO_HISTORY].ifBlank { "[]" })
    List(a.length()) { a.getString(it) }
}.getOrDefault(emptyList())

/** Swap in [photo], keeping the one it replaces in the history (and dropping [photo] from it if it was there). */
fun WalletItem.withPhoto(photo: String): WalletItem {
    val old = this["photo"]
    val all = (listOfNotNull(old.takeIf { it.isNotBlank() }) + photoHistory()).filter { it != photo }.distinct()
    // the oldest one is the original from the card itself: it always stays
    val history = if (all.size <= KEEP) all else all.take(KEEP - 1) + all.last()
    return copy(fields = fields + ("photo" to photo) + (PHOTO_HISTORY to JSONArray(history).toString()))
}

/**
 * The holder's photo on an Aadhaar or PAN card: pick a new one from the gallery, cropped by the phone's own cropper,
 * and roll back to any earlier one. Everything stays inside the item, on this phone.
 */
@Composable
fun PhotoEditor(item: WalletItem, revealAll: Boolean, onUpdate: (WalletItem) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val latest by rememberUpdatedState(item)
    val update by rememberUpdatedState(onUpdate)
    val dir = remember { File(ctx.cacheDir, "scans").apply { mkdirs() } }
    val picked = remember { File(dir, "photo-in.jpg") }
    val cropped = remember { File(dir, "photo-out.jpg") }

    fun use(file: File) {
        val b64 = encodePhoto(file) ?: run { Toast.makeText(ctx, "Couldn't read that picture", Toast.LENGTH_SHORT).show(); return }
        update(latest.withPhoto(b64))
        picked.delete(); cropped.delete()
    }

    val crop = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        when {
            r.resultCode != Activity.RESULT_OK -> Unit // cancelled: keep the current photo
            cropped.length() > 0 -> use(cropped)
            r.data?.data != null -> runCatching { copy(ctx, r.data!!.data!!, cropped); use(cropped) }
            else -> use(picked)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { copy(ctx, uri, picked) }.onFailure { return@rememberLauncherForActivityResult }
        cropped.delete()
        val intent = cropIntent(ctx, picked, cropped)
        if (intent == null) use(picked) else runCatching { crop.launch(intent) }.onFailure { use(picked) }
    }

    val history = item.photoHistory()
    val current = item["photo"]
    fun pickNew() = pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Surface2).border(1.dp, Stroke, shape).padding(16.dp)) {
        Text("Photo", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(if (history.isEmpty()) "Tap + to pick one from your gallery" else "Tap one to put it on the card, + for a new one",
            color = TextLo, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        // four slots side by side: the one on the card, then earlier ones, then room for a new one
        val slots = (listOfNotNull(current.takeIf { it.isNotBlank() }) + history).take(KEEP + 1)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in 0..KEEP) {
                val photo = slots.getOrNull(i)
                val on = i == 0 && current.isNotBlank()
                val label = when {
                    photo == null -> if (i == slots.size) "New" else ""
                    on -> "On card"
                    i == slots.lastIndex && history.isNotEmpty() -> "Original"
                    else -> "Earlier"
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val tile = RoundedCornerShape(12.dp)
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(.8f).clip(tile)
                            .then(when {
                                on -> Modifier.border(2.dp, Brass, tile)
                                photo == null -> Modifier.background(Surface1).border(1.dp, if (i == slots.size) StrokeHi else Stroke, tile)
                                else -> Modifier
                            })
                            .clickable(enabled = !on && (photo != null || i == slots.size)) {
                                if (photo != null) update(latest.withPhoto(photo)) else pickNew()
                            }
                            .padding(if (on) 4.dp else 0.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (photo != null) CardPhoto(photo, revealAll, Surface1, TextHi, Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp)))
                        else if (i == slots.size) Icon(Icons.Rounded.Add, "New photo", tint = TextMid, modifier = Modifier.size(22.dp))
                    }
                    Text(label, color = if (on) Brass else TextLo, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        if (slots.size > KEEP) {
            // full: a new photo pushes out the oldest earlier one (never the original)
            Row(
                Modifier.padding(top = 12.dp).fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(Brass.copy(.14f))
                    .clickable { pickNew() },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.AddPhotoAlternate, null, tint = Brass, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("New photo", color = Brass, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

private fun copy(ctx: Context, from: Uri, to: File) {
    ctx.contentResolver.openInputStream(from)!!.use { i -> to.outputStream().use { i.copyTo(it) } }
}

/** The phone's own cropper (`com.android.camera.action.CROP`), at the card photo's 4:5, or null if there is none. */
private fun cropIntent(ctx: Context, input: File, output: File): Intent? {
    val auth = ctx.packageName + ".files"
    val inUri = FileProvider.getUriForFile(ctx, auth, input)
    val outUri = FileProvider.getUriForFile(ctx, auth, output)
    val intent = Intent("com.android.camera.action.CROP").apply {
        setDataAndType(inUri, "image/*")
        putExtra("crop", "true")
        putExtra("aspectX", 4); putExtra("aspectY", 5)
        putExtra("scale", true); putExtra("scaleUpIfNeeded", true)
        putExtra("return-data", false)
        putExtra("outputFormat", Bitmap.CompressFormat.JPEG.toString())
        putExtra(MediaStore.EXTRA_OUTPUT, outUri)
        clipData = ClipData.newRawUri("photo", outUri).apply { addItem(ClipData.Item(inUri)) }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    }
    val croppers = ctx.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    if (croppers.isEmpty()) return null
    croppers.forEach {
        val pkg = it.activityInfo.packageName
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        ctx.grantUriPermission(pkg, inUri, flags)
        ctx.grantUriPermission(pkg, outUri, flags)
    }
    return intent
}

/** Down to card size (480 px tall at most) as base64 JPEG, cropped to 4:5 if the cropper didn't. */
private fun encodePhoto(file: File): String? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outHeight / (sample * 2) >= 480 && bounds.outWidth / (sample * 2) >= 384) sample *= 2
    val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    // centre-crop to 4:5 when it isn't already close
    val want = 4f / 5f
    val have = raw.width.toFloat() / raw.height
    val cut = when {
        have > want * 1.03f -> { val w = (raw.height * want).toInt(); Bitmap.createBitmap(raw, (raw.width - w) / 2, 0, w, raw.height) }
        have < want / 1.03f -> { val h = (raw.width / want).toInt(); Bitmap.createBitmap(raw, 0, (raw.height - h) / 2, raw.width, h) }
        else -> raw
    }
    val scale = minOf(1f, 480f / cut.height)
    val out = if (scale < 1f) Bitmap.createScaledBitmap(cut, (cut.width * scale).toInt(), 480, true) else cut
    val bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    Base64.encodeToString(bytes, Base64.NO_WRAP)
}.getOrNull()
