package dev.sexywallet.ui.pw

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DStroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.pw.GenOptions
import dev.sexywallet.pw.PwClipboard
import dev.sexywallet.pw.PwGenerator
import dev.sexywallet.pw.PwHealth
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwKind
import dev.sexywallet.pw.PwSearch
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.Totp
import dev.sexywallet.pw.UserKind
import dev.sexywallet.ui.Brass
import dev.sexywallet.ui.Ease
import dev.sexywallet.ui.Ink
import dev.sexywallet.ui.Mono
import dev.sexywallet.ui.Negative
import dev.sexywallet.ui.Stroke
import dev.sexywallet.ui.Surface1
import dev.sexywallet.ui.Surface2
import dev.sexywallet.ui.TextHi
import dev.sexywallet.ui.TextLo
import dev.sexywallet.ui.TextMid
import dev.sexywallet.ui.press
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** A list page: back, a title that collapses into the bar, optional actions, a sticky search. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListPage(
    title: String, sub: String?, onBack: () -> Unit,
    query: String? = null, onQuery: (String) -> Unit = {}, hint: String = "Search",
    actions: @Composable () -> Unit = {}, fab: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 110 } }
    BackHandler { if (!query.isNullOrEmpty()) onQuery("") else onBack() }
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
                val a by animateFloatAsState(if (scrolled) 1f else 0f, tween(220), label = "t")
                Text(title, color = TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = a; translationY = (1 - a) * 12f })
                actions()
            }
            LazyColumn(state = list, modifier = Modifier.weight(1f), contentPadding = PaddingValues(bottom = 120.dp)) {
                item(key = "title") {
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        Text(title, color = TextHi, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (sub != null) Text(sub, color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp))
                        Spacer(Modifier.height(16.dp))
                    }
                }
                if (query != null) stickyHeader(key = "search") {
                    Box(Modifier.fillMaxWidth().background(Ink).padding(horizontal = 20.dp).padding(bottom = 8.dp)) { SearchPill(query, onQuery, hint) }
                }
                content()
            }
        }
        if (fab != null) Box(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(24.dp)) { fab() }
    }
}

// ---------------------------------------------------------------- a filtered list (type, folder, favourites…)

@Composable
fun GroupPage(spec: GroupSpec, nav: PwNav) {
    val items by PwSession.items.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var sort by remember { mutableStateOf(PwSession.sort) }
    var sorting by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<PwItem?>(null) }
    var renaming by remember { mutableStateOf(false) }
    val pool = remember(items, spec.key) { items.filter { spec.test(it) } }
    val hits by produceState(emptyList<dev.sexywallet.pw.Hit>(), pool, query, sort) {
        value = if (query.isBlank()) sortItems(pool, sort).map { dev.sexywallet.pw.Hit(it, 0, emptyList(), emptyList()) }
        else withContext(Dispatchers.Default) { PwSearch.search(pool, query) }
    }
    val newRoute = when (spec) {
        is GroupSpec.Kind -> "new:${spec.kind.name}"
        is GroupSpec.Folder -> "new:LOGIN:${spec.name}"
        else -> "new"
    }
    ListPage(
        spec.title, "${pool.size} item${if (pool.size == 1) "" else "s"}", nav.back, query, { query = it }, "Search ${spec.title.lowercase()}",
        actions = {
            if (spec is GroupSpec.Folder) IconBtn(Icons.Outlined.Edit, "Rename folder") { renaming = true }
            IconBtn(Icons.AutoMirrored.Rounded.Sort, "Sort") { sorting = true }
        },
        fab = { NewFab { nav.go(newRoute) } },
    ) {
        if (pool.isEmpty()) item(key = "empty") { EmptyHint(spec.title.lowercase()) }
        else if (hits.isEmpty() && query.isNotBlank()) item(key = "none") { NoMatch(query) }
        items(hits, key = { it.item.id }) { h ->
            PwRow(h.item, Modifier.animateItem().padding(horizontal = 12.dp), h.titleSpans, h.subSpans, onMore = { actionsFor = h.item }) { nav.go("item:${h.item.id}") }
        }
    }
    actionsFor?.let { ItemActionsSheet(it, nav) { actionsFor = null } }
    if (sorting) SortSheet(sort, { sorting = false }) { sort = it; PwSession.sort = it }
    if (renaming && spec is GroupSpec.Folder) FolderNameSheet("Rename folder", spec.name, onDismiss = { renaming = false }) { n ->
        PwSession.renameFolder(spec.name, n); nav.replace("group:folder:$n")
    }
}

@Composable
private fun EmptyHint(what: String) {
    Column(Modifier.fillMaxWidth().padding(top = 56.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No $what yet", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Text("Tap + to add one", color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun SortSheet(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    PwSheet(onDismiss) { closer ->
        Text("Sort by", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(14.dp))
        Group {
            listOf("name" to "Name", "edited" to "Last edited", "used" to "Last used", "created" to "Newest first").forEach { (k, l) ->
                PickRow(null, l, k == current) { onPick(k); closer.close() }
            }
        }
    }
}

// ---------------------------------------------------------------- trash

@Composable
fun TrashPage(nav: PwNav) {
    val trash by PwSession.trash.collectAsState()
    val scope = rememberCoroutineScope()
    var emptying by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = remember(trash, query) { if (query.isBlank()) trash else PwSearch.search(trash, query).map { it.item } }
    ListPage("Trash", "Items stay ${PwSession.TRASH_DAYS} days, then they're deleted for good", nav.back,
        query.takeIf { trash.isNotEmpty() }, { query = it }, "Search the trash",
        actions = { if (trash.isNotEmpty()) IconBtn(Icons.Outlined.DeleteSweep, "Empty trash", tint = Negative) { emptying = true } },
    ) {
        if (trash.isEmpty()) item(key = "empty") {
            Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("The trash is empty", color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text("Deleted items wait here before they go", color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        items(shown, key = { it.id }) { i ->
            val left = (PwSession.TRASH_DAYS - ((System.currentTimeMillis() - i.deletedAt) / 86_400_000L)).coerceAtLeast(0)
            PwRow(i, Modifier.animateItem().padding(horizontal = 12.dp), trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    Icon(Icons.Outlined.Restore, "Restore", tint = Brass, modifier = Modifier.size(40.dp).clip(CircleShape).press { scope.launch { PwSession.restore(i.id) } }.padding(9.dp))
                }
            }) { nav.go("item:${i.id}") }
            Text(if (left == 0L) "Deletes today" else "$left day${if (left == 1L) "" else "s"} left", color = if (left <= 3) Negative else TextLo, fontSize = 11.sp,
                modifier = Modifier.padding(start = 78.dp, bottom = 4.dp).graphicsLayer { translationY = -8.dp.toPx() })
        }
    }
    if (emptying) ConfirmSheet("Empty the trash?", "${trash.size} item${if (trash.size == 1) "" else "s"} and any passkeys in them are deleted for good.",
        "Delete forever", danger = true, onDismiss = { emptying = false }) { PwSession.emptyTrash() }
}

// ---------------------------------------------------------------- verification codes

/** Every 2FA code in the vault, live, like an authenticator app. */
@Composable
fun CodesPage(nav: PwNav) {
    val items by PwSession.items.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(items) { sortItems(items.filter { it.totp.isNotBlank() && Totp.parse(it.totp) != null }, "name") }
    val shown = remember(all, query) { if (query.isBlank()) all else PwSearch.search(all, query).map { it.item } }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    val guard = rememberGuard()
    ListPage("Verification codes", if (all.isEmpty()) "Add an authenticator key to a login and its codes show up here" else "Tap a code to copy it",
        nav.back, query.takeIf { all.size > 4 }, { query = it }, "Search codes") {
        items(shown, key = { it.id }) { i -> CodeRow(i, now, guard, Modifier.animateItem()) { nav.go("item:${i.id}") } }
    }
}

@Composable
private fun CodeRow(item: PwItem, now: Long, guard: Guard, modifier: Modifier, onOpen: () -> Unit) {
    val ctx = LocalContext.current
    val t = remember(item.totp) { Totp.parse(item.totp) } ?: return
    val code = t.code(now)
    val left = t.remaining(now)
    val frac = (t.period * 1000 - (now % (t.period * 1000L))) / (t.period * 1000f)
    val urgent = left <= 5
    val ring by animateColorAsState(if (urgent) Negative else Brass, tween(300), label = "ring")
    var copied by remember { mutableLongStateOf(0L) }
    LaunchedEffect(copied) { if (copied > 0) { delay(1400); copied = 0 } }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(18.dp))
            .press { guard.run(item) { PwClipboard.copy(ctx, "One-time code", code, sensitive = true); copied = System.currentTimeMillis() } }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.press(onClick = onOpen)) { Monogram(item) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = TextMid, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val hidden = item.reprompt && !guard.ok
            AnimatedContent(if (hidden) "••• •••" else code, transitionSpec = {
                (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 2 }) togetherWith (fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 })
            }, label = "c") { c ->
                val spaced = if (c.length == 6) c.substring(0, 3) + " " + c.substring(3) else if (c.length == 8) c.substring(0, 4) + " " + c.substring(4) else c
                Text(if (copied > 0) "Copied" else spaced, style = Mono.copy(fontSize = 24.sp, letterSpacing = 1.5.sp,
                    color = if (copied > 0) Brass else if (urgent) Negative else TextHi))
            }
        }
        Box(Modifier.size(36.dp).drawBehind {
            val s = 3.dp.toPx()
            drawCircle(Surface2, radius = size.minDimension / 2 - s / 2, style = DStroke(s))
            drawArc(ring, -90f, 360f * frac, false, topLeft = Offset(s / 2, s / 2), size = size.copy(size.width - s, size.height - s), style = DStroke(s, cap = StrokeCap.Round))
        }, contentAlignment = Alignment.Center) {
            Text("$left", color = if (urgent) Negative else TextMid, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------------------------------------------------------- vault health

@Composable
fun HealthPage(nav: PwNav) {
    val items by PwSession.items.collectAsState()
    val h = remember(items) { PwHealth.of(items) }
    val scope = rememberCoroutineScope()
    var exposed by remember { mutableStateOf<Map<String, Int>?>(null) }
    var checking by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var err by remember { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf("weak") }
    val byId = remember(items) { items.associateBy { it.id } }

    ListPage("Vault health", "${h.total} login${if (h.total == 1) "" else "s"} with passwords", nav.back) {
        item(key = "score") {
            Column(Modifier.padding(horizontal = 20.dp)) {
                ScoreCard(h.score, h.issues, h.total)
                Spacer(Modifier.height(14.dp))
                // breach check: opt-in, because it talks to a server (only hash prefixes leave the phone)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(20.dp)).padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, null, tint = if ((exposed?.size ?: 0) > 0) Negative else Brass, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(when { exposed == null -> "Exposed passwords"; exposed!!.isEmpty() -> "No passwords found in breaches"; else -> "${exposed!!.size} found in data breaches" },
                                color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(err ?: "Checks Have I Been Pwned. Only the first 5 characters of each password's SHA-1 are sent.",
                                color = if (err != null) Negative else TextMid, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                    if (checking) {
                        Spacer(Modifier.height(12.dp))
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Surface2)) {
                            Box(Modifier.fillMaxWidth(progress).height(4.dp).clip(CircleShape).background(Brass))
                        }
                    } else if (exposed == null || err != null) {
                        Spacer(Modifier.height(12.dp))
                        BrassButton("Check for breaches") {
                            checking = true; err = null; progress = 0f
                            scope.launch {
                                try { exposed = PwHealth.exposed(items) { d, t -> progress = d / t.toFloat().coerceAtLeast(1f) }; if (exposed!!.isNotEmpty()) tab = "exposed" }
                                catch (e: Exception) { err = "Couldn't reach the breach service: ${e.message}" }
                                finally { checking = false }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (exposed != null) Chip("Exposed ${exposed!!.size}", tab == "exposed") { tab = "exposed" }
                    Chip("Weak ${h.weak.size}", tab == "weak") { tab = "weak" }
                    Chip("Reused ${h.reusedItems.size}", tab == "reused") { tab = "reused" }
                    Chip("Unsecured ${h.unsecured.size}", tab == "http") { tab = "http" }
                    Chip("Old ${h.old.size}", tab == "old") { tab = "old" }
                }
                Spacer(Modifier.height(6.dp))
                Text(when (tab) {
                    "exposed" -> "These passwords are in public breach lists. Change them first."
                    "weak" -> "Short, common or simple passwords that are quick to guess."
                    "reused" -> "One leak unlocks every site that shares a password."
                    "http" -> "Saved for http:// addresses, where the password crosses the network unencrypted."
                    else -> "Not changed in over a year."
                }, color = TextLo, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            }
        }
        val rows: List<Pair<PwItem, String>> = when (tab) {
            "exposed" -> exposed.orEmpty().mapNotNull { (id, n) -> byId[id]?.let { it to "Seen ${"%,d".format(n)} time${if (n == 1) "" else "s"}" } }.sortedByDescending { exposed!![it.first.id] }
            "weak" -> h.weak.map { it to listOf("Very weak", "Weak")[PwGenerator.strength(it.password).coerceIn(0, 1)] }
            "reused" -> h.reused.values.sortedByDescending { it.size }.flatMap { g -> g.map { it to "Used ${g.size} times" } }
            "http" -> h.unsecured.map { it to "http://" }
            else -> h.old.map { it to "Since ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it.passwordChanged.takeIf { c -> c > 0 } ?: it.created))}" }
        }
        if (rows.isEmpty()) item(key = "clean") {
            Text("Nothing here 🎉", color = TextMid, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 32.dp))
        }
        items(rows, key = { tab + it.first.id + it.second }) { (i, why) ->
            PwRow(i, Modifier.animateItem().padding(horizontal = 12.dp), trailing = { Badge(why, if (tab == "old") TextMid else Negative) }) { nav.go("edit:${i.id}") }
        }
    }
}

@Composable
private fun ScoreCard(score: Int, issues: Int, total: Int) {
    val tint = when { score >= 90 -> Color(0xFF38D9A9); score >= 60 -> Color(0xFFFFD43B); else -> Negative }
    val a by animateFloatAsState(score / 100f, tween(1000, easing = Ease), label = "s")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
            .background(Brush.verticalGradient(listOf(tint.copy(.16f), Surface1))).border(1.dp, tint.copy(.25f), RoundedCornerShape(26.dp)).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(132.dp).drawBehind {
            val s = 10.dp.toPx()
            drawCircle(Surface2, radius = size.minDimension / 2 - s / 2, style = DStroke(s))
            drawArc(Brush.sweepGradient(listOf(tint.copy(.6f), tint, tint.copy(.6f))), -90f, 360f * a, false, topLeft = Offset(s / 2, s / 2),
                size = size.copy(size.width - s, size.height - s), style = DStroke(s, cap = StrokeCap.Round))
        }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(a * 100).toInt()}", color = TextHi, fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
                Text("of 100", color = TextLo, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(when { total == 0 -> "No passwords to check yet"; issues == 0 -> "Every password is strong and unique"; else -> "$issues login${if (issues == 1) "" else "s"} could be safer" },
            color = TextHi, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------- folders

@Composable
fun FoldersPage(nav: PwNav) {
    val items by PwSession.items.collectAsState()
    val meta by PwSession.meta.collectAsState()
    val folders = remember(items, meta) { PwSession.folders(items, meta) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    ListPage("Folders", "Deleting a folder keeps its items, they just have no folder", nav.back,
        fab = { NewFab { creating = true } }) {
        if (folders.isEmpty()) item(key = "none") { EmptyHint("folders") }
        items(folders, key = { it }) { f ->
            val n = items.count { it.folder.equals(f, true) }
            Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp)).press { nav.go("group:folder:$f") }
                .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(hueOf(f).copy(.15f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Folder, null, tint = hueOf(f), modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$n item${if (n == 1) "" else "s"}", color = TextMid, fontSize = 12.sp)
                }
                IconBtn(Icons.Outlined.Edit, "Rename", tint = TextMid) { renaming = f }
                IconBtn(Icons.Outlined.DeleteForever, "Delete", tint = Negative) { deleting = f }
            }
        }
    }
    if (creating) FolderNameSheet("New folder", "", onDismiss = { creating = false }) { PwSession.addFolder(it) }
    renaming?.let { f -> FolderNameSheet("Rename folder", f, onDismiss = { renaming = null }) { PwSession.renameFolder(f, it) } }
    deleting?.let { f -> ConfirmSheet("Delete “$f”?", "Its ${items.count { it.folder.equals(f, true) }} items stay in the vault without a folder.", "Delete folder", danger = true,
        onDismiss = { deleting = null }) { PwSession.deleteFolder(f) } }
}

// ---------------------------------------------------------------- generator

private enum class GenMode(val label: String) { PASSWORD("Password"), PHRASE("Passphrase"), USER("Username") }

/** The generator as a page: password, passphrase or username, plus everything it made before. */
@Composable
fun GeneratorPage(nav: PwNav) {
    val meta by PwSession.meta.collectAsState()
    val ctx = LocalContext.current
    var clearing by remember { mutableStateOf(false) }
    ListPage("Generator", null, nav.back) {
        item(key = "gen") { Column(Modifier.padding(horizontal = 20.dp)) { GeneratorBody(null, startUser = false) } }
        if (meta.generated.isNotEmpty()) {
            item(key = "histh") {
                Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Label("History", meta.generated.size) }
                    GhostButton("Clear", color = TextLo) { clearing = true }
                }
            }
            items(meta.generated, key = { "h" + it.password + it.changed }) { h ->
                Row(Modifier.animateItem().fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
                    .press { PwClipboard.copy(ctx, "Password", h.password, sensitive = true) }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(colored(h.password), style = Mono.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(h.changed)), color = TextLo, fontSize = 11.sp)
                    }
                    Icon(Icons.Rounded.ContentCopy, "Copy", tint = TextLo, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    if (clearing) ConfirmSheet("Clear generator history?", "The ${meta.generated.size} passwords listed here are forgotten. Saved logins aren't touched.",
        "Clear", danger = true, onDismiss = { clearing = false }) { PwSession.clearGenerated() }
}

/** Generator as a sheet, from the editor. [username] starts on the username tab. */
@Composable
fun GeneratorSheet(onDismiss: () -> Unit, onUse: ((String) -> Unit)?, username: Boolean = false) {
    PwSheet(onDismiss) { closer ->
        Column(Modifier.verticalScroll(rememberScrollState())) {
            GeneratorBody(onUse?.let { u -> { v: String -> u(v); closer.close() } }, startUser = username)
        }
    }
}

@Composable
private fun ColumnScope.GeneratorBody(onUse: ((String) -> Unit)?, startUser: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var o by remember { mutableStateOf(PwSession.genOptions) }
    var mode by remember { mutableStateOf(if (startUser) GenMode.USER else if (o.passphrase) GenMode.PHRASE else GenMode.PASSWORD) }
    var uk by remember { mutableStateOf(UserKind.WORD) }
    var email by remember { mutableStateOf(PwSession.genEmail) }
    var nonce by remember { mutableIntStateOf(0) }
    val value = remember(o, mode, uk, email, nonce) {
        when (mode) {
            GenMode.PASSWORD -> PwGenerator.generate(o.copy(passphrase = false))
            GenMode.PHRASE -> PwGenerator.generate(o.copy(passphrase = true))
            GenMode.USER -> PwGenerator.username(uk, email = email, domain = email, capitalize = o.capitalize, number = o.withNumber)
        }
    }
    fun set(n: GenOptions) { o = n; PwSession.genOptions = n }
    var copied by remember { mutableLongStateOf(0L) }
    LaunchedEffect(copied) { if (copied > 0) { delay(1400); copied = 0 } }

    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(16.dp)).padding(4.dp)) {
        GenMode.entries.forEach { m ->
            val sel = m == mode
            val bg by animateColorAsState(if (sel) Brass else Color.Transparent, tween(200), label = "seg")
            Box(Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp)).background(bg).press { mode = m; if (m != GenMode.USER) set(o.copy(passphrase = m == GenMode.PHRASE)) },
                contentAlignment = Alignment.Center) {
                Text(m.label, color = if (sel) dev.sexywallet.ui.OnBrass else TextMid, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF221D13), Surface1)))
            .border(1.dp, Brass.copy(.22f), RoundedCornerShape(20.dp))
            .press {
                PwClipboard.copy(ctx, if (mode == GenMode.USER) "Username" else "Password", value, sensitive = mode != GenMode.USER)
                copied = System.currentTimeMillis()
                if (mode != GenMode.USER) scope.launch { PwSession.remember(value) }
            }.padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 22.dp),
    ) {
        AnimatedContent(value, transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) }, label = "pw", modifier = Modifier.padding(end = 44.dp)) { p ->
            if (p.isEmpty()) Text(if (uk == UserKind.PLUS) "Type your email below" else "Type your domain below", color = TextLo, fontSize = 16.sp)
            else Text(colored(p), style = Mono.copy(fontSize = if (p.length > 28) 17.sp else 22.sp, lineHeight = 30.sp))
        }
        Row(Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Rounded.Refresh, "Again", tint = TextMid, modifier = Modifier.size(40.dp).clip(CircleShape).press { nonce++ }.padding(9.dp))
        }
        val ca by animateFloatAsState(if (copied > 0) 1f else 0f, tween(180), label = "cp")
        Box(Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = ca; scaleX = .8f + .2f * ca; scaleY = scaleX; translationY = -12.dp.toPx() }) { Badge("Copied", Brass) }
    }
    Spacer(Modifier.height(10.dp))
    if (mode != GenMode.USER) StrengthBar(value)
    Spacer(Modifier.height(16.dp))
    when (mode) {
        GenMode.PASSWORD -> {
            SliderRow("Length", o.length, 5..128) { set(o.copy(length = it)) }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("A–Z", o.upper) { if (o.lower || o.digits || o.symbols) set(o.copy(upper = !o.upper)) }
                Chip("a–z", o.lower) { if (o.upper || o.digits || o.symbols) set(o.copy(lower = !o.lower)) }
                Chip("0–9", o.digits) { if (o.upper || o.lower || o.symbols) set(o.copy(digits = !o.digits)) }
                Chip("!@#", o.symbols) { if (o.upper || o.lower || o.digits) set(o.copy(symbols = !o.symbols)) }
                Chip("No look-alikes", o.avoidAmbiguous) { set(o.copy(avoidAmbiguous = !o.avoidAmbiguous)) }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Stepper("Min numbers", o.minDigits, 0..9, Modifier.weight(1f), enabled = o.digits) { set(o.copy(minDigits = it)) }
                Stepper("Min special", o.minSymbols, 0..9, Modifier.weight(1f), enabled = o.symbols) { set(o.copy(minSymbols = it)) }
            }
        }
        GenMode.PHRASE -> {
            SliderRow("Words", o.words, 3..20) { set(o.copy(words = it)) }
            Text("Separator", color = TextMid, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("-", ".", "_", " ", ",", "+").forEach { s -> Chip(if (s == " ") "space" else s, o.separator == s) { set(o.copy(separator = s)) } }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Capitalise", o.capitalize) { set(o.copy(capitalize = !o.capitalize)) }
                Chip("Include a number", o.withNumber) { set(o.copy(withNumber = !o.withNumber)) }
            }
        }
        GenMode.USER -> {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UserKind.entries.forEach { k -> Chip(k.label, uk == k) { uk = k } }
            }
            Spacer(Modifier.height(12.dp))
            when (uk) {
                UserKind.PLUS -> PwInput("Your email", email, { email = it; PwSession.genEmail = it }, keyboard = KeyboardType.Email, ime = ImeAction.Done)
                UserKind.CATCHALL -> PwInput("Catch-all domain", email, { email = it; PwSession.genEmail = it }, keyboard = KeyboardType.Uri, ime = ImeAction.Done)
                UserKind.WORD -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Capitalise", o.capitalize) { set(o.copy(capitalize = !o.capitalize)) }
                    Chip("Include a number", o.withNumber) { set(o.copy(withNumber = !o.withNumber)) }
                }
                UserKind.RANDOM -> {}
            }
            if (uk == UserKind.PLUS) Text("Mail to the alias still reaches you, and shows which site leaked it.", color = TextLo, fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp))
        }
    }
    Spacer(Modifier.height(20.dp))
    if (onUse != null) BrassButton(if (mode == GenMode.USER) "Use this username" else "Use this password", enabled = value.isNotEmpty()) {
        if (mode != GenMode.USER) scope.launch { PwSession.remember(value) }
        onUse(value)
    } else BrassButton("Copy", enabled = value.isNotEmpty(), icon = Icons.Rounded.ContentCopy) {
        PwClipboard.copy(ctx, if (mode == GenMode.USER) "Username" else "Password", value, sensitive = mode != GenMode.USER)
        copied = System.currentTimeMillis()
        if (mode != GenMode.USER) scope.launch { PwSession.remember(value) }
    }
}

@Composable
private fun SliderRow(label: String, v: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMid, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text("$v", color = TextHi, style = Mono.copy(fontSize = 15.sp))
    }
    Slider(v.toFloat(), { onChange(it.toInt()) }, valueRange = range.first.toFloat()..range.last.toFloat(),
        colors = SliderDefaults.colors(thumbColor = Brass, activeTrackColor = Brass, inactiveTrackColor = Surface2))
}

@Composable
private fun Stepper(label: String, v: Int, range: IntRange, modifier: Modifier, enabled: Boolean, onChange: (Int) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(14.dp)).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = if (enabled) TextMid else TextLo, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
        Text("−", color = if (enabled && v > range.first) TextHi else TextLo, fontSize = 18.sp,
            modifier = Modifier.clip(CircleShape).press(enabled && v > range.first) { onChange(v - 1) }.padding(horizontal = 10.dp, vertical = 8.dp))
        Text("$v", color = TextHi, style = Mono.copy(fontSize = 14.sp))
        Text("+", color = if (enabled && v < range.last) TextHi else TextLo, fontSize = 18.sp,
            modifier = Modifier.clip(CircleShape).press(enabled && v < range.last) { onChange(v + 1) }.padding(horizontal = 10.dp, vertical = 8.dp))
    }
}
