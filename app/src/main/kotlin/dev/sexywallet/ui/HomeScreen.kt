package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.ui.zIndex
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.WalletItem
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

@Composable
fun HomeScreen(
    items: List<WalletItem>,
    encrypted: Boolean,
    demo: Boolean,
    showBalance: Boolean = true,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    onEdit: (WalletItem) -> Unit,
    onDelete: (WalletItem) -> Unit,
    onReorder: (List<String>) -> Unit,
    onUpdate: (WalletItem) -> Unit,
    tab: String = "all",
    onTab: (String) -> Unit = {},
    onVault: (String) -> Unit = {},
) {
    // one tab row for everything: wallet types show the card stack, vault kinds a list
    val filter: ItemType? = ItemType.entries.firstOrNull { it.name == tab }
    val vaultItems by dev.sexywallet.pw.PwSession.items.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var quickPay by rememberSaveable { mutableStateOf(false) }
    val payable = remember(items) { dev.sexywallet.Extras.canPay(items) }
    var previewPay by remember { mutableStateOf(false) }
    if (previewPay) dev.sexywallet.Extras.PayPreview { previewPay = false }

    val shown = items.filter { filter == null || it.type == filter }
    val vaultTabs = remember(vaultItems) { VaultTab.entries.filter { t -> vaultItems.any { t.test(it) } } }
    val vaultTab = VaultTab.entries.firstOrNull { it.name == tab }
    // a tab whose last item went away falls back to All
    LaunchedEffect(tab, items, vaultTabs) {
        if (tab != "all" && filter == null && vaultTab == null) onTab("all")
        if (filter != null && items.none { it.type == filter }) onTab("all")
        if (vaultTab != null && vaultTab !in vaultTabs) onTab("all")
    }
    val tabs = remember(items, vaultTabs) { listOf("all") + ItemType.entries.filter { t -> items.any { it.type == t } }.map { it.name } + vaultTabs.map { it.name } }
    val swipeMin = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(Modifier.fillMaxSize().background(Ink).then(if (selectedId == null && tabs.size > 1) Modifier.pointerInput(tabs) {
        // swipe sideways anywhere on home to step through All, UPI, Bank, IDs…
        var dx = 0f
        detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
            if (abs(dx) > swipeMin) {
                val at = tabs.indexOf(tab).coerceAtLeast(0)
                val next = (at + if (dx < 0) 1 else -1).coerceIn(0, tabs.lastIndex)
                if (next != at) { onTab(tabs[next]); haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
            }
        }) { _, d -> dx += d }
    } else Modifier)) {
        var headerH by remember { mutableIntStateOf(0) }
        val money = remember(items, showBalance) { if (showBalance) moneyIn(items) else null }
        var showMoney by rememberSaveable { mutableStateOf(false) }
        val types = ItemType.entries.filter { t -> items.any { it.type == t } }
        val header = @Composable {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerH = it.height }.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(remember { java.text.SimpleDateFormat("EEE · d MMM", java.util.Locale.getDefault()).format(java.util.Date()).uppercase() },
                        style = Mono, color = TextLo, fontSize = 12.sp, letterSpacing = 1.6.sp, modifier = Modifier.weight(1f))
                    if (dev.sexywallet.Extras.BANKS && dev.sexywallet.BuildConfig.BUILD_TYPE == "beta") HeaderTag("TEST PAY", Positive) { previewPay = true }
                    if (demo) HeaderTag("DEMO", Brass)
                    else if (!encrypted) HeaderTag("NOT ENCRYPTED", Negative, onSettings)
                }
                if (money != null) {
                    // the one number worth opening a wallet for
                    Row(
                        Modifier.padding(start = 24.dp, end = 20.dp, top = 10.dp)
                            .clickable(remember { MutableInteractionSource() }, null) { showMoney = !showMoney },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (showMoney) rupees(money.first, decimals = false) else "₹ ••••••", color = TextHi, fontSize = 40.sp,
                            fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp, style = Mono, maxLines = 1, modifier = Modifier.weight(1f, false))
                        Spacer(Modifier.width(12.dp))
                        Row(Modifier.clip(CircleShape).background(Surface2).border(1.dp, Stroke, CircleShape).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (showMoney) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null, tint = TextMid, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (showMoney) "Hide" else "Show", color = TextMid, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                    Text("in " + money.second, color = TextLo, fontSize = 13.sp, maxLines = 1,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp))
                } else {
                    Text("Wallet", color = TextHi, fontSize = 40.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.5).sp,
                        modifier = Modifier.padding(start = 24.dp, top = 8.dp))
                }
                AnimatedVisibility(searching, enter = fadeIn(tween(200, easing = Ease)), exit = fadeOut(tween(150))) {
                    SearchField(query, focus = searching) { query = it }
                }
                if (tabs.size > 2 || (tabs.size == 2 && vaultTabs.isNotEmpty())) Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    TypeTab("All", tab == "all") { onTab("all") }
                    types.forEach { t -> TypeTab(t.plural, filter == t) { onTab(if (filter == t) "all" else t.name) } }
                    vaultTabs.forEach { t -> TypeTab(t.label, vaultTab == t) { onTab(if (vaultTab == t) "all" else t.name) } }
                } else Spacer(Modifier.height(14.dp))
            }
        }

        if (query.isNotBlank()) {
            UnifiedResults(query, items, vaultItems, header, onWallet = { id -> searching = false; query = ""; onTab("all"); onSelect(id) }, onVault = onVault)
        } else if (vaultTab != null) {
            VaultTabList(vaultTab, vaultItems, header, onVault)
        } else if (shown.isEmpty()) {
            Column(Modifier.fillMaxSize()) {
                header()
                EmptyState(items.isEmpty() && vaultItems.isEmpty(), Modifier.weight(1f).fillMaxWidth(), onAdd)
            }
        } else {
            WalletStack(
                items = shown,
                headerHeightPx = headerH,
                selectedId = selectedId,
                onSelect = onSelect,
                header = header,
                onEdit = onEdit,
                onDelete = onDelete,
                onReorder = onReorder,
                onUpdate = onUpdate,
            )
        }

        if (quickPay) dev.sexywallet.Extras.QuickPay(items, onUpdate) { quickPay = false }

        // search, add, settings: one dock where the thumb is, gone while a card is pulled out
        AnimatedVisibility(
            (items.isNotEmpty() || vaultItems.isNotEmpty()) && selectedId == null,
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(200f),
            enter = fadeIn(tween(250, delayMillis = 200)), exit = fadeOut(tween(120)),
        ) {
            Row(
                Modifier.navigationBarsPadding().padding(bottom = 18.dp)
                    .shadow(24.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(CircleShape).background(Color(0xFF1F1F21)).border(1.dp, StrokeHi, CircleShape).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DockIcon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, if (searching) "Close search" else "Search") {
                    searching = !searching; if (!searching) query = ""
                }
                if (payable) Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF2E2E33), Color(0xFF1A1A1D))))
                        .border(1.dp, StrokeHi, CircleShape).clickable { quickPay = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.QrCodeScanner, "Scan and pay", tint = TextHi, modifier = Modifier.size(22.dp)) }
                Row(
                    Modifier.height(48.dp).clip(CircleShape).background(Brass).clickable(onClick = onAdd).padding(start = 18.dp, end = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = OnBrass, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add", color = OnBrass, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                DockIcon(Icons.Outlined.Shield, "Vault") { onVault("") }
                DockIcon(Icons.Outlined.Settings, "Settings", onSettings)
            }
        }
    }
}

/** Total in the linked bank accounts, and where it sits ("Kotak 811 · SBI"). Null when no bank has synced. */
private fun moneyIn(items: List<WalletItem>): Pair<Long, String>? {
    val parts = items.mapNotNull(dev.sexywallet.Extras::balance)
    if (parts.isEmpty()) return null
    return parts.sumOf { it.first } to parts.map { it.second }.distinct().joinToString(" · ")
}

@Composable
private fun HeaderTag(text: String, color: Color, onClick: (() -> Unit)? = null) {
    Text(text, color = color, fontSize = 11.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold, style = Mono,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, color.copy(.4f), RoundedCornerShape(6.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** Vault kinds that get their own home tab, next to UPI, Cards, Banks and IDs. */
enum class VaultTab(val label: String, val test: (dev.sexywallet.pw.PwItem) -> Boolean) {
    LOGIN("Logins", { it.kind == dev.sexywallet.pw.PwKind.LOGIN }),
    TOTP("2FA", { it.totp.isNotBlank() }),
    PASSKEY("Passkeys", { it.passkeys.isNotEmpty() }),
    NOTE("Notes", { it.kind == dev.sexywallet.pw.PwKind.NOTE }),
    IDENTITY("Identities", { it.kind == dev.sexywallet.pw.PwKind.IDENTITY }),
    SSH("SSH keys", { it.kind == dev.sexywallet.pw.PwKind.SSH }),
}

/** A vault tab on home: the same header, then that kind's entries. 2FA shows live codes. */
@Composable
private fun VaultTabList(t: VaultTab, all: List<dev.sexywallet.pw.PwItem>, header: @Composable () -> Unit, onVault: (String) -> Unit) {
    val list = remember(all, t) { dev.sexywallet.ui.pw.sortItems(all.filter(t.test)) }
    var actionsFor by remember { mutableStateOf<dev.sexywallet.pw.PwItem?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    if (t == VaultTab.TOTP) LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(500) } }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 140.dp)) {
        item(key = "h") { header() }
        items(list.size, key = { list[it].id }) { i ->
            val it = list[i]
            dev.sexywallet.ui.pw.PwRow(it, Modifier.padding(horizontal = 12.dp), onMore = { actionsFor = it }, trailing = if (t == VaultTab.TOTP) ({
                val code = dev.sexywallet.pw.Totp.parse(it.totp)?.code(now)
                if (code != null && !it.reprompt) Text(code.chunked(3).joinToString(" "), style = Mono, color = Brass, fontSize = 18.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { dev.sexywallet.pw.PwClipboard.copy(ctx, "One-time code", code, sensitive = true) }.padding(6.dp))
            }) else null) { onVault("item:${it.id}") }
        }
    }
    actionsFor?.let { a -> dev.sexywallet.ui.pw.ItemActionsSheet(a, dev.sexywallet.ui.pw.PwNav(go = { r -> onVault(r) }, back = {}, replace = {})) { actionsFor = null } }
}

/** Search across the whole vault: wallet entries and passwords, codes, notes, passkeys together. */
@Composable
private fun UnifiedResults(query: String, wallet: List<WalletItem>, vault: List<dev.sexywallet.pw.PwItem>, header: @Composable () -> Unit,
                           onWallet: (String) -> Unit, onVault: (String) -> Unit) {
    // demo cards aren't in the vault; search them as wallet entries too
    val pool = remember(wallet, vault) {
        val ids = vault.map { it.id }.toSet()
        vault + wallet.filter { it.id !in ids }.map { dev.sexywallet.pw.WalletBridge.toPw(it, null) }
    }
    val hits by androidx.compose.runtime.produceState(emptyList<dev.sexywallet.pw.Hit>(), pool, query) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { dev.sexywallet.pw.PwSearch.search(pool, query) }
    }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 140.dp)) {
        item(key = "h") { header() }
        if (hits.isEmpty()) item(key = "none") { dev.sexywallet.ui.pw.NoMatch(query) }
        items(hits.size, key = { hits[it].item.id }) { i ->
            val h = hits[i]
            dev.sexywallet.ui.pw.PwRow(h.item, Modifier.padding(horizontal = 12.dp), h.titleSpans, h.subSpans,
                trailing = { dev.sexywallet.ui.pw.Badge(dev.sexywallet.ui.pw.kindName(h.item.kind)) }) {
                if (h.item.wallet != null) onWallet(h.item.id) else onVault("item:${h.item.id}")
            }
        }
    }
}

@Composable
private fun TypeTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val bar by androidx.compose.animation.core.animateDpAsState(if (selected) 18.dp else 0.dp, tween(220, easing = Ease), label = "tab")
    Column(Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onClick).padding(vertical = 4.dp)) {
        Text(label, color = if (selected) TextHi else TextLo, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.width(bar).height(2.dp).clip(CircleShape).background(Brass))
    }
}

@Composable
private fun DockIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = TextHi, modifier = Modifier.size(22.dp))
    }
}

/**
 * A physical-feeling wallet: a deck of cards in perspective that you can fling, pull apart,
 * tilt with the phone, and pull a single card out of.
 */
@Composable
private fun WalletStack(
    items: List<WalletItem>,
    headerHeightPx: Int,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    header: @Composable () -> Unit,
    onEdit: (WalletItem) -> Unit,
    onDelete: (WalletItem) -> Unit,
    onReorder: (List<String>) -> Unit,
    onUpdate: (WalletItem) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val tilt = rememberTilt()
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.getTop(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val viewH = constraints.maxHeight.toFloat()
        val px = { dp: Float -> dp * density.density }
        val cardW = constraints.maxWidth - px(40f)
        val cardH = cardW / 1.586f
        val spacing = px(78f)
        val topPad = headerHeightPx + px(22f)
        val maxScroll = (topPad + (items.size - 1) * spacing + cardH + px(170f) - viewH).coerceAtLeast(0f)
        val shownSelRef = remember { mutableStateOf(selectedId) }
        // cards above the open one tuck in behind it at the top, cards below it leave through the bottom edge.
        // Nobody changes depth, so nothing ever crosses over the open card.
        val openIndex = items.indexOfFirst { it.id == (selectedId ?: shownSelRef.value) }
        val selTop = statusTop + px(64f) + min(openIndex.coerceAtLeast(0), 3) * px(11f) + (if (openIndex > 0) px(8f) else 0f)

        val scroll = remember { Animatable(0f) }
        val sel = remember { Animatable(if (selectedId != null) 1f else 0f) }
        val intro = remember { Animatable(0f) }
        val flip = remember { Animatable(0f) }
        // the open card and its details are one page: one scroll, one pull-down-to-close
        val pull = rememberPullToClose { onSelect(null) }
        val detailScroll = rememberScrollState()
        var confirmDelete by remember { mutableStateOf(false) }
        var shownSel by shownSelRef
        var revealAll by remember { mutableStateOf(false) }
        var showStyles by remember { mutableStateOf(false) }

        // tap on the open card: reveal, then (bank cards) the back, then hide again
        fun tapOpenCard(item: WalletItem) {
            if (item.type != ItemType.CARD) { revealAll = !revealAll; return }
            when {
                !revealAll -> revealAll = true
                flip.targetValue < 90f -> scope.launch { flip.animateTo(180f, tween(650, easing = Ease)) }
                else -> {
                    revealAll = false
                    scope.launch { flip.animateTo(0f, tween(650, easing = Ease)) }
                }
            }
        }
        var dragId by remember { mutableStateOf<String?>(null) }
        var dragFrom by remember { mutableIntStateOf(-1) }
        val dragDy = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

        LaunchedEffect(Unit) { kotlinx.coroutines.delay(350); intro.animateTo(1f, tween(1400, easing = LinearEasing)) }
        LaunchedEffect(maxScroll) { if (scroll.value > maxScroll) scroll.animateTo(maxScroll, spring(0.85f, 300f)) }

        // drive pull-out / put-back from the selected id
        LaunchedEffect(selectedId) {
            showStyles = false
            if (selectedId != null) {
                shownSel = selectedId
                revealAll = false
                pull.reset()
                detailScroll.scrollTo(0)
                sel.animateTo(1f, tween(650, easing = Ease))
            } else if (shownSel != null) {
                launch { flip.animateTo(0f, tween(300, easing = Ease)) }
                sel.animateTo(0f, tween(520, easing = Ease))
                shownSel = null
                pull.reset()
            }
        }
        BackHandler(enabled = selectedId != null) { onSelect(null) }

        val selIndex = items.indexOfFirst { it.id == shownSel }

        // ---- header, fades away as a card comes out. Cards never go under it: they pile up below it ----
        Box(Modifier.zIndex(if (shownSel == null) 80f else 0f)
            .graphicsLayer { alpha = 1f - sel.value; translationY = -sel.value * px(24f) }
            .background(Ink)) { header() }

        // ---- top bar for the open card: back, and delete ----
        val open = items.getOrNull(selIndex)
        if (open != null) {
            Row(
                Modifier.zIndex(150f).fillMaxWidth()
                    .graphicsLayer { alpha = ((sel.value - .4f) / .6f).coerceIn(0f, 1f) }
                    .drawBehind {
                        // solid, so the page scrolls cleanly underneath, with a short fade at the bottom edge
                        drawRect(Ink)
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Ink, Ink.copy(alpha = 0f)),
                                startY = size.height, endY = size.height + px(16f)),
                            topLeft = Offset(0f, size.height), size = androidx.compose.ui.geometry.Size(size.width, px(16f)),
                        )
                    }
                    .statusBarsPadding().height(56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onSelect(null) }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to wallet", tint = TextMid, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Outlined.Delete, "Delete", tint = TextMid, modifier = Modifier.size(20.dp))
                }
            }
            if (confirmDelete) {
                DeleteDialog(
                    title = open.title,
                    onConfirm = { confirmDelete = false; onDelete(open) },
                    onDismiss = { confirmDelete = false },
                )
            }
        }

        // ---- style picker for the open card ----
        val styled = items.getOrNull(selIndex)
        if (showStyles && styled != null) {
            CardStyleSheet(
                item = styled,
                onPick = { theme -> onUpdate(styled.copy(theme = theme)) },
                onEdit = if (styled.isAadhaar()) null else ({ showStyles = false; onEdit(styled) }),
                onUpdate = onUpdate,
                revealed = revealAll,
                onDismiss = { showStyles = false },
            )
        }

        // ---- the deck ----
        val n = items.size
        val stackDrag = if (shownSel == null) Modifier.pointerInput(maxScroll) {
            val tracker = VelocityTracker()
            detectVerticalDragGestures(
                onDragStart = { tracker.resetTracking(); scope.launch { scroll.stop() } },
                onDragEnd = {
                    val v = -tracker.calculateVelocity().y
                    scope.launch {
                        if (scroll.value < 0f || scroll.value > maxScroll) {
                            scroll.animateTo(scroll.value.coerceIn(0f, maxScroll), spring(0.62f, 220f), initialVelocity = v)
                        } else {
                            scroll.updateBounds(-px(90f), maxScroll + px(90f))
                            scroll.animateDecay(v, exponentialDecay(frictionMultiplier = 1.4f))
                            scroll.updateBounds(null, null)
                            if (scroll.value < 0f || scroll.value > maxScroll) {
                                scroll.animateTo(scroll.value.coerceIn(0f, maxScroll), spring(0.62f, 220f))
                            }
                        }
                    }
                },
                onDragCancel = { scope.launch { scroll.animateTo(scroll.value.coerceIn(0f, maxScroll), spring(0.62f, 220f)) } },
            ) { change, dy ->
                change.consume()
                tracker.addPosition(change.uptimeMillis, change.position)
                val cur = scroll.value
                val over = cur < 0f || cur > maxScroll
                scope.launch { scroll.snapTo(cur - dy * (if (over) 0.45f else 1f)) }
            }
        } else Modifier

        Box(Modifier.fillMaxSize().then(stackDrag)) {
            // ---- the open card's page: details sheet under the card, scrolling together with it ----
            val selItem = items.getOrNull(selIndex)
            if (selItem != null) {
                val sheetTop = with(density) { (selTop + cardH + px(16f)).toDp() }
                val pageHeight = with(density) { viewH.toDp() }
                Column(
                    Modifier.zIndex(selIndex - 0.5f).fillMaxSize()
                        .nestedScroll(pull.connection)
                        .verticalScroll(detailScroll)
                        // moves the content, not the scroller, so the finger's coordinates stay put while pulling
                        .graphicsLayer {
                            val a = ((sel.value - .6f) / .4f).coerceIn(0f, 1f)
                            alpha = a
                            translationY = pull.offset + (1f - a) * px(48f)
                        },
                ) {
                    Spacer(Modifier.height(sheetTop))
                    DetailPanel(
                        item = selItem,
                        revealAll = revealAll,
                        onUpdate = onUpdate,
                        modifier = Modifier.heightIn(min = pageHeight - sheetTop).navigationBarsPadding(),
                    )
                }
            }

            // hold-and-drag reordering
            val count = items.size
            val dropTarget by remember(items) {
                androidx.compose.runtime.derivedStateOf {
                    if (dragId == null) -1 else (dragFrom + kotlin.math.round(dragDy.floatValue / spacing).toInt()).coerceIn(0, count - 1)
                }
            }
            items.forEachIndexed { i, item ->
                key(item.id) {
                    val isDragged = item.id == dragId
                    val targetSlot = when {
                        dragId == null || isDragged -> i
                        i in (dragFrom + 1)..dropTarget -> i - 1
                        i in dropTarget until dragFrom -> i + 1
                        else -> i
                    }
                    val slot by androidx.compose.animation.core.animateFloatAsState(targetSlot.toFloat(), tween(220, easing = Ease), label = "slot")
                    val isSel = item.id == shownSel
                    // the open card and everything behind it move as one block; only the cards below ripple
                    val stagger = if (selIndex < 0 || i <= selIndex) 0f else min((i - selIndex) * 0.05f, 0.3f)

                    Box(
                        Modifier
                            .zIndex(if (isDragged) 1000f else i.toFloat())
                            .padding(horizontal = 20.dp)
                            .fillMaxWidth()
                            .graphicsLayer {
                                val t = tilt.value
                                val s = scroll.value

                                // pose inside the deck
                                val raw = if (isDragged) topPad + dragFrom * spacing + dragDy.floatValue - s else topPad + slot * spacing - s
                                var y: Float
                                var scale = if (isDragged) 1.04f else 1f
                                var rotX = if (isDragged) 4f else 11f
                                var a = 1f
                                if (s < 0f) {
                                    val pull = -s
                                    y = topPad + slot * (spacing + pull * 0.22f) + pull * 0.35f
                                    rotX = 11f + min(pull / px(300f), 1f) * 8f
                                } else {
                                    y = raw
                                    if (!isDragged && raw < topPad) {
                                        // reached the top: lie flat and stay, the next cards settle onto it, older ones peek out behind
                                        val o = topPad - raw
                                        val depth = min(o / spacing, 2.5f)
                                        y = topPad - depth * px(7f)
                                        scale -= depth * 0.035f
                                        rotX = 11f * (1f - min(o / px(70f), 1f))
                                        if (o / spacing > 3f) a = 0f
                                    }
                                }

                                // pose when a card is pulled out
                                if (selIndex >= 0) {
                                    val p = ((sel.value - stagger) / (1f - stagger)).coerceIn(0f, 1f)
                                    val ty: Float
                                    val ts: Float
                                    val tr: Float
                                    var ta = 1f
                                    val scrolled = detailScroll.value.toFloat()
                                    if (isSel) {
                                        ty = selTop + pull.offset - scrolled
                                        ts = 1f
                                        tr = 0f
                                    } else if (i < selIndex) {
                                        // above it in the deck, so already underneath: slide up and peek over its top edge
                                        val d = min(selIndex - i, 3).toFloat()
                                        ty = selTop - d * px(11f) - scrolled
                                        ts = 1f - d * 0.04f
                                        tr = 8f
                                        ta = if (selIndex - i <= 3) 1f else 0f
                                    } else {
                                        // below it in the deck, so on top: leave through the bottom edge, out of the page's way
                                        val d = min(i - selIndex, 4).toFloat()
                                        ty = viewH + px(24f) + d * px(14f)
                                        ts = 0.94f
                                        tr = 10f
                                    }
                                    y += (ty - y) * p
                                    scale += (ts - scale) * p
                                    rotX += (tr - rotX) * p
                                    a += (ta - a) * p
                                }

                                // entrance: cards fly up into the wallet one by one
                                val e = Ease.transform(((intro.value - i * 0.06f) / 0.55f).coerceIn(0f, 1f))
                                y += (1f - e) * viewH * 0.8f
                                rotX += (1f - e) * 50f
                                if (e == 0f) a = 0f

                                translationY = y
                                scaleX = scale
                                scaleY = scale
                                alpha = a
                                cameraDistance = 16f * this.density
                                transformOrigin = TransformOrigin(0.5f, 0f)
                                // phone tilt: stronger on the pulled-out card
                                val tiltGain = if (isSel) 1.6f else 1f
                                rotationX = rotX + t.y * 5f * tiltGain
                                val f = if (isSel) flip.value else 0f
                                rotationY = (if (f > 90f) f - 180f else f) - t.x * 7f * tiltGain
                            }
                            .then(
                                if (isSel) Modifier.pointerInput(item.id) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown()
                                        val slop = viewConfiguration.touchSlop
                                        val deadline = android.os.SystemClock.uptimeMillis() + viewConfiguration.longPressTimeoutMillis
                                        var total = 0f
                                        var dragging = false
                                        var held = false
                                        val velocity = VelocityTracker()
                                        while (true) {
                                            val ev = if (!dragging && !held) {
                                                withTimeoutOrNull((deadline - android.os.SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
                                            } else awaitPointerEvent()
                                            if (ev == null) {
                                                // held without moving: pick a style
                                                held = true
                                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                showStyles = true
                                                continue
                                            }
                                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!c.pressed) break
                                            val dy = c.position.y - c.previousPosition.y
                                            total += dy
                                            if (held) { c.consume(); continue }
                                            if (!dragging && abs(total) > slop) dragging = true
                                            if (dragging) {
                                                c.consume()
                                                velocity.addPosition(c.uptimeMillis, Offset(0f, total))
                                                pull.dragBy(dy)
                                            }
                                        }
                                        if (held) {
                                            // the style sheet is open
                                        } else if (!dragging) {
                                            tapOpenCard(item)
                                        } else {
                                            pull.release(velocity.calculateVelocity().y)
                                        }
                                    }
                                }
                                else Modifier.pointerInput(item.id, i, shownSel) {
                                    if (shownSel != null) return@pointerInput
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            dragFrom = i
                                            dragDy.floatValue = 0f
                                            dragId = item.id
                                        },
                                        onDrag = { change, amount -> change.consume(); dragDy.floatValue += amount.y },
                                        onDragEnd = {
                                            val to = dropTarget
                                            if (to >= 0 && to != dragFrom) {
                                                val ids = items.map { it.id }.toMutableList()
                                                ids.add(to, ids.removeAt(dragFrom))
                                                onReorder(ids)
                                            }
                                            dragId = null
                                        },
                                        onDragCancel = { dragId = null },
                                    )
                                }.clickable(remember { MutableInteractionSource() }, null) {
                                    if (shownSel == null) {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onSelect(item.id)
                                    } else onSelect(null)
                                }
                            )
                    ) {
                        WalletCard(
                            item,
                            revealed = isSel && revealAll,
                            back = isSel && flip.value > 90f,
                            light = {
                                val t = tilt.value
                                val sy = ((topPad + i * spacing - scroll.value) / viewH - 0.4f).coerceIn(-1f, 1f)
                                Offset(t.x, t.y + sy * 0.8f)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, focus: Boolean, onChange: (String) -> Unit) {
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(focus) { if (focus) { kotlinx.coroutines.delay(60); runCatching { fr.requestFocus() }; kb?.show() } }
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp).fillMaxWidth().height(44.dp)
            .clip(RoundedCornerShape(10.dp)).background(Surface2).border(1.dp, Stroke, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = TextLo, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Search", color = TextLo, fontSize = 15.sp)
            BasicTextField(
                query, onChange, singleLine = true,
                textStyle = TextStyle(color = TextHi, fontSize = 15.sp, fontFamily = Geist),
                cursorBrush = SolidColor(Brass), modifier = Modifier.fillMaxWidth().focusRequester(fr),
            )
        }
    }
}

@Composable
private fun EmptyState(fresh: Boolean, modifier: Modifier, onAdd: () -> Unit) {
    Column(modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (fresh) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1.586f).clip(CardShape).clickable(onClick = onAdd).drawBehind {
                    drawRoundRect(
                        TextHi.copy(alpha = .16f), cornerRadius = CornerRadius(16.dp.toPx()),
                        style = DrawStroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))),
                    )
                },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Add, null, tint = TextMid, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Add your first item", color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "UPI IDs, debit and credit cards, bank accounts, Aadhaar, PAN, DigiLocker and other IDs, kept in one place on this phone.",
                color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        } else {
            Spacer(Modifier.height(64.dp))
            Text("Nothing matches", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = TextHi)
            Spacer(Modifier.height(4.dp))
            Text("Try another filter or search", color = TextMid, fontSize = 14.sp)
        }
    }
}
