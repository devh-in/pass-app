package dev.sexywallet

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.WalletItem
import dev.sexywallet.ui.SpecialCard
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo

/** The public app: no bank integrations, and Aadhaar's services are UIDAI's own site. */
object Extras {
    const val APP_NAME = "DevH Password Manager"
    const val BANKS = false
    const val UIDAI = false

    val designs: List<SpecialCard> = emptyList()
    val bankSamples: List<WalletItem> = emptyList()

    fun takeIntent(act: MainActivity, i: Intent?) {}

    @Composable
    fun Overlay(items: List<WalletItem>, onUpdate: (WalletItem) -> Unit, act: MainActivity?) {}

    fun onDelete(ctx: Context, item: WalletItem) {}

    fun routes(r: String) = false

    @Composable
    fun Route(r: String, items: List<WalletItem>, go: (String) -> Unit, add: (WalletItem) -> Unit) {}

    fun hasPanel(item: WalletItem) = false

    @Composable
    fun Panel(item: WalletItem, revealAll: Boolean, onUpdate: (WalletItem) -> Unit, modifier: Modifier) {}

    fun noMail(item: WalletItem) = false

    /** Locking biometrics, downloading e-Aadhaar and the rest happen on UIDAI's own site, in the browser. */
    @Composable
    fun AadhaarPanel(item: WalletItem, onUpdate: (WalletItem) -> Unit, modifier: Modifier) {
        val ctx = LocalContext.current
        val shape = RoundedCornerShape(16.dp)
        Row(
            modifier.fillMaxWidth().clip(shape).border(1.dp, Stroke, shape)
                .clickable {
                    runCatching {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://myaadhaar.uidai.gov.in/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("myAadhaar", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Lock biometrics, download e-Aadhaar, update address: on UIDAI's site", color = TextLo, fontSize = 13.sp)
            }
            Spacer(Modifier.width(12.dp))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = TextLo, modifier = Modifier.size(20.dp))
        }
    }

    fun balance(item: WalletItem): Pair<Long, String>? = null

    fun canPay(items: List<WalletItem>) = false

    @Composable
    fun QuickPay(items: List<WalletItem>, onUpdate: (WalletItem) -> Unit, onClose: () -> Unit) {}
    @Composable
    fun PayPreview(onClose: () -> Unit) {}
}
