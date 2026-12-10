package dev.sexywallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.Settings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: Settings,
    onChange: ((Settings) -> Settings) -> Unit,
    onDismiss: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onLock: () -> Unit,
    onAi: () -> Unit,
    onQrScanner: () -> Unit,
    onMail: () -> Unit,
    onVault: () -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface1, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Settings", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp))

            Label("Wallet")
            ToggleRow(Icons.Outlined.Slideshow, "Demo mode", "Show sample cards. Your own items stay saved and come back when you turn it off",
                settings.demo) { v -> onChange { it.copy(demo = v) } }
            if (dev.sexywallet.Extras.BANKS) ToggleRow(Icons.Outlined.AccountBalanceWallet, "Balance on home", "Show your total bank balance at the top. Off shows just \"Wallet\"",
                settings.homeBalance) { v -> onChange { it.copy(homeBalance = v) } }
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var party by remember { mutableStateOf(false) }
            val summary = remember(party) { celebrationSummary(CelebrationStore.load(ctx)) }
            if (dev.sexywallet.Extras.BANKS) ActionRow(Icons.Outlined.Celebration, "Payment celebration", summary) { party = true }
            if (party) CelebrationPage { party = false }

            Label("Privacy")
            ActionRow(Icons.Outlined.Shield, "Vault & unlock", "Master password, fingerprint, PIN, auto-lock, autofill and passkeys. Everything here is encrypted with it", onVault)
            ToggleRow(Icons.Outlined.ScreenLockPortrait, "Block screenshots", "Also hides the app in recent apps",
                settings.blockScreenshots) { v -> onChange { it.copy(blockScreenshots = v) } }

            HorizontalDivider(color = Stroke, modifier = Modifier.padding(top = 8.dp))
            Label("Services")
            ActionRow(Icons.Outlined.AutoAwesome, "AI", "On-device or cloud, for captchas and photo scanning", onAi)
            ActionRow(Icons.Outlined.QrCodeScanner, "QR scanner", "ZXing-C++ or ML Kit, for Aadhaar and PAN QR codes", onQrScanner)
            ActionRow(Icons.Outlined.Email, "Mail", "Your IMAP mailboxes, for OTPs and statements", onMail)

            HorizontalDivider(color = Stroke, modifier = Modifier.padding(top = 8.dp))
            Label("Backup")
            Text("Passwords, passkeys and the rest have their own export under Vault & unlock", color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
            ActionRow(Icons.Outlined.Upload, "Export", "Save all items to a file, with an optional password", onExport)
            ActionRow(Icons.Outlined.Download, "Import", "Merge items from an exported file", onImport)
            ActionRow(Icons.Outlined.Lock, "Lock now", "Locks the whole wallet straight away", onLock)
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp))
}

@Composable
private fun RowShell(icon: ImageVector, title: String, sub: String, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = TextMid, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = TextMid, fontSize = 13.sp, lineHeight = 18.sp)
        }
        trailing()
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) = RowShell(icon, title, sub, onClick)

@Composable
private fun ToggleRow(icon: ImageVector, title: String, sub: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    RowShell(icon, title, sub, onClick = { onToggle(!checked) }) {
        Spacer(Modifier.width(12.dp))
        Switch(
            checked, onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnBrass, checkedTrackColor = Brass,
                uncheckedThumbColor = TextLo, uncheckedTrackColor = Surface2, uncheckedBorderColor = StrokeHi,
            ),
        )
    }
}

/** Export: password optional (empty means a plain JSON file). Import: password required. */
@Composable
fun PasswordDialog(title: String, forExport: Boolean, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val ok = if (forExport) pw.isEmpty() || (pw.length >= 6 && pw == pw2) else pw.isNotEmpty()
    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Brass, focusedLabelColor = Brass, cursorColor = Brass,
        unfocusedBorderColor = StrokeHi)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface2,
        shape = RoundedCornerShape(20.dp),
        title = { Text(title, fontWeight = FontWeight.Medium) },
        text = {
            Column {
                if (forExport) {
                    Text("Leave empty to save a plain JSON file", color = TextMid, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(pw, { pw = it }, label = { Text(if (forExport) "Password, optional" else "Password") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = colors,
                    shape = RoundedCornerShape(10.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (forExport && pw.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(pw2, { pw2 = it }, label = { Text("Repeat password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), colors = colors, shape = RoundedCornerShape(10.dp),
                        isError = pw2.isNotEmpty() && pw != pw2,
                        supportingText = if (pw.length in 1..5) ({ Text("At least 6 characters") }) else null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, onClick = { onDone(pw) }) {
                Text(if (forExport && pw.isEmpty()) "Export without password" else "Continue", color = if (ok) Brass else TextLo)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = TextHi) } },
    )
}
