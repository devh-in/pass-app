package dev.sexywallet.ui.pw

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.pw.PwHealth
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.PwSearch
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.PwState
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Ease
import dev.sexywallet.ui.Ink
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.OnBrass
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Passwords area, with its own back stack. Routes:
 *  ""                      the vault
 *  item:<id>               one entry (live or in the trash)
 *  edit:<id>               editor
 *  new[:KIND[:folder]]     a fresh entry
 *  group:<spec>            a filtered list (see [GroupSpec])
 *  trash, codes, health, folders, generator, settings
 */
@Composable
fun PasswordsScreen(start: String = "", onBack: () -> Unit, onWallet: (String) -> Unit = {}) {
    var saved by rememberSaveable { mutableStateOf(start) }
    val stack = remember(saved) { if (saved.isEmpty()) emptyList() else saved.split('\u0001') }
    val top = stack.lastOrNull().orEmpty()
    val state by PwSession.state.collectAsState()
    if (state != PwState.UNLOCKED && saved.isNotEmpty()) saved = ""
    var forward by remember { mutableStateOf(true) }

    fun go(r: String) { forward = true; saved = (stack + r).joinToString("\u0001") }
    fun back() { if (stack.size <= 1 && start.isNotEmpty() || stack.isEmpty()) onBack() else { forward = false; saved = stack.dropLast(1).joinToString("\u0001") } }
    /** Swap the top route (editor → the item it saved), so back skips the editor. */
    fun replace(r: String?) {
        val next = stack.dropLast(1) + listOfNotNull(r)
        if (next.isEmpty() && start.isNotEmpty()) onBack() else { forward = false; saved = next.joinToString("\u0001") }
    }

    val nav = remember(saved) {
        PwNav(go = ::go, back = ::back, replace = ::replace)
    }

    androidx.compose.runtime.CompositionLocalProvider(LocalWalletNav provides onWallet) {
    Box(Modifier.fillMaxSize().background(Ink)) {
        PwGate {
            AnimatedContent(
                top,
                transitionSpec = {
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(tween(380, easing = Ease)) { dir * it / 5 } + fadeIn(tween(300))) togetherWith
                        (slideOutHorizontally(tween(300, easing = Ease)) { -dir * it / 8 } + fadeOut(tween(180)))
                },
                label = "pw",
            ) { s ->
                when {
                    s.isEmpty() -> VaultHome(onBack, nav)
                    s.startsWith("item:") -> PwDetail(s.removePrefix("item:"), nav)
                    s.startsWith("new") -> {
                        val parts = s.split(':')
                        val kind = parts.getOrNull(1)?.let { runCatching { PwKind.valueOf(it) }.getOrNull() }
                        PwEditor(null, onDone = { id -> nav.replace(id?.let { "item:$it" }) }, startKind = kind, startFolder = parts.getOrNull(2).orEmpty())
                    }
                    s.startsWith("edit:") -> PwEditor(s.removePrefix("edit:"), onDone = { nav.back() })
                    s.startsWith("group:") -> GroupPage(GroupSpec.parse(s.removePrefix("group:")), nav)
                    s == "trash" -> TrashPage(nav)
                    s == "codes" -> CodesPage(nav)
                    s == "health" -> HealthPage(nav)
                    s == "folders" -> FoldersPage(nav)
                    s == "generator" -> GeneratorPage(nav)
                    s == "settings" -> PwSettingsPage(onBack = nav.back, nav = nav)
                    s == "sync" -> PassSyncPage(nav)
                }
            }
        }
        // only the gate needs its own way out; the inner pages handle back themselves
        if (state != PwState.UNLOCKED) {
            Box(Modifier.statusBarsPadding().padding(8.dp).size(48.dp).clip(CircleShape).press(onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextHi, modifier = Modifier.size(22.dp))
            }
            BackHandler(onBack = onBack)
        }
    }
    }
}

class PwNav(val go: (String) -> Unit, val back: () -> Unit, val replace: (String?) -> Unit)

/** What a [GroupPage] lists. */
sealed class GroupSpec(val title: String, val key: String) {
    class Kind(val kind: PwKind) : GroupSpec(kindPlural(kind), "kind:${kind.name}")
    class Folder(val name: String) : GroupSpec(name, "folder:$name")
    data object NoFolder : GroupSpec("No folder", "nofolder")
    data object Favourites : GroupSpec("Favourites", "fav")
    data object Passkeys : GroupSpec("Passkeys", "passkeys")
    data object Protected : GroupSpec("Protected items", "reprompt")

    fun test(i: PwItem): Boolean = when (this) {
        is Kind -> i.kind == kind
        is Folder -> i.folder.equals(name, true)
        NoFolder -> i.folder.isBlank()
        Favourites -> i.favorite
        Passkeys -> i.passkeys.isNotEmpty()
        Protected -> i.reprompt
    }

    companion object {
        fun parse(s: String): GroupSpec = when {
            s.startsWith("kind:") -> Kind(runCatching { PwKind.valueOf(s.removePrefix("kind:")) }.getOrDefault(PwKind.LOGIN))
            s.startsWith("folder:") -> Folder(s.removePrefix("folder:"))
            s == "nofolder" -> NoFolder
            s == "fav" -> Favourites
            s == "passkeys" -> Passkeys
            else -> Protected
        }
    }
}

fun kindPlural(k: PwKind) = when (k) {
    PwKind.LOGIN -> "Logins"; PwKind.NOTE -> "Secure notes"; PwKind.CARD -> "Cards"; PwKind.IDENTITY -> "Identities"; PwKind.SSH -> "SSH keys"
    PwKind.UPI -> "UPI"; PwKind.BANK -> "Banks"; PwKind.ID -> "IDs"
}

fun kindIconFilled(k: PwKind): ImageVector = when (k) {
    PwKind.LOGIN -> Icons.Outlined.Key; PwKind.NOTE -> Icons.Outlined.StickyNote2; PwKind.CARD -> Icons.Outlined.CreditCard
    PwKind.IDENTITY -> Icons.Outlined.Person; PwKind.SSH -> Icons.Outlined.Terminal
    PwKind.UPI, PwKind.BANK, PwKind.ID -> kindIcon(k)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultHome(onBack: () -> Unit, nav: PwNav) {
    val items by PwSession.items.collectAsState()
    val trash by PwSession.trash.collectAsState()
    val shared by dev.sexywallet.pw.SharedPass.items.collectAsState()
    val sharedSorted = remember(shared) { shared.sortedWith(compareBy({ it.folder.lowercase() }, { it.title.lowercase() })) }
    val meta by PwSession.meta.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    val importer = rememberImporter()
    var actionsFor by remember { mutableStateOf<PwItem?>(null) }
    var newFolder by remember { mutableStateOf(false) }

    val hits by produceState(remember { emptyList<dev.sexywallet.pw.Hit>() }, items, query) {
        if (query.isBlank()) { value = emptyList(); return@produceState }
        kotlinx.coroutines.delay(60)
        value = withContext(Dispatchers.Default) { PwSearch.search(items, query) }
    }
    val searching = query.isNotBlank()
    val favs = remember(items) { sortItems(items.filter { it.favorite }) }
    val folders = remember(items, meta) { PwSession.folders(items, meta) }
    val health = remember(items) { PwHealth.of(items) }
    val codes = remember(items) { items.count { it.totp.isNotBlank() } }
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120 } }

    BackHandler { if (searching) query = "" else onBack() }

    Box(Modifier.fillMaxSize().background(Ink)) {
        // a warm glow behind the title, fading as the list scrolls
        Box(Modifier.fillMaxWidth().height(320.dp).graphicsLayer { alpha = if (scrolled) 0f else 1f }
            .background(Brush.radialGradient(listOf(Brass.copy(.09f), Color.Transparent), center = Offset(200f, 60f), radius = 900f)))
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
                val a by animateFloatAsState(if (scrolled) 1f else 0f, tween(220), label = "t")
                Text("Vault", color = TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = a; translationY = (1 - a) * 12f })
                IconBtn(Icons.Outlined.Lock, "Lock now") { PwSession.lock() }
                IconBtn(Icons.Outlined.Settings, "Settings") { nav.go("settings") }
            }
            LazyColumn(state = list, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 120.dp)) {
                item(key = "title") {
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        Text("Vault", color = TextHi, fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
                        Text(countLine(items), color = TextMid, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
                    }
                }
                stickyHeader(key = "search") {
                    Column(Modifier.fillMaxWidth().background(Ink).padding(horizontal = 20.dp).padding(bottom = 8.dp)) {
                        SearchPill(query, { query = it }, if (items.isEmpty()) "Search" else "Search ${items.size} items")
                    }
                }
                if (searching) {
                    if (hits.isEmpty()) item(key = "none") { NoMatch(query) }
                    items(hits, key = { it.item.id }) { h ->
                        PwRow(h.item, Modifier.animateItem().padding(horizontal = 12.dp), h.titleSpans, h.subSpans, onMore = { actionsFor = h.item }) {
                            focus.clearFocus(); nav.go("item:${h.item.id}")
                        }
                    }
                } else if (items.isEmpty() && trash.isEmpty()) {
                    item(key = "empty") { EmptyVault(onImport = importer, onNew = { nav.go("new") }) }
                } else {
                    item(key = "sync") { PassSyncBanner(nav) }
                    item(key = "hero") {
                        Column(Modifier.padding(horizontal = 20.dp).padding(top = 6.dp)) {
                            if (health.total > 0) HealthHero(health.score, health.weak.size, health.reusedItems.size, health.unsecured.size) { nav.go("health") }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ToolTile(Icons.Outlined.AutoAwesome, "Generator", "Passwords & usernames", Modifier.weight(1f)) { nav.go("generator") }
                                ToolTile(Icons.Outlined.Timer, "Codes", if (codes == 0) "No 2FA keys yet" else "$codes live", Modifier.weight(1f)) { nav.go("codes") }
                            }
                        }
                    }
                    if (favs.isNotEmpty()) {
                        item(key = "favh") { Label("Favourites", favs.size) }
                        items(favs, key = { "f" + it.id }) { i ->
                            PwRow(i, Modifier.animateItem().padding(horizontal = 12.dp), onMore = { actionsFor = i }) { nav.go("item:${i.id}") }
                        }
                    }
                    item(key = "types") {
                        Label("Types")
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Group {
                                val wallet = LocalWalletNav.current
                                listOf(PwKind.CARD, PwKind.UPI, PwKind.BANK, PwKind.ID, PwKind.LOGIN, PwKind.NOTE, PwKind.IDENTITY, PwKind.SSH).forEach { k ->
                                    val n = items.count { it.kind == k }
                                    if (n > 0 || !k.isWallet) NavRow(kindIconFilled(k), kindPlural(k), n, hueOf(k.name)) {
                                        if (k.isWallet) wallet("tab:${k.name}") else nav.go("group:kind:${k.name}")
                                    }
                                }
                                val pk = items.count { it.passkeys.isNotEmpty() }
                                if (pk > 0) NavRow(Icons.Outlined.Fingerprint, "Passkeys", pk, Brass) { nav.go("group:passkeys") }
                            }
                        }
                    }
                    if (shared.isNotEmpty()) {
                        item(key = "sharedh") { Label("Shared with you", shared.size) }
                        items(sharedSorted, key = { it.id }) { i ->
                            PwRow(i, Modifier.animateItem().padding(horizontal = 12.dp)) { nav.go("item:${i.id}") }
                        }
                    }
                    item(key = "folders") {
                        Row(Modifier.fillMaxWidth().padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { Label("Folders", folders.size.takeIf { it > 0 }) }
                            Icon(Icons.Rounded.CreateNewFolder, "New folder", tint = TextMid,
                                modifier = Modifier.padding(top = 10.dp).size(36.dp).clip(CircleShape).press { newFolder = true }.padding(8.dp))
                        }
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Group {
                                folders.forEach { f -> NavRow(Icons.Outlined.Folder, f, items.count { it.folder.equals(f, true) }, hueOf(f)) { nav.go("group:folder:$f") } }
                                NavRow(Icons.Outlined.FolderOff, "No folder", items.count { it.folder.isBlank() }, TextLo) { nav.go("group:nofolder") }
                            }
                        }
                    }
                    item(key = "trash") {
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Group { NavRow(Icons.Outlined.Delete, "Trash", trash.size, Negative) { nav.go("trash") } }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(items.isNotEmpty() || trash.isNotEmpty(), Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(24.dp),
            enter = scaleIn(spring(.6f, Spring.StiffnessMediumLow)) + fadeIn(), exit = scaleOut() + fadeOut()) {
            NewFab { nav.go("new") }
        }
    }
    actionsFor?.let { ItemActionsSheet(it, nav) { actionsFor = null } }
    if (newFolder) FolderNameSheet("New folder", "", onDismiss = { newFolder = false }) { PwSession.addFolder(it) }
}

@Composable
fun NewFab(onClick: () -> Unit) {
    Box(
        Modifier.size(62.dp).shadow(18.dp, CircleShape, spotColor = Brass, ambientColor = Brass).clip(CircleShape)
            .background(BrassGrad).press(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Add, "New", tint = OnBrass, modifier = Modifier.size(28.dp)) }
}

/** Items in the user's chosen order. */
fun sortItems(list: List<PwItem>, sort: String = PwSession.sort): List<PwItem> = when (sort) {
    "edited" -> list.sortedByDescending { it.updated }
    "used" -> list.sortedWith(compareByDescending<PwItem> { it.lastUsed }.thenBy { it.title.lowercase() })
    "created" -> list.sortedByDescending { it.created }
    else -> list.sortedWith(compareBy<PwItem> { it.title.lowercase() }.thenBy { it.username.lowercase() })
}

@Composable
fun NoMatch(query: String) {
    Column(Modifier.fillMaxWidth().padding(top = 64.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Nothing matches “$query”", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Text("Search looks at names, usernames, websites, notes and fields", color = TextLo, fontSize = 13.sp,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

/** The score ring and what's dragging it down. */
@Composable
private fun HealthHero(score: Int, weak: Int, reused: Int, unsecured: Int, onClick: () -> Unit) {
    val good = score >= 90
    val tint = when { score >= 90 -> Color(0xFF38D9A9); score >= 60 -> Color(0xFFFFD43B); else -> Negative }
    val a by animateFloatAsState(score / 100f, tween(900, easing = Ease), label = "score")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(tint.copy(.14f), Surface1, Surface1)))
            .border(1.dp, tint.copy(.22f), RoundedCornerShape(24.dp)).press(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(64.dp).drawBehind {
            val s = 6.dp.toPx()
            drawCircle(Surface2, radius = size.minDimension / 2 - s / 2, style = DStroke(s))
            drawArc(tint, -90f, 360f * a, false, topLeft = Offset(s / 2, s / 2), size = size.copy(size.width - s, size.height - s), style = DStroke(s, cap = StrokeCap.Round))
        }, contentAlignment = Alignment.Center) {
            Text("$score", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(if (good) "Vault in great shape" else "Vault health", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            val parts = buildList {
                if (weak > 0) add("$weak weak"); if (reused > 0) add("$reused reused"); if (unsecured > 0) add("$unsecured on http")
            }
            Text(if (parts.isEmpty()) "No weak or reused passwords. Check for breaches inside." else parts.joinToString(" · "),
                color = TextMid, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TextLo)
    }
}

@Composable
private fun ToolTile(icon: ImageVector, title: String, sub: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(20.dp))
            .press(onClick = onClick).padding(16.dp),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(Brass.copy(.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Brass, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Text(sub, color = TextMid, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row that leads somewhere: tinted icon, label, count, chevron. */
@Composable
fun NavRow(icon: ImageVector, label: String, count: Int?, tint: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().press(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(label, color = TextHi, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text("$count", color = TextLo, fontSize = 14.sp)
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TextLo, modifier = Modifier.size(20.dp))
    }
}

private fun countLine(items: List<PwItem>): String {
    if (items.isEmpty()) return "Encrypted with your master password"
    val logins = items.count { it.kind == PwKind.LOGIN }
    val wallet = items.count { it.kind.isWallet }
    val pk = items.sumOf { it.passkeys.size }
    return buildList {
        if (wallet > 0) add("$wallet in wallet")
        add("$logins login${if (logins == 1) "" else "s"}")
        if (pk > 0) add("$pk passkey${if (pk == 1) "" else "s"}")
        val other = items.size - logins - wallet
        if (other > 0) add("$other other")
    }.joinToString(" · ")
}

@Composable
fun Label(t: String, count: Int? = null) {
    Row(Modifier.padding(start = 24.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t.uppercase(), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
        if (count != null) Text("  $count", color = TextLo.copy(.7f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, tint: Color = TextHi, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).press(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Text(label, color = if (selected) OnBrass else TextMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(shape).background(if (selected) Brass else Surface1)
            .border(1.dp, if (selected) Brass else Stroke, shape).press(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}

@Composable
fun MoreBtn(onClick: () -> Unit) {
    Icon(Icons.Rounded.MoreVert, "More", tint = TextLo, modifier = Modifier.size(40.dp).clip(CircleShape).press(onClick = onClick).padding(10.dp))
}

@Composable
private fun EmptyVault(onImport: () -> Unit, onNew: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(20.dp).padding(top = 12.dp)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2B2416), Color(0xFF16130D))))
                .border(1.dp, Brass.copy(.25f), RoundedCornerShape(26.dp)).padding(24.dp),
        ) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Brass.copy(.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Download, null, tint = Brass, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("Bring your passwords", color = TextHi, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            Text("From Bitwarden (.json, also password-protected, or .csv), 1Password (.1pux or .csv), or any browser's CSV export. Passkeys and folders from Bitwarden come along too.",
                color = TextMid, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(20.dp))
            BrassButton("Import a file", onClick = onImport)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(20.dp))
                .press(onClick = onNew).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Surface2), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, null, tint = TextHi, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Add one yourself", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text("A login, card, note, identity or SSH key", color = TextMid, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Then turn on autofill and passkeys in settings", color = TextLo, fontSize = 12.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}
