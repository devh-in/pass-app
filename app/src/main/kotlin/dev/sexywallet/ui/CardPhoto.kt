package dev.sexywallet.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp

/** A holder's photo on a card face (base64 JPEG/WebP/PNG), blurred until the card is revealed. */
@Composable
fun CardPhoto(b64: String, revealed: Boolean, background: Color, ink: Color, modifier: Modifier = Modifier) {
    val bmp: ImageBitmap? = remember(b64) {
        if (b64.isBlank()) null else runCatching {
            val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.clip(shape).background(background).border(1.dp, ink.copy(.10f), shape), contentAlignment = Alignment.Center) {
        if (bmp != null) {
            Image(
                bmp, "Photo", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(if (revealed) Modifier else Modifier.blur(12.dp)),
            )
        } else {
            Icon(Icons.Outlined.Person, null, tint = ink.copy(.4f), modifier = Modifier.size(30.dp))
        }
    }
}
