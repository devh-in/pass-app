package dev.sexywallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem

private val fan = listOf(
    WalletItem(type = ItemType.BANK, title = "Savings", theme = 3, fields = mapOf("account" to "50100248193377", "bank" to "HDFC Bank")),
    WalletItem(type = ItemType.UPI, title = "Primary UPI", theme = 2, fields = mapOf("upi" to "you@okaxis", "bank" to "Axis Bank")),
    WalletItem(type = ItemType.CARD, title = "Platinum", theme = 4,
        fields = mapOf("number" to "4718260093114821", "kind" to "Credit", "bank" to "SBI Card")),
)

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Spacer(Modifier.weight(1f))
            // three cards slid partly out of a wallet pocket
            Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                fan.forEachIndexed { i, item ->
                    WalletCard(item, Modifier.graphicsLayer {
                        translationY = i * 56.dp.toPx()
                    })
                }
            }
            Spacer(Modifier.height(144.dp))
            Text(dev.sexywallet.Extras.APP_NAME, fontSize = 28.sp, fontWeight = FontWeight.Medium, color = TextHi)
            Spacer(Modifier.height(4.dp))
            Text("Unlock to see your UPI IDs, cards, accounts and IDs", fontSize = 14.sp, color = TextMid)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(TextHi).clickable(onClick = onUnlock),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Fingerprint, null, tint = Ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Unlock", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
