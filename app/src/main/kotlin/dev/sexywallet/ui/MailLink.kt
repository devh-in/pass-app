package dev.sexywallet.ui

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.WalletItem
import dev.sexywallet.services.mail.MAILBOX_FIELD
import dev.sexywallet.services.mail.MailLink
import dev.sexywallet.services.mail.MailPurpose
import dev.sexywallet.services.mail.Mailboxes
import dev.sexywallet.services.mail.mailLink

/** The keys a card's mail setup lives under. */
private val MailKeys = listOf(MAILBOX_FIELD) + MailPurpose.entries.map { it.field }

/**
 * A card's mailbox and, for each purpose, which senders count. Edits [fields] in place through [onChange]
 * (an empty value removes the key).
 */
@Composable
fun MailLinkFields(fields: Map<String, String>, onChange: (key: String, value: String) -> Unit) {
    val accounts by Mailboxes.all.collectAsState()
    val linked = fields[MAILBOX_FIELD]?.let { id -> accounts.firstOrNull { it.id == id } }
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)

    Column(Modifier.animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box {
            Row(
                Modifier.fillMaxWidth().height(56.dp).clip(shape).background(Surface1).border(1.dp, Stroke, shape)
                    .clickable { open = true }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Mailbox", color = TextLo, fontSize = 12.sp)
                    Text(linked?.email ?: "None", color = if (linked != null) TextHi else TextMid, fontSize = 15.sp)
                }
                Icon(Icons.Rounded.UnfoldMore, null, tint = TextLo, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(open, onDismissRequest = { open = false }, containerColor = Surface2) {
                accounts.forEach { acc ->
                    DropdownMenuItem(text = { Text(acc.email, color = TextHi) }, onClick = { open = false; onChange(MAILBOX_FIELD, acc.id) })
                }
                DropdownMenuItem(text = { Text("None", color = TextMid) }, onClick = { open = false; onChange(MAILBOX_FIELD, "") })
            }
        }
        if (linked != null) {
            MailPurpose.entries.forEach { p ->
                TextInput(p.label, fields[p.field].orEmpty(), kind = TextKind.EMAIL) { onChange(p.field, it) }
            }
            Text(
                "Addresses or domains, separated by commas: alerts@hdfcbank.net, hdfcbank.bank.in. Leave one empty to skip it.",
                color = TextLo, fontSize = 12.sp, lineHeight = 16.sp,
            )
        }
    }
}

/** One line for the open card: which mailbox, and what it reads from there. Hidden until a mailbox exists. */
@Composable
fun MailLinkRow(item: WalletItem, onUpdate: (WalletItem) -> Unit, modifier: Modifier = Modifier) {
    val accounts by Mailboxes.all.collectAsState()
    if (accounts.isEmpty()) return
    var editing by remember { mutableStateOf(false) }
    val link = item.mailLink()
    val reads = MailPurpose.entries.filter { link.senders(it).isNotEmpty() }
        .joinToString(", ") { it.label.removeSuffix(" from") }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Surface2).border(1.dp, Stroke, shape).clickable { editing = true }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Email, null, tint = TextMid, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Mailbox", color = TextLo, fontSize = 12.sp)
            Text(link.mailbox?.email ?: "Not linked", color = if (link.mailbox != null) TextHi else TextMid, fontSize = 15.sp)
            if (link.mailbox != null && reads.isNotEmpty()) Text(reads, color = TextMid, fontSize = 13.sp)
        }
    }
    if (editing) MailLinkSheet(item, onSave = { onUpdate(it); editing = false }, onDismiss = { editing = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MailLinkSheet(item: WalletItem, onSave: (WalletItem) -> Unit, onDismiss: () -> Unit) {
    val draft = remember { mutableStateMapOf<String, String>().apply { putAll(item.fields.filterKeys { it in MailKeys }) } }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surface1, sheetState = rememberModalBottomSheetState(true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).imePadding().navigationBarsPadding()) {
            Text("Mail", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Text(
                "Where ${item.title} sends its mail, and who it comes from. OTPs fill themselves in during sign-ins.",
                color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
            MailLinkFields(draft) { k, v -> if (v.isBlank()) draft.remove(k) else draft[k] = v }
            Spacer(Modifier.height(20.dp))
            val shape = RoundedCornerShape(12.dp)
            Box(
                Modifier.fillMaxWidth().height(48.dp).clip(shape).background(Brass).clickable {
                    val cleaned = draft.mapValues { (k, v) -> if (k == MAILBOX_FIELD) v else MailLink.parseSenders(v).joinToString(", ") }
                        .filterValues { it.isNotEmpty() }
                    onSave(item.copy(fields = item.fields.filterKeys { it !in MailKeys } + cleaned))
                },
                contentAlignment = Alignment.Center,
            ) { Text("Save", color = OnBrass, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.height(16.dp))
        }
    }
}
