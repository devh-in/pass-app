package dev.sexywallet.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.FieldSpec
import dev.sexywallet.data.InputKind
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.Specs
import dev.sexywallet.data.WalletItem
import dev.sexywallet.nfc.LocalCardScanner
import dev.sexywallet.nfc.ScanState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditScreen(
    existing: WalletItem?,
    initialType: ItemType,
    onCancel: () -> Unit,
    onSave: (WalletItem) -> Unit,
    onAddAadhaar: () -> Unit = {},
    onScanIdQr: () -> Unit = {},
    onAddSbi: () -> Unit = {},
    onAddKotak: () -> Unit = {},
    lockType: Boolean = false,
    preset: Map<String, String> = emptyMap(),
) {
    var type by remember { mutableStateOf(existing?.type ?: initialType) }
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var theme by remember { mutableStateOf(existing?.theme ?: 0) }
    val values = remember {
        mutableStateMapOf<String, String>().apply {
            if (existing == null) putAll(preset)
            existing?.fields?.forEach { (k, v) ->
                put(k, if (k == "expiry" && existing.type == ItemType.CARD) v.filter(Char::isDigit) else v)
            }
        }
    }
    // data that isn't an editable field (photo, UIDAI sync info) rides along untouched
    val extras = remember {
        mutableStateMapOf<String, String>().apply {
            existing?.fields?.filterKeys { k -> Specs.of(existing.type).none { it.key == k } }?.let { putAll(it) }
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    val mailboxes by dev.sexywallet.services.mail.Mailboxes.all.collectAsState()

    fun build(): WalletItem {
        val fields = Specs.of(type).associate { spec ->
            val v = values[spec.key].orEmpty().trim()
            spec.key to if (spec.kind == InputKind.EXPIRY && v.length > 2) v.take(2) + "/" + v.drop(2) else v
        }.filterValues { it.isNotBlank() }.let { if (type == existing?.type || extras.isNotEmpty()) extras + it else it }
        val fallbackTitle = when (type) {
            ItemType.UPI -> fields["bank"] ?: fields["upi"]?.substringAfter('@')?.let { "@$it" } ?: "UPI"
            ItemType.CARD -> listOfNotNull(fields["bank"], fields["kind"]).joinToString(" ").ifBlank {
                networkName(dev.sexywallet.data.CardNetwork.detect(fields["number"].orEmpty())).let { if (it.isEmpty()) "Card" else "$it card" }
            }
            ItemType.BANK -> fields["bank"] ?: "Bank account"
            ItemType.ID -> fields["docType"] ?: "Document"
        }
        return (existing ?: WalletItem(type = type, title = "")).copy(
            type = type, title = title.trim().ifBlank { fallbackTitle }, fields = fields, theme = theme,
        )
    }

    fun trySave() {
        val primary = Specs.primaryKey(type)
        val v = values[primary].orEmpty()
        error = when {
            v.isBlank() -> "${Specs.of(type).first { it.key == primary }.label} is required"
            type == ItemType.UPI && !Regex("^[\\w.\\-]{2,256}@[a-zA-Z][a-zA-Z0-9.\\-]{1,64}$").matches(v.trim()) ->
                "A UPI ID looks like name@bank"
            type == ItemType.CARD && v.length < 12 -> "Card number looks too short"
            type == ItemType.CARD && values["expiry"].orEmpty().let { it.isNotEmpty() && (it.length != 4 || it.take(2).toInt() !in 1..12) } ->
                "Expiry should be MM/YY"
            else -> null
        }
        if (error == null) onSave(build())
    }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Cancel", tint = TextMid, modifier = Modifier.size(20.dp)) }
                Text(
                    if (existing == null) when (type) {
                        ItemType.UPI -> "New UPI ID"
                        ItemType.CARD -> "New card"
                        ItemType.BANK -> "New bank account"
                        ItemType.ID -> "New " + (preset["docType"]?.takeIf { it != "Other" } ?: "ID")
                    }
                    else "Edit ${title.ifBlank { type.label }}",
                    color = TextHi, fontSize = 18.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.TextButton(onClick = ::trySave) {
                    Text("Save", color = Brass, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }

            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                WalletCard(build(), revealed = true, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))

                // design and colour; special documents (PAN, Aadhaar, banks) bring their own looks
                Spacer(Modifier.height(16.dp))
                StylePicker(build(), { theme = it }, previewWidth = 150.dp)

                if (existing == null && !lockType) {
                    SectionLabel("Type", top = 8.dp)
                    Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ItemType.entries.forEach { t ->
                            val sel = t == type
                            val shape = RoundedCornerShape(12.dp)
                            Column(
                                Modifier.weight(1f).height(64.dp).clip(shape)
                                    .background(if (sel) Surface2 else Surface1)
                                    .border(1.dp, if (sel) StrokeHi else Stroke, shape)
                                    .clickable { type = t; error = null },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(t.icon(), null, tint = if (sel) TextHi else TextLo, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.height(4.dp))
                                Text(t.label, color = if (sel) TextHi else TextMid, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                if (dev.sexywallet.Extras.BANKS && type == ItemType.BANK && existing == null && !lockType) {
                    ActionBanner("Connect SBI", "Balance, loans, payees and transactions, straight from YONO", "Connect", onAddSbi)
                    Spacer(Modifier.height(10.dp))
                    ActionBanner("Connect Kotak 811", "Balance, ActivMoney sweep, transactions and cashbacks", "Connect", onAddKotak)
                }

                if (type == ItemType.ID && existing == null && !lockType) {
                    ActionBanner("Scan the QR on your card", "Aadhaar or PAN. Fills name, date of birth and photo", "Scan", onScanIdQr)
                    if (dev.sexywallet.Extras.UIDAI) ActionBanner("Add Aadhaar with OTP", "Just your number. Name, address and photo come from UIDAI", "Start", onAddAadhaar)
                }

                ScanPanel(type) { fields ->
                    val specs = Specs.of(type)
                    fields.forEach { (k, raw) ->
                        val spec = specs.firstOrNull { it.key == k } ?: return@forEach
                        val v = if (spec.options.isNotEmpty()) spec.options.firstOrNull { it.equals(raw, true) }
                            ?: spec.options.firstOrNull { raw.contains(it, true) || it.contains(raw, true) } ?: return@forEach
                        else normalize(spec, raw)
                        if (v.isNotBlank()) values[k] = v
                    }
                    error = null
                }

                if (type == ItemType.CARD) {
                    NfcPanel { card ->
                        values["number"] = card.pan
                        if (card.expiry.length == 4) values["expiry"] = card.expiry
                        if (card.holder.isNotBlank() && values["holder"].isNullOrBlank()) values["holder"] = card.holder.uppercase()
                        if (card.kind.isNotBlank() && values["kind"].isNullOrBlank()) values["kind"] = card.kind
                        error = null
                    }
                }

                SectionLabel("Details", top = 24.dp)
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SexyField("Label", title, { title = it }, placeholder = "HDFC primary")
                    Specs.of(type).forEach { spec ->
                        if (spec.options.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(spec.label, color = TextMid, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    spec.options.forEach { opt ->
                                        val sel = values[spec.key] == opt
                                        val shape = RoundedCornerShape(8.dp)
                                        Text(
                                            opt, color = if (sel) Brass else TextMid, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                            modifier = Modifier.clip(shape)
                                                .background(if (sel) Surface2 else Surface1)
                                                .border(1.dp, if (sel) Brass.copy(.6f) else Stroke, shape)
                                                .clickable {
                                                if (existing == null && spec.key == "docType" && opt == "Aadhaar" && !sel) onAddAadhaar()
                                                else values[spec.key] = if (sel) "" else opt
                                            }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            SpecField(spec, values[spec.key].orEmpty()) { values[spec.key] = it; error = null }
                        }
                    }
                }

                if (mailboxes.isNotEmpty()) {
                    SectionLabel("Mail", top = 24.dp)
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        MailLinkFields(extras) { k, v -> if (v.isBlank()) extras.remove(k) else extras[k] = v }
                    }
                }

                error?.let {
                    Text(it, color = Negative, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp))
                }

                Box(
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 24.dp).navigationBarsPadding()
                        .fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
                        .background(Brass).clickable(onClick = ::trySave),
                    contentAlignment = Alignment.Center,
                ) { Text("Save", color = OnBrass, fontWeight = FontWeight.Medium, fontSize = 15.sp, textAlign = TextAlign.Center) }
            }
        }
    }
    BackHandler(onBack = onCancel)
}

@Composable
private fun NfcPanel(onCard: (dev.sexywallet.nfc.EmvCard) -> Unit) {
    val scanner = LocalCardScanner.current ?: return
    val ctx = LocalContext.current
    var state by remember { mutableStateOf(scanner.state()) }
    DisposableEffect(scanner) {
        scanner.start { s ->
            state = s
            if (s is ScanState.Done) onCard(s.card)
        }
        onDispose { scanner.stop() }
    }
    if (state is ScanState.Unsupported) return

    val (title, sub) = when (val s = state) {
        ScanState.NfcOff -> "NFC is off" to "Turn it on to fill details by tapping your card"
        ScanState.Waiting -> "Tap your card on the back of the phone" to "Fills the number and expiry. CVV has to be typed"
        ScanState.Reading -> "Reading card" to "Hold it still"
        is ScanState.Done -> "Read card ${s.card.pan.takeLast(4).let { "•• $it" }}" to
            (s.card.label.ifBlank { "Number and expiry filled" } + ". Tap another card to replace")
        is ScanState.Failed -> "Couldn't read the card" to s.message
        ScanState.Unsupported -> "" to ""
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).fillMaxWidth().clip(shape).background(Surface1)
            .border(1.dp, if (state is ScanState.Done) Brass.copy(.5f) else Stroke, shape)
            .then(if (state is ScanState.NfcOff) Modifier.clickable {
                ctx.startActivity(Intent(AndroidSettings.ACTION_NFC_SETTINGS))
            } else Modifier)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (state is ScanState.Reading) CircularProgressIndicator(color = Brass, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            else Icon(Icons.Rounded.Contactless, null, tint = if (state is ScanState.Done) Brass else TextMid, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = TextMid, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (state is ScanState.NfcOff) Text("Turn on", color = Brass, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** A highlighted shortcut at the top of the editor, like adding an ID from its QR or from UIDAI. */
@Composable
private fun ActionBanner(title: String, subtitle: String, action: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth().clip(shape).background(Surface1)
            .border(1.dp, Brass.copy(.5f), shape).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMid, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(action, color = Brass, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Same clean-up the fields apply while typing, for values coming from a scan. */
private fun normalize(spec: FieldSpec, s: String): String = when (spec.kind) {
    InputKind.NUMBER -> s.filter(Char::isDigit)
    InputKind.CARD_NUMBER -> s.filter(Char::isDigit).take(19)
    InputKind.EXPIRY -> s.filter(Char::isDigit).take(4)
    InputKind.PHONE -> s.filter { it.isDigit() || it == '+' }.takeLast(13)
    InputKind.UPPER -> s.uppercase().let { if (spec.key == "number" || spec.key == "ifsc") it.replace(" ", "") else it }
    InputKind.EMAIL -> s.trim().lowercase()
    InputKind.TEXT -> s.trim()
}

@Composable
private fun ScanPanel(type: ItemType, onFields: (Map<String, String>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var shot by remember { mutableStateOf<android.net.Uri?>(null) }
    // the picker callbacks are memoized, so read the latest type and handler through state
    val currentType by androidx.compose.runtime.rememberUpdatedState(type)
    val currentOnFields by androidx.compose.runtime.rememberUpdatedState(onFields)

    fun read(uri: android.net.Uri) {
        busy = true
        note = null
        scope.launch {
            note = runCatching { dev.sexywallet.ai.Scan.read(ctx, uri, currentType) }.fold(
                { r -> currentOnFields(r.fields); "Filled ${r.fields.size} fields with ${r.via}. Check them before saving" to false },
                { (it.message ?: "Couldn't read the photo") to true },
            )
            busy = false
        }
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(::read) }
    val camera = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicture(),
    ) { ok -> if (ok) shot?.let(::read) }

    val unavailable = dev.sexywallet.ai.Ai.unavailable(ctx)
    val qrOnly = type == ItemType.UPI && unavailable != null
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp).fillMaxWidth().clip(shape).background(Surface1)
            .border(1.dp, Stroke, shape).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(androidx.compose.material.icons.Icons.Outlined.CameraAlt, null, tint = TextMid, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (type == ItemType.UPI) "Scan a QR or photo" else "Scan a photo", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    when {
                        qrOnly -> "Reads UPI QR codes. Turn on AI in Settings for other photos"
                        unavailable != null -> unavailable
                        else -> "AI reads the photo and fills the details below"
                    },
                    color = TextMid, fontSize = 13.sp, lineHeight = 18.sp,
                )
            }
        }
        if (unavailable == null || qrOnly) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Take photo" to {
                    val dir = java.io.File(ctx.cacheDir, "scans").apply { mkdirs() }
                    val f = java.io.File(dir, "scan-${System.currentTimeMillis()}.jpg")
                    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                    shot = uri
                    camera.launch(uri)
                }, "Choose photo" to {
                    pick.launch(androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                }).forEach { (label, action) ->
                    Box(
                        Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).background(Surface2)
                            .border(1.dp, Stroke, RoundedCornerShape(10.dp)).clickable(enabled = !busy) { action() },
                        contentAlignment = Alignment.Center,
                    ) { Text(label, color = if (busy) TextLo else TextHi, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }
        if (busy) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = Brass, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(8.dp))
                Text("Reading the photo", color = TextMid, fontSize = 13.sp)
            }
        }
        note?.let { (msg, err) ->
            Spacer(Modifier.height(12.dp))
            Text(msg, color = if (err) Negative else TextMid, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun SectionLabel(text: String, top: androidx.compose.ui.unit.Dp = 24.dp) {
    Text(text, color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 24.dp, top = top, bottom = 8.dp))
}

@Composable
private fun SpecField(spec: FieldSpec, value: String, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val (kb, cap) = when (spec.kind) {
        InputKind.NUMBER -> (if (spec.sensitive) KeyboardType.NumberPassword else KeyboardType.Number) to KeyboardCapitalization.None
        InputKind.CARD_NUMBER, InputKind.EXPIRY -> KeyboardType.Number to KeyboardCapitalization.None
        InputKind.PHONE -> KeyboardType.Phone to KeyboardCapitalization.None
        InputKind.EMAIL -> KeyboardType.Email to KeyboardCapitalization.None
        InputKind.UPPER -> KeyboardType.Text to KeyboardCapitalization.Characters
        InputKind.TEXT -> KeyboardType.Text to KeyboardCapitalization.Sentences
    }
    val filter: (String) -> String = when (spec.kind) {
        InputKind.NUMBER -> { s -> s.filter(Char::isDigit) }
        InputKind.CARD_NUMBER -> { s -> s.filter(Char::isDigit).take(19) }
        InputKind.EXPIRY -> { s -> s.filter(Char::isDigit).take(4) }
        InputKind.PHONE -> { s -> s.filter { it.isDigit() || it == '+' || it == ' ' }.take(16) }
        InputKind.UPPER -> { s -> s.uppercase() }
        InputKind.EMAIL -> { s -> s.trim().lowercase() }
        InputKind.TEXT -> { s -> s }
    }
    val base: VisualTransformation = when (spec.kind) {
        InputKind.CARD_NUMBER -> CardNumberTransformation
        InputKind.EXPIRY -> ExpiryTransformation
        else -> VisualTransformation.None
    }
    val canHide = spec.sensitive && spec.kind != InputKind.CARD_NUMBER
    SexyField(
        label = spec.label,
        value = value,
        onChange = { onChange(filter(it)) },
        placeholder = spec.placeholder,
        keyboard = KeyboardOptions(keyboardType = kb, capitalization = cap, autoCorrectEnabled = false),
        transform = if (canHide && !show) PasswordVisualTransformation() else base,
        multiline = spec.multiline,
        mono = spec.kind in setOf(InputKind.CARD_NUMBER, InputKind.EXPIRY, InputKind.NUMBER, InputKind.PHONE),
        trailing = if (canHide) {
            {
                IconButton(onClick = { show = !show }) {
                    Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (show) "Hide" else "Show",
                        tint = TextLo, modifier = Modifier.size(18.dp))
                }
            }
        } else null,
    )
}

@Composable
private fun SexyField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    transform: VisualTransformation = VisualTransformation.None,
    multiline: Boolean = false,
    mono: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) ({ Text(placeholder, color = TextLo) }) else null,
        keyboardOptions = keyboard,
        visualTransformation = transform,
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        trailingIcon = trailing,
        textStyle = if (mono) Mono.copy(fontSize = 16.sp, color = TextHi) else TextStyle(fontFamily = Geist, fontSize = 16.sp, color = TextHi),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Brass, unfocusedBorderColor = Stroke,
            focusedContainerColor = Surface1, unfocusedContainerColor = Surface1,
            focusedLabelColor = Brass, unfocusedLabelColor = TextLo, cursorColor = Brass,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

private object CardNumberTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val out = raw.chunked(4).joinToString(" ")
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) =
                (if (offset <= 0) 0 else offset + (offset - 1) / 4).coerceIn(0, out.length)
            override fun transformedToOriginal(offset: Int) = (offset - offset / 5).coerceIn(0, raw.length)
        })
    }
}

private object ExpiryTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val out = if (raw.length > 2) raw.take(2) + "/" + raw.drop(2) else raw
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) =
                (if (offset <= 2 || raw.length <= 2) offset else offset + 1).coerceIn(0, out.length)
            override fun transformedToOriginal(offset: Int) =
                (if (offset <= 2) offset else offset - 1).coerceIn(0, raw.length)
        })
    }
}
