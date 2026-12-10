package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.WalletItem
import dev.sexywallet.services.mail.MAILBOX_FIELD
import dev.sexywallet.services.mail.Mail
import dev.sexywallet.services.mail.MailAccount
import dev.sexywallet.services.mail.MailAutoconfig
import dev.sexywallet.services.mail.MailSecurity
import dev.sexywallet.services.mail.Mailboxes
import kotlinx.coroutines.launch

/** Settings, Mail: the IMAP mailboxes cards can read from. */
@Composable
fun MailScreen(items: List<WalletItem>, onBack: () -> Unit) {
    val accounts by Mailboxes.all.collectAsState()
    // null: the list; an account: editing it; a blank account: adding
    var editing by remember { mutableStateOf<MailAccount?>(null) }

    AnimatedContent(editing, label = "mail") { e ->
        if (e == null) MailList(accounts, items, onBack, onOpen = { editing = it }, onAdd = { editing = BLANK })
        else MailEditor(e.takeIf { it !== BLANK }, onDone = { editing = null })
    }
}

private val BLANK = MailAccount(email = "", host = "", password = "")

@Composable
private fun MailList(
    accounts: List<MailAccount>,
    items: List<WalletItem>,
    onBack: () -> Unit,
    onOpen: (MailAccount) -> Unit,
    onAdd: () -> Unit,
) {
    Page(
        "Mail", onBack,
        subtitle = "Your own mailboxes, over IMAP. A card linked to a mailbox can read its sign-in OTPs there, and later its " +
            "statements and transactions. Read-only: nothing is marked read, moved or deleted. Passwords stay encrypted on this phone.",
    ) {
        SectionLabel("Mailboxes")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            accounts.forEach { acc ->
                val used = items.count { it[MAILBOX_FIELD] == acc.id }
                val shape = RoundedCornerShape(12.dp)
                Row(
                    Modifier.fillMaxWidth().clip(shape).background(Surface1).border(1.dp, Stroke, shape)
                        .clickable { onOpen(acc) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Email, null, tint = TextMid, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(acc.email, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "${acc.host} · ${acc.security.label}" + if (used > 0) " · ${plural(used, "card")}" else "",
                            color = TextMid, fontSize = 13.sp,
                        )
                    }
                }
            }
            val shape = RoundedCornerShape(12.dp)
            Row(
                Modifier.fillMaxWidth().height(52.dp).clip(shape).border(1.dp, Stroke, shape).clickable(onClick = onAdd),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Rounded.Add, null, tint = Brass, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add mailbox", color = Brass, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (accounts.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text("Link a card to a mailbox from the card's details.", color = TextLo, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MailEditor(existing: MailAccount?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(existing?.email.orEmpty()) }
    var password by remember { mutableStateOf(existing?.password.orEmpty()) }
    var host by remember { mutableStateOf(existing?.host.orEmpty()) }
    var port by remember { mutableStateOf(existing?.port?.toString() ?: "993") }
    var security by remember { mutableStateOf(existing?.security ?: MailSecurity.SSL) }
    var username by remember { mutableStateOf(existing?.username.orEmpty()) }
    var showServer by remember { mutableStateOf(existing != null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // text, isError

    fun account() = MailAccount(
        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
        email = email.trim(), host = host.trim(), port = port.toIntOrNull() ?: security.defaultPort, security = security,
        username = username.trim().ifEmpty { email.trim() }, password = password,
    )

    val validEmail = Regex("""[^@\s]+@[^@\s]+\.[^@\s]+""").matches(email.trim())
    val connect: () -> Unit = {
        status = null
        scope.launch {
            try {
                if (host.isBlank()) {
                    busy = "Finding settings for ${email.substringAfter('@')}"
                    val found = MailAutoconfig.discover(email.trim())
                    showServer = true
                    if (found == null) {
                        status = "Couldn't find the server settings. Enter them below" to true
                        return@launch
                    }
                    host = found.host; port = found.port.toString(); security = found.security; username = found.username
                }
                busy = "Connecting to ${host.trim()}"
                val acc = account()
                status = Mail.test(acc) to false
                Mailboxes.save(acc)
                onDone()
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                showServer = true
                status = (t.message ?: t.javaClass.simpleName) to true
            } finally {
                busy = null
            }
        }
    }

    Page(
        if (existing == null) "Add mailbox" else existing.email, onDone,
        subtitle = if (existing == null) "Enter your address and password. Server settings are looked up from your domain, " +
            "the way desktop mail apps do." else null,
        action = existing?.let { e -> { IconButton(onClick = { Mailboxes.delete(e.id); onDone() }) {
            Icon(Icons.Outlined.Delete, "Remove mailbox", tint = TextMid, modifier = Modifier.size(20.dp))
        } } },
    ) {
        TextInput("Email", email, kind = TextKind.EMAIL) {
            email = it
            if (existing == null && !showServer) host = ""
        }
        Spacer(Modifier.height(12.dp))
        TextInput("Password or app password", password, kind = TextKind.SECRET) { password = it }

        Column(Modifier.animateContentSize()) {
            if (!showServer) {
                Text(
                    "Server settings", color = TextMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 12.dp).clip(RoundedCornerShape(8.dp)).clickable { showServer = true }
                        .padding(vertical = 6.dp),
                )
            } else {
                SectionLabel("IMAP server")
                TextInput("Server", host, kind = TextKind.URI) { host = it }
                Spacer(Modifier.height(12.dp))
                Segmented(MailSecurity.entries.map { it.label to it }, security) { s ->
                    if (port.toIntOrNull() == security.defaultPort) port = s.defaultPort.toString()
                    security = s
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextInput("Port", port, Modifier.width(96.dp), kind = TextKind.NUMBER) { port = it.filter(Char::isDigit).take(5) }
                    TextInput("Username", username, Modifier.weight(1f), kind = TextKind.EMAIL) { username = it }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        val enabled = busy == null && validEmail && password.isNotEmpty()
        val shape = RoundedCornerShape(12.dp)
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(shape).background(if (enabled) Brass else Surface1)
                .clickable(enabled = enabled, onClick = connect),
            contentAlignment = Alignment.Center,
        ) {
            if (busy != null) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = TextMid, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(busy!!, color = TextMid, fontSize = 14.sp)
            } else Text("Connect and save", color = if (enabled) OnBrass else TextLo, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        status?.let { (text, err) ->
            Text(text, color = if (err) Negative else TextMid, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
