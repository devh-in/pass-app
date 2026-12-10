package dev.sexywallet.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLEncoder

fun qrBitmap(text: String, size: Int = 720, dark: Int = 0xFF0B0B12.toInt()): ImageBitmap {
    val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) dark else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}

fun upiUri(vpa: String, name: String): String {
    fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    return buildString {
        append("upi://pay?pa=").append(enc(vpa.trim()))
        if (name.isNotBlank()) append("&pn=").append(enc(name.trim()))
        append("&cu=INR")
    }
}

/**
 * Share a UPI id as a picture: a clean card with the QR, the name and the id, so whoever gets it can scan it straight
 * from the chat. The pay link rides along as text for apps that take both.
 */
fun shareUpiImage(ctx: Context, vpa: String, name: String) {
    val uri = upiUri(vpa, name)
    val w = 1080; val h = 1400
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(0xFF111114.toInt())
    val card = RectF(70f, 70f, w - 70f, h - 70f)
    c.drawRoundRect(card, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFAFAF8.toInt() })
    val ink = 0xFF16161A.toInt()
    fun text(t: String, y: Float, size: Float, color: Int, bold: Boolean = false, mono: Boolean = false) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size; textAlign = Paint.Align.CENTER
            typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        var s = t
        while (p.measureText(s) > card.width() - 100 && s.length > 4) s = s.dropLast(2) + "…"
        c.drawText(s, w / 2f, y, p)
    }
    text("Scan to pay", 220f, 62f, ink, bold = true)
    if (name.isNotBlank()) text(name, 300f, 46f, 0xFF55555C.toInt())
    val q = qrBitmap(uri, 760, ink).asAndroidBitmap()
    c.drawBitmap(q, (w - 760) / 2f, 360f, null)
    text(vpa, 1210f, 44f, ink, mono = true)
    text("Any UPI app works", 1280f, 34f, 0xFF8A8A92.toInt())
    val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
    val f = File(dir, "upi-${vpa.substringBefore('@').filter { it.isLetterOrDigit() }}.png")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val send = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, u)
        .putExtra(Intent.EXTRA_TEXT, "Pay ${name.ifBlank { "me" }} on UPI: $vpa\n$uri")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // the clip carries the read grant through the chooser and gives it an image preview
    send.clipData = android.content.ClipData.newRawUri("UPI QR", u)
    ctx.startActivity(Intent.createChooser(send, "Share UPI QR").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .also { it.clipData = send.clipData })
}
