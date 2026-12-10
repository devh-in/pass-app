package dev.sexywallet.services.idqr

import android.graphics.Bitmap
import android.util.Base64
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem
import java.io.ByteArrayOutputStream

/** Turns a decoded ID QR into a wallet item. The Android half of the decoders (images need Bitmap). */
object IdQrImport {
    /**
     * The card for this document: the existing one if there is one (same PAN, or an Aadhaar whose number
     * ends with the QR's digits), updated with what the QR carries; otherwise a new card.
     */
    fun toItem(result: IdQrResult, existing: List<WalletItem>, newTheme: Int): WalletItem {
        val qrNumber = result.fields["number"].orEmpty()
        val match = existing.firstOrNull { item ->
            item.type == ItemType.ID && item["docType"] == result.docType && item["number"].isNotEmpty() &&
                (item["number"] == qrNumber || (result.partialNumber && item["number"].endsWith(qrNumber)))
        }
        val fields = HashMap(match?.fields.orEmpty())
        fields.putAll(fields(result))
        // the Aadhaar Secure QR has only the last 4 digits: never replace a full number with them
        if (result.partialNumber && match != null && match["number"].length > qrNumber.length) fields["number"] = match["number"]
        return match?.copy(fields = fields)
            ?: WalletItem(type = ItemType.ID, title = result.docType, fields = fields, theme = newTheme)
    }

    private fun fields(r: IdQrResult): Map<String, String> = buildMap {
        putAll(r.fields)
        r.photo?.let { photo -> photoBase64(photo)?.let { put("photo", it) } }
        put("qrSource", r.format)
        put("qrVerified", when (r.verified) { true -> "yes"; false -> "no"; null -> "" })
        put("qrScannedAt", System.currentTimeMillis().toString())
    }.filterValues { it.isNotEmpty() }

    /** Photos are stored as base64 images the platform can decode: WebP as is, JPEG 2000 converted to JPEG. */
    private fun photoBase64(photo: QrPhoto): String? = runCatching {
        val bytes = when (photo.type) {
            QrPhoto.Type.WEBP -> photo.bytes
            QrPhoto.Type.JPEG2000 -> {
                val img = Jp2Decoder.decode(photo.bytes)
                val bmp = Bitmap.createBitmap(img.pixels, img.width, img.height, Bitmap.Config.ARGB_8888)
                ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
            }
        }
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrNull()
}
