package dev.sexywallet.ui.pw

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.pw.GenOptions
import dev.sexywallet.pw.PwField
import dev.sexywallet.pw.PwGenerator
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.Totp
import dev.sexywallet.pw.UriMatch
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.ui.graphics.Color
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Ink
import dev.sexywallet.ui.Mono
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.OnBrass
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.copyToClipboard
import dev.sexywallet.ui.press
import kotlinx.coroutines.launch

/** New or edit. [onDone] gets the saved id, or null when backed out. */
@Composable
fun PwEditor(id: String?, onDone: (String?) -> Unit, startKind: PwKind? = null, startFolder: String = "") {
    val orig = remember(id) { id?.let { PwSession.get(it) } }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var kind by remember { mutableStateOf(orig?.kind ?: startKind ?: PwKind.LOGIN) }
    var title by remember { mutableStateOf(orig?.title.orEmpty()) }
    var user by remember { mutableStateOf(orig?.username.orEmpty()) }
    var pass by remember { mutableStateOf(orig?.password.orEmpty()) }
    val uris = remember { mutableStateListOf<String>().apply { addAll(orig?.uris?.ifEmpty { null } ?: listOf("")) } }
    var totp by remember { mutableStateOf(orig?.totp.orEmpty()) }
    var notes by remember { mutableStateOf(orig?.notes.orEmpty()) }
    var folder by remember { mutableStateOf(orig?.folder ?: startFolder) }
    var reprompt by remember { mutableStateOf(orig?.reprompt ?: false) }
    val rules = remember { mutableStateListOf<UriMatch>().apply { addAll((orig?.uris?.ifEmpty { null } ?: listOf("")).map { u -> orig?.uriMatch?.get(u) ?: UriMatch.DEFAULT }) } }
    var ruleFor by remember { mutableStateOf<Int?>(null) }
    var pickFolder by remember { mutableStateOf(false) }
    var genUser by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val fields = remember { mutableStateListOf<PwField>().apply { addAll(orig?.fields.orEmpty()) } }
    val card = remember { mutableStateOf(orig?.card ?: emptyMap()) }
    var gen by remember { mutableStateOf(false) }
    var pickApp by remember { mutableStateOf(false) }
    var userFocused by remember { mutableStateOf(false) }
    // usernames and emails already in the vault, most used first
    val knownUsers = remember {
        PwSession.items.value.mapNotNull { it.username.trim().takeIf { u -> u.isNotEmpty() } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }
    var saving by remember { mutableStateOf(false) }


    fun build(): PwItem {
        val base = orig ?: PwItem()
        val pairs = uris.mapIndexed { n, u -> u.trim() to (rules.getOrNull(n) ?: UriMatch.DEFAULT) }.filter { it.first.isNotEmpty() }
            .map { (u, r) -> (if ("://" in u || u.startsWith("androidapp:") || r == UriMatch.REGEX) u else "https://$u") to r }
        val cleanUris = pairs.map { it.first }.distinct()
        val autoTitle = title.trim().ifBlank { cleanUris.firstOrNull()?.let { dev.sexywallet.pw.hostOf(it) } ?: user.ifBlank { kindName(kind) } }
        return base.copy(
            kind = kind, title = autoTitle, username = user.trim(), password = pass, uris = if (kind == PwKind.LOGIN) cleanUris else emptyList(),
            totp = if (kind == PwKind.LOGIN) totp.trim() else "", notes = notes, folder = folder.trim(),
            fields = fields.filter { it.name.isNotBlank() || it.value.isNotBlank() },
            reprompt = reprompt,
            uriMatch = if (kind == PwKind.LOGIN) pairs.filter { it.second != UriMatch.DEFAULT }.toMap() else emptyMap(),
            card = if (kind == PwKind.CARD) card.value.filterValues { it.isNotBlank() } else emptyMap(),
            updated = System.currentTimeMillis(),
        )
    }
    // anything typed that isn't saved yet? (times aside)
    val dirty = remember(title, user, pass, totp, notes, folder, reprompt, kind, uris.toList(), rules.toList(), fields.toList(), card.value) {
        if (orig == null) title.isNotBlank() || user.isNotBlank() || pass.isNotEmpty() || notes.isNotBlank() || card.value.isNotEmpty() ||
            fields.any { it.value.isNotBlank() } || uris.any { it.isNotBlank() } || totp.isNotBlank()
        else build().copy(updated = 0) != orig.copy(updated = 0)
    }
    BackHandler { if (dirty) discard = true else onDone(orig?.id) }
    // logins already saved for this site under the same username
    val twin = remember(user, uris.toList(), kind) {
        if (kind != PwKind.LOGIN || user.isBlank()) null else {
            val hosts = uris.mapNotNull { dev.sexywallet.pw.hostOf(it) }.toSet()
            PwSession.items.value.firstOrNull { it.id != orig?.id && it.kind == PwKind.LOGIN && it.username.equals(user.trim(), true) && it.hosts.any { h -> h in hosts } }
        }
    }
    val canSave = title.isNotBlank() || user.isNotBlank() || pass.isNotEmpty() || uris.any { it.isNotBlank() } || notes.isNotBlank() || card.value.isNotEmpty()

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.Rounded.Close, "Cancel") { if (dirty) discard = true else onDone(orig?.id) }
                Text(if (orig == null) "New ${kindName(kind).lowercase()}" else "Edit", color = TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f))
                Box(
                    Modifier.padding(end = 8.dp).clip(RoundedCornerShape(18.dp)).background(if (canSave) Brass else Surface2)
                        .press(enabled = canSave && !saving) {
                            saving = true
                            scope.launch {
                                val it = build()
                                runCatching { PwSession.upsert(it) }
                                    .onSuccess { _ -> onDone(it.id) }
                                    .onFailure { e -> saving = false; android.widget.Toast.makeText(ctx, e.message ?: "Couldn't save", android.widget.Toast.LENGTH_LONG).show() }
                            }
                        }.padding(horizontal = 18.dp, vertical = 9.dp),
                ) { Text("Save", color = if (canSave) OnBrass else TextLo, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                if (orig == null) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PwKind.entries.filter { !it.isWallet }.forEach { k -> Chip(kindName(k), k == kind) { kind = k } }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                PwInput("Name", title, { title = it })
                Spacer(Modifier.height(12.dp))
                AnimatedContent(kind, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "kind") { k ->
                    Column {
                        when (k) {
                            PwKind.LOGIN -> {
                                PwInput("Username or email", user, { user = it }, Modifier.onFocusChanged { userFocused = it.isFocused }, keyboard = KeyboardType.Email, trailing = {
                                    Icon(Icons.Rounded.AutoAwesome, "Generate a username", tint = TextLo,
                                        modifier = Modifier.size(40.dp).clip(CircleShape).press { genUser = true }.padding(10.dp))
                                })
                                twin?.let { t ->
                                    Text("You already have “${t.title}” for this site as ${t.username}", color = Color(0xFFFFA94D), fontSize = 12.sp,
                                        modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                                }
                                val suggestions = remember(user, knownUsers) {
                                    val t = user.trim().lowercase()
                                    knownUsers.filter { val k = it.lowercase(); k != t && (t.isEmpty() || t in k) }
                                        .sortedBy { if (it.lowercase().startsWith(t)) 0 else 1 }.take(8)
                                }
                                AnimatedVisibility(userFocused && suggestions.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        suggestions.forEach { u -> Chip(u, false) { user = u } }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                PwInput("Password", pass, { pass = it }, secret = true, trailing = {
                                    Icon(Icons.Rounded.AutoAwesome, "Generate", tint = Brass,
                                        modifier = Modifier.size(40.dp).clip(CircleShape).press { gen = true }.padding(10.dp))
                                })
                                AnimatedVisibility(pass.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                    StrengthBar(pass, Modifier.padding(start = 4.dp, top = 10.dp))
                                }
                                Spacer(Modifier.height(20.dp))
                                SectionLabel("Websites & apps")
                                uris.forEachIndexed { n, u ->
                                    Box(Modifier.padding(bottom = 10.dp)) {
                                        fun remove() { if (uris.size > 1) { uris.removeAt(n); if (n < rules.size) rules.removeAt(n) } else { uris[n] = ""; if (rules.isNotEmpty()) rules[0] = UriMatch.DEFAULT } }
                                        if (u.startsWith(APP_SCHEME)) AppUriRow(u) { remove() }
                                        else Column {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                val rule = rules.getOrNull(n) ?: UriMatch.DEFAULT
                                                PwInput("Website", u, { uris[n] = it }, Modifier.weight(1f), keyboard = KeyboardType.Uri, mono = rule == UriMatch.REGEX,
                                                    error = rule == UriMatch.REGEX && u.isNotBlank() && runCatching { Regex(u) }.isFailure)
                                                if (uris.size > 1) Icon(Icons.Rounded.Close, "Remove", tint = TextLo,
                                                    modifier = Modifier.padding(start = 4.dp).size(40.dp).clip(CircleShape).press { remove() }.padding(10.dp))
                                            }
                                            val rule = rules.getOrNull(n) ?: UriMatch.DEFAULT
                                            Text("Match: " + (if (rule == UriMatch.DEFAULT) "default (${PwSession.defaultMatch.label.lowercase()})" else rule.label.lowercase()),
                                                color = if (rule == UriMatch.NEVER) Negative else if (rule == UriMatch.DEFAULT) TextLo else Brass, fontSize = 12.sp,
                                                modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).press { ruleFor = n }.padding(horizontal = 6.dp, vertical = 4.dp))
                                        }
                                    }
                                }
                                Row {
                                    AddRow("Add website") { uris.add(""); rules.add(UriMatch.DEFAULT) }
                                    Spacer(Modifier.width(8.dp))
                                    AddRow("Pick an app", Icons.Rounded.Apps) { pickApp = true }
                                }
                                Spacer(Modifier.height(16.dp))
                                PwInput("Authenticator key (TOTP)", totp, { totp = it }, mono = true, error = totp.isNotBlank() && Totp.parse(totp) == null)
                                if (totp.isNotBlank() && Totp.parse(totp) == null)
                                    Text("Paste the setup key or an otpauth:// link", color = Negative, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
                            }
                            PwKind.CARD -> {
                                fun put(k: String, v: String) { card.value = card.value + (k to v) }
                                PwInput("Cardholder name", card.value["holder"].orEmpty(), { put("holder", it) })
                                Spacer(Modifier.height(12.dp))
                                PwInput("Card number", card.value["number"].orEmpty(), { v -> put("number", v.filter { it.isDigit() }.take(19)); put("brand", brandOf(v)) },
                                    keyboard = KeyboardType.Number, mono = true)
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    PwInput("MM", card.value["expMonth"].orEmpty(), { v -> put("expMonth", v.filter { it.isDigit() }.take(2)) }, Modifier.weight(1f), keyboard = KeyboardType.Number, mono = true)
                                    PwInput("YYYY", card.value["expYear"].orEmpty(), { v -> put("expYear", v.filter { it.isDigit() }.take(4)) }, Modifier.weight(1f), keyboard = KeyboardType.Number, mono = true)
                                    PwInput("CVV", card.value["code"].orEmpty(), { v -> put("code", v.filter { it.isDigit() }.take(4)) }, Modifier.weight(1f), secret = true, keyboard = KeyboardType.NumberPassword)
                                }
                                val num = card.value["number"].orEmpty()
                                val mm = card.value["expMonth"]?.toIntOrNull(); val yy = card.value["expYear"]?.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
                                val now = java.util.Calendar.getInstance()
                                val warn = when {
                                    num.length >= 12 && !luhn(num) -> "That card number doesn't check out; look for a typo"
                                    mm != null && mm !in 1..12 -> "The month should be 01 to 12"
                                    mm != null && yy != null && (yy < now.get(java.util.Calendar.YEAR) || (yy == now.get(java.util.Calendar.YEAR) && mm < now.get(java.util.Calendar.MONTH) + 1)) -> "This card has expired"
                                    else -> null
                                }
                                if (warn != null) Text(warn, color = Color(0xFFFFA94D), fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                            }
                            PwKind.IDENTITY -> {
                                FieldPreset(fields, listOf("Name", "Email", "Phone", "Address", "Company", "Date of birth", "PAN", "Aadhaar", "Passport", "Licence", "SSN"),
                                    hide = setOf("Aadhaar", "Passport", "SSN"))
                            }
                            PwKind.UPI, PwKind.BANK, PwKind.ID -> {}
                            PwKind.SSH -> {
                                FieldPreset(fields, listOf("Private key", "Public key", "Fingerprint"), hide = setOf("Private key"))
                            }
                            PwKind.NOTE -> {}
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                PwInput(if (kind == PwKind.NOTE) "Note" else "Notes", notes, { notes = it }, multiline = true)
                if (kind == PwKind.LOGIN || kind == PwKind.NOTE || kind == PwKind.CARD) {
                    Spacer(Modifier.height(20.dp))
                    SectionLabel("Custom fields")
                    fields.forEachIndexed { n, f -> CustomField(f, { fields[n] = it }, { fields.removeAt(n) }) }
                    AddRow("Add a field") { fields.add(PwField("", "")) }
                }
                Spacer(Modifier.height(20.dp))
                SectionLabel("Item options")
                Group {
                    ActionRow(Icons.Outlined.Folder, "Folder", folder.ifBlank { "None" }) { pickFolder = true }
                    Row(Modifier.fillMaxWidth().press { reprompt = !reprompt }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, null, tint = TextMid, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Master password re-prompt", color = TextHi, fontSize = 15.sp)
                            Text("Ask again before showing, copying or filling secrets", color = TextMid, fontSize = 12.sp)
                        }
                        Toggle(reprompt)
                    }
                }
                Spacer(Modifier.height(48.dp).navigationBarsPadding())
            }
        }
    }

    if (gen) GeneratorSheet(onDismiss = { gen = false }, onUse = { pass = it })
    if (genUser) GeneratorSheet(onDismiss = { genUser = false }, onUse = { user = it }, username = true)
    if (pickFolder) FolderPickerSheet(folder, onDismiss = { pickFolder = false }) { folder = it }
    ruleFor?.let { n -> MatchSheet(rules.getOrNull(n) ?: UriMatch.DEFAULT, onDismiss = { ruleFor = null }) { m ->
        while (rules.size <= n) rules.add(UriMatch.DEFAULT); rules[n] = m } }
    if (discard) ConfirmSheet("Discard changes?", "What you typed here won't be saved.", "Discard", danger = true, onDismiss = { discard = false }) { onDone(orig?.id) }
    if (pickApp) AppPickerSheet(
        taken = uris.filter { it.startsWith(APP_SCHEME) }.map { it.removePrefix(APP_SCHEME).substringBefore('/') }.toSet(),
        onDismiss = { pickApp = false },
    ) { pkg ->
        val blank = uris.indexOfLast { it.isBlank() }
        if (blank >= 0) uris[blank] = APP_SCHEME + pkg else { uris.add(APP_SCHEME + pkg); rules.add(UriMatch.DEFAULT) }
        if (title.isBlank()) dev.sexywallet.ui.pw.Apps.label(ctx, pkg)?.let { title = it }
    }
}

@Composable
private fun SectionLabel(t: String) {
    Text(t.uppercase(), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp,
        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
}

@Composable
private fun AddRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Rounded.Add, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(12.dp)).press(onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Brass, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Brass, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Named fields an identity or SSH key always shows, kept in [fields]. */
@Composable
private fun FieldPreset(fields: MutableList<PwField>, names: List<String>, hide: Set<String> = emptySet()) {
    names.forEach { n ->
        val idx = fields.indexOfFirst { it.name == n }
        val v = if (idx >= 0) fields[idx].value else ""
        PwInput(n, v, { nv ->
            val i = fields.indexOfFirst { it.name == n }
            if (i >= 0) fields[i] = fields[i].copy(value = nv) else fields.add(PwField(n, nv, n in hide))
        }, secret = n in hide, mono = n.contains("key") || n == "Fingerprint", multiline = n.endsWith("key") && n !in hide || n == "Address")
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun CustomField(f: PwField, onChange: (PwField) -> Unit, onRemove: () -> Unit) {
    Column(Modifier.padding(bottom = 12.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Stroke, RoundedCornerShape(16.dp)).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PwInput("Label", f.name, { onChange(f.copy(name = it)) }, Modifier.weight(1f))
            Icon(Icons.Rounded.Close, "Remove", tint = TextLo, modifier = Modifier.padding(start = 4.dp).size(40.dp).clip(CircleShape).press(onClick = onRemove).padding(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        PwInput("Value", f.value, { onChange(f.copy(value = it)) }, secret = f.hidden)
        Row(Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).press { onChange(f.copy(hidden = !f.hidden)) }.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).clip(RoundedCornerShape(6.dp)).background(if (f.hidden) Brass else Surface2))
            Spacer(Modifier.width(8.dp))
            Text("Hidden", color = TextMid, fontSize = 13.sp)
        }
    }
}

/** The Luhn checksum every card number carries. */
fun luhn(n: String): Boolean {
    val d = n.filter { it.isDigit() }
    if (d.length < 12) return false
    var sum = 0
    d.reversed().forEachIndexed { i, c -> var v = c - '0'; if (i % 2 == 1) { v *= 2; if (v > 9) v -= 9 }; sum += v }
    return sum % 10 == 0
}
