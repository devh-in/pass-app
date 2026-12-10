package dev.sexywallet.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import dev.sexywallet.data.ItemType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.URLDecoder

/** Turns a photo of a card or document into wallet fields. */
object Scan {
    data class Result(val fields: Map<String, String>, val via: String)

    suspend fun read(ctx: Context, uri: Uri, type: ItemType): Result = withContext(Dispatchers.Default) {
        val bmp = load(ctx, uri)
        if (type == ItemType.UPI) upiFromQr(bmp)?.let { return@withContext Result(it, "QR code") }
        val jpeg = jpeg(bmp, 1280)
        val reply = Ai.ask(ctx, prompt(type), jpeg)
        dev.sexywallet.services.DebugLog.line("scan reply: $reply")
        val json = Ai.jsonFrom(reply) ?: error("AI didn't return the details, try a sharper photo")
        val fields = json.keys().asSequence().associateWith { json.optString(it).trim() }
            .filterValues { it.isNotBlank() && !it.equals("null", true) }
        if (fields.isEmpty()) error("Nothing readable found in the photo")
        Result(fields, if (AiSettings(ctx).mode == AiMode.LOCAL) "on-device AI" else "cloud AI")
    }

    private fun prompt(type: ItemType): String {
        val (what, keys) = when (type) {
            ItemType.CARD -> "a debit or credit card" to """
                "number": card number, digits only
                "holder": name printed on the card
                "expiry": expiry as MMYY digits only
                "bank": issuing bank
                "kind": one of Debit, Credit, Prepaid, Forex""".trimIndent()
            ItemType.UPI -> "a UPI payment QR code, sticker or screenshot" to """
                "upi": the UPI ID, like name@bank
                "name": payee name
                "bank": bank or app name
                "phone": mobile number, digits only""".trimIndent()
            ItemType.BANK -> "a bank passbook, cheque or account details" to """
                "bank": bank name
                "holder": account holder name
                "account": account number, digits only
                "ifsc": IFSC code
                "branch": branch name
                "accType": one of Savings, Current, Salary, NRE, NRO, FD""".trimIndent()
            ItemType.ID -> "an Indian identity document (Aadhaar, PAN, driving licence, passport, voter ID, ABHA)" to """
                "docType": one of Aadhaar, PAN, Driving Licence, Passport, Voter ID, ABHA, Other
                "number": document number exactly as printed, without spaces
                "name": name of the holder
                "dob": date of birth as DD/MM/YYYY
                "gender": Male, Female or Transgender, only if that word is printed on the document
                "address": full address if printed
                "issued": issue date as DD/MM/YYYY
                "expiry": valid until date as DD/MM/YYYY""".trimIndent()
        }
        return "This photo shows $what. Read it carefully and reply with only a JSON object with these keys:\n$keys\n" +
            "Use an empty string for anything not clearly visible. Do not guess or invent values."
    }

    private fun load(ctx: Context, uri: Uri): Bitmap =
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > 2400) d.setTargetSampleSize(longest / 2400 + 1)
            }
        } else {
            ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
        }

    fun jpeg(src: Bitmap, maxSide: Int): ByteArray {
        val scale = maxSide.toFloat() / maxOf(src.width, src.height)
        val b = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private fun upiFromQr(bmp: Bitmap): Map<String, String>? {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val text = runCatching {
            MultiFormatReader().decode(
                BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, px))),
                mapOf(DecodeHintType.TRY_HARDER to true),
            ).text
        }.getOrNull() ?: return null
        if (!text.startsWith("upi://", true)) return null
        val q = text.substringAfter('?', "").split('&').mapNotNull {
            val k = it.substringBefore('=')
            val v = it.substringAfter('=', "")
            if (v.isEmpty()) null else k.lowercase() to URLDecoder.decode(v, "UTF-8")
        }.toMap()
        val upi = q["pa"] ?: return null
        return buildMap {
            put("upi", upi)
            q["pn"]?.let { put("name", it) }
        }
    }
}
