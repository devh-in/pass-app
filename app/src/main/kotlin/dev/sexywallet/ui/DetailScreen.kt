package dev.sexywallet.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flip
import dev.sexywallet.services.mail.mailLink
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.CardNetwork
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.Specs
import dev.sexywallet.data.WalletItem
import dev.sexywallet.data.groupDigits

/**
 * The sheet under an open card: everything about the item in one outlined surface. It scrolls together
 * with the card, and pulling it down past its top closes the card (see [PullToClose]).
 */
@Composable
fun DetailPanel(
    item: WalletItem,
    revealAll: Boolean,
    onUpdate: (WalletItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Stroke, shape).padding(bottom = 24.dp)) {
        // grabber: the sheet can be pulled down to close
        Box(
            Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).width(36.dp).height(4.dp)
                .clip(RoundedCornerShape(2.dp)).background(TextLo.copy(alpha = .5f)),
        )
        if (item.type == ItemType.UPI && item["upi"].isNotBlank()) UpiQrSlip(item)

        if (item.isAadhaar())
            dev.sexywallet.Extras.AadhaarPanel(item, onUpdate, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))

        if (dev.sexywallet.Extras.hasPanel(item)) dev.sexywallet.Extras.Panel(item, revealAll, onUpdate, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        else FieldList(item, revealAll, Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
        if (!dev.sexywallet.Extras.noMail(item)) MailLinkRow(item, onUpdate, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))

        if (item["qrSource"].isNotEmpty()) {
            Text(
                "From the " + item["qrSource"] + when (item["qrVerified"]) {
                    "yes" -> " · signature verified"
                    "no" -> " · signature didn't verify"
                    else -> ""
                },
                color = if (item["qrVerified"] == "no") Negative else TextMid, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp),
            )
        }
        Text(
            "Added " + java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(item.createdAt),
            color = TextLo, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp),
        )
    }
}

/** Every field of the item, masked until revealed, each with reveal and copy. */
@Composable
private fun FieldList(item: WalletItem, revealAll: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(Surface2).border(1.dp, Stroke, shape)) {
        val specs = Specs.of(item.type).filter { item[it.key].isNotBlank() }
        val network = if (item.type == ItemType.CARD) CardNetwork.detect(item["number"]) else ""
        if (network.isNotBlank()) {
            FieldRow("Network", networkName(network), null, revealAll, copyable = false)
            if (specs.isNotEmpty()) HorizontalDivider(color = Stroke)
        }
        specs.forEachIndexed { i, spec ->
            val raw = item[spec.key]
            val pretty = if (spec.key == "number" && (item.type == ItemType.CARD || item.isAadhaar())) groupDigits(raw) else raw
            val mono = spec.sensitive || spec.key in setOf("ifsc", "phone", "expiry", "dob", "issued", "upi")
            // option fields (document type, card type, account type) aren't personal, everything else is hidden
            val masked = if (spec.options.isNotEmpty() || spec.key == "bank") null else Masks.field(spec.key, raw, item.type)
            FieldRow(spec.label, pretty, masked, revealAll, copyValue = raw, mono = mono, sensitiveCopy = spec.sensitive)
            if (i != specs.lastIndex) HorizontalDivider(color = Stroke)
        }
        if (specs.isEmpty() && network.isEmpty()) {
            Text("No details yet. Hold the card to edit.", color = TextMid, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
        }
    }
}

/** Confirms deleting an item. */
@Composable
fun DeleteDialog(title: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete $title?", fontWeight = FontWeight.Medium) },
        text = { Text("It can only come back from a backup", color = TextMid) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete", color = Negative) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextHi) } },
        containerColor = Surface2,
        shape = RoundedCornerShape(20.dp),
    )
}

private val SlipInk = Color(0xFF171717)
private val SlipMid = Color(0xFF6B6B70)

/** A white paper slip with the payment QR, like the stand at a shop counter. */
@Composable
private fun UpiQrSlip(item: WalletItem) {
    val ctx = LocalContext.current
    val uri = remember(item["upi"], item["name"]) { upiUri(item["upi"], item["name"]) }
    val qr = remember(uri) { qrBitmap(uri, dark = 0xFF171717.toInt()) }
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFFAFAF8)).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Scan to pay", color = SlipInk, fontWeight = FontWeight.Medium, fontSize = 17.sp)
        if (item["name"].isNotBlank()) Text(item["name"], color = SlipMid, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        Image(qr, "UPI QR code", Modifier.size(208.dp))
        Spacer(Modifier.height(12.dp))
        Text(item["upi"], style = Mono, color = SlipInk, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SlipButton("Copy ID", Icons.Outlined.ContentCopy, primary = false) { copyToClipboard(ctx, "UPI ID", item["upi"], false) }
            SlipButton("Share", Icons.Outlined.Share, primary = true) {
                shareUpiImage(ctx, item["upi"], item["name"])
            }
        }
    }
}

@Composable
private fun SlipButton(label: String, icon: ImageVector, primary: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.height(40.dp).clip(shape)
            .then(if (primary) Modifier.background(SlipInk) else Modifier.border(1.dp, SlipInk.copy(.14f), shape))
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (primary) Color.White else SlipInk, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = if (primary) Color.White else SlipInk, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

@Composable
private fun FieldRow(
    label: String,
    value: String,
    masked: String?,           // what to show while hidden; null means never hidden
    revealAll: Boolean,
    copyValue: String = value,
    mono: Boolean = false,
    copyable: Boolean = true,
    sensitiveCopy: Boolean = true,
) {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    val visible = masked == null || show || revealAll
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp).height(64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextLo, fontSize = 12.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                if (visible) value else masked.orEmpty(),
                color = TextHi, fontSize = 15.sp, maxLines = 1,
                style = if (mono) Mono else TextStyle.Default,
            )
        }
        if (masked != null && !revealAll) {
            IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide" else "Show",
                    tint = TextLo, modifier = Modifier.size(18.dp))
            }
        }
        if (copyable) {
            IconButton(onClick = { copyToClipboard(ctx, label, copyValue, sensitiveCopy) }) {
                Icon(Icons.Outlined.ContentCopy, "Copy $label", tint = TextLo, modifier = Modifier.size(18.dp))
            }
        }
    }
}
