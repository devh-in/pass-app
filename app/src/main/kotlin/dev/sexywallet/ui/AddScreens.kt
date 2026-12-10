package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem
import kotlinx.coroutines.delay

/** What the + button can add, for now. */
enum class AddKind { BANK, ID, CARD }

// sample items, only ever drawn (masked) as artwork on the add screens
private val SamplePan = WalletItem(type = ItemType.ID, title = "PAN",
    fields = mapOf("docType" to "PAN", "number" to "ABCDE1234F", "name" to "YOUR NAME", "dob" to "01/01/2000"))
private val SampleAadhaar = WalletItem(type = ItemType.ID, title = "Aadhaar",
    fields = mapOf("docType" to "Aadhaar", "number" to "999988887777", "name" to "Your Name", "dob" to "01/01/2000"))
private fun sampleCard(theme: Int, kind: String = "Credit") = WalletItem(type = ItemType.CARD, title = "$kind card", theme = theme,
    fields = mapOf("kind" to kind, "number" to "4111111111114242", "holder" to "YOUR NAME", "expiry" to "08/31"))

/** The + button's landing page: one big tile per kind of thing, each opening its own screen. */
@Composable
fun AddHub(onPick: (AddKind) -> Unit, onClose: () -> Unit) {
    // the card tile shuffles through designs and colours, to show off what's on offer
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1800); tick++ } }
    val front = themeOf(CardDesign.entries[(tick + 1) % CardDesign.entries.size], (tick * 3 + 2) % Skins.size)
    val behind = themeOf(CardDesign.entries[(tick + 4) % CardDesign.entries.size], (tick * 3 + 7) % Skins.size)

    AddPage(title = "Add to wallet", subtitle = "Pick what you're adding. Each one has its own setup.", back = false, onBack = onClose) {
        dev.sexywallet.Extras.bankSamples.takeIf { it.size >= 2 }?.let { (back, front) ->
            HubTile(0, Icons.Outlined.AccountBalance, "Bank account", "Link Kotak 811, SBI, HDFC or slice. Balance, transactions, payments",
                listOf("Kotak 811", "SBI", "HDFC", "slice"), Color(0xFFE2272C), back, front, { onPick(AddKind.BANK) })
        }
        HubTile(1, Icons.Outlined.Badge, "ID card", if (dev.sexywallet.Extras.UIDAI) "Aadhaar from UIDAI, PAN from its QR, and every other ID" else "Aadhaar and PAN from their QR, and every other ID",
            listOf("Aadhaar", "PAN", "DL", "Passport"), Color(0xFF3E7BFA), SampleAadhaar, SamplePan, { onPick(AddKind.ID) })
        HubTile(2, Icons.Outlined.CreditCard, "Credit or debit card", "Tap it on the phone, scan a photo, or type it in",
            listOf("${CardDesign.entries.size} designs", "${Skins.size} colours"), Brass, sampleCard(behind, "Debit"), sampleCard(front), { onPick(AddKind.CARD) })
    }
}

/** Adding an ID: PAN and Aadhaar, each with its preferred way first. */
@Composable
fun AddIdScreen(onPanScan: () -> Unit, onPanManual: () -> Unit, onAadhaarUidai: () -> Unit, onAadhaarScan: () -> Unit,
                onOther: (String) -> Unit, onBack: () -> Unit) {
    AddPage(title = "Add an ID", subtitle = "Stored encrypted, with a key kept in this phone's secure hardware.", onBack = onBack) {
        if (dev.sexywallet.Extras.UIDAI) OptionCard(0, SampleAadhaar, "Aadhaar", "Name, address and photo come from UIDAI with an OTP to your number", tag = "UIDAI") {
            PrimaryAction("Get it from UIDAI", onAadhaarUidai)
            Spacer(Modifier.height(8.dp))
            SecondaryAction("Scan the Aadhaar QR instead", onAadhaarScan)
        } else OptionCard(0, SampleAadhaar, "Aadhaar", "Scan the secure QR on your Aadhaar letter, PVC card or e-Aadhaar PDF: name, photo and address, read on this phone", tag = "QR") {
            PrimaryAction("Scan Aadhaar QR", onAadhaarScan)
        }
        OptionCard(1, SamplePan, "PAN", "Scan the QR on the back of the card, or read a photo of it") {
            PrimaryAction("Scan PAN QR", onPanScan)
            Spacer(Modifier.height(8.dp))
            SecondaryAction("Photo or type it in", onPanManual)
        }
        OptionCard(2, SampleDl, "Any other ID", "Driving licence, passport, voter ID and the rest. Type it in or read a photo") {
            OTHER_IDS.chunked(2).forEachIndexed { i, row ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { d -> Box(Modifier.weight(1f)) { SecondaryAction(d) { onOther(d) } } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private val OTHER_IDS = listOf("Driving Licence", "Passport", "Voter ID", "ABHA", "DigiLocker", "Other")
private val SampleDl = WalletItem(type = ItemType.ID, title = "Driving Licence",
    fields = mapOf("docType" to "Driving Licence", "number" to "KA01 20190012345", "name" to "Your Name", "dob" to "01/01/2000"))

// ---------------------------------------------------------------- building blocks

@Composable
internal fun AddPage(title: String, subtitle: String, back: Boolean = true, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Ink)
            .background(Brush.radialGradient(listOf(Brass.copy(.07f), Color.Transparent), radius = 900f,
                center = androidx.compose.ui.geometry.Offset(900f, -100f))),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(if (back) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close, if (back) "Back" else "Close",
                        tint = TextHi, modifier = Modifier.size(22.dp))
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Text(title, color = TextHi, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
                    modifier = Modifier.padding(start = 4.dp))
                Spacer(Modifier.height(6.dp))
                Text(subtitle, color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 4.dp, end = 24.dp))
                Spacer(Modifier.height(24.dp))
                Column(verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
                Spacer(Modifier.height(24.dp))
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
    BackHandler(onBack = onBack)
}

/** Slides and fades a block in, staggered by its [index]. */
@Composable
private fun Modifier.enter(index: Int): Modifier {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(60L * index); a.animateTo(1f, tween(520, easing = Ease)) }
    return graphicsLayer { alpha = a.value; translationY = (1f - a.value) * 60f }
}

@Composable
private fun HubTile(
    index: Int, icon: ImageVector, title: String, subtitle: String, tags: List<String>, accent: Color,
    back: WalletItem, front: WalletItem, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier.enter(index).fillMaxWidth().height(184.dp).clip(shape)
            .background(Brush.linearGradient(listOf(Surface2, Surface1)))
            .background(Brush.radialGradient(listOf(accent.copy(.18f), Color.Transparent), radius = 520f,
                center = androidx.compose.ui.geometry.Offset(1100f, 120f)))
            .border(1.dp, Brush.linearGradient(listOf(StrokeHi, Stroke)), shape)
            .clickable(onClick = onClick),
    ) {
        // fanned cards bleeding off the right edge
        MiniCard(back, 168.dp, Modifier.align(Alignment.CenterEnd).offset(x = 70.dp, y = (-14).dp).graphicsLayer { rotationZ = -14f; alpha = .85f })
        MiniCard(front, 168.dp, Modifier.align(Alignment.CenterEnd).offset(x = 56.dp, y = 26.dp).graphicsLayer { rotationZ = -4f })
        Column(Modifier.fillMaxSize().padding(20.dp).padding(end = 120.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(accent.copy(.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(title, color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, color = TextMid, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                tags.forEach { Tag(it) }
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = TextLo, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun OptionCard(index: Int, sample: WalletItem, title: String, subtitle: String, tag: String? = null, actions: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.enter(index).fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Stroke, shape).padding(16.dp),
    ) {
        WalletCard(sample, shadow = true)
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(title, color = TextHi, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
            if (tag != null) { Spacer(Modifier.width(8.dp)); Tag(tag, Brass) }
        }
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = TextMid, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(16.dp))
        actions()
    }
}

@Composable
internal fun PrimaryAction(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().height(50.dp).clip(shape).background(Brass).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = OnBrass, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
internal fun SecondaryAction(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().height(46.dp).clip(shape).background(Surface2).border(1.dp, Stroke, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

@Composable
private fun Tag(text: String, tint: Color = TextMid) {
    Text(text, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(tint.copy(.10f)).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** A full-size card drawn small, so its layout matches the real thing. */
@Composable
private fun MiniCard(item: WalletItem, width: Dp, modifier: Modifier = Modifier) {
    Box(modifier.width(width)) {
        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.586f), contentAlignment = Alignment.Center) {
            val full = 340.dp
            val k = maxWidth / full
            Box(Modifier.requiredSize(full, full / 1.586f).graphicsLayer { scaleX = k; scaleY = k }) {
                WalletCard(item, shadow = true)
            }
        }
    }
}
