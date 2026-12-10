package dev.sexywallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.sexywallet.data.ItemType
import dev.sexywallet.nfc.CardScanner
import dev.sexywallet.nfc.LocalCardScanner
import dev.sexywallet.ui.Ease
import dev.sexywallet.ui.EditScreen
import dev.sexywallet.ui.HomeScreen
import dev.sexywallet.ui.LockScreen
import dev.sexywallet.ui.PasswordDialog
import dev.sexywallet.ui.SettingsSheet
import dev.sexywallet.ui.SexyTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val vm: WalletViewModel by viewModels()
    private lateinit var scanner: CardScanner
    private var locked by mutableStateOf(false)
    private lateinit var lockClock: dev.sexywallet.data.LockClock
    private var prompting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        dev.sexywallet.services.RawLog.dir = filesDir
        dev.sexywallet.services.mail.Mailboxes.init(this)
        dev.sexywallet.pw.PwSession.init(this)
        scanner = CardScanner(this)
        lockClock = dev.sexywallet.data.LockClock(this)
        // Android may rebuild the activity (or the whole process) while it's in the background; only lock again if
        // it was locked or the grace period has run out
        // the vault gate (fingerprint, PIN or master password) now guards the whole app; the old screen-lock prompt is retired
        locked = false

        lifecycleScope.launch {
            vm.settings.collect { s ->
                if (s.blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)

            }
        }

        Extras.takeIntent(this, intent)

        setContent {
            SexyTheme {
                CompositionLocalProvider(LocalCardScanner provides scanner) {
                    AnimatedContent(locked, transitionSpec = { fadeIn(tween(300, easing = Ease)) togetherWith fadeOut(tween(200)) },
                        label = "lock") { isLocked ->
                        if (isLocked) LockScreen(onUnlock = ::authenticate)
                        else Box(Modifier.fillMaxSize().background(dev.sexywallet.ui.Ink)) {
                            dev.sexywallet.ui.pw.PwGate { WalletApp(vm, onLock = { dev.sexywallet.pw.PwSession.lock() }) }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Extras.takeIntent(this, intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_LOCKED, locked)
    }

    override fun onResume() { super.onResume(); scanner.onResume() }
    override fun onPause() { scanner.onPause(); super.onPause() }

    override fun onStop() {
        super.onStop()
        lockClock.left(unlocked = !locked)
        if (!isChangingConfigurations) dev.sexywallet.pw.PwSession.foreground(false)
    }

    override fun onStart() {
        super.onStart()
        dev.sexywallet.pw.PwSession.foreground(true)
        dev.sexywallet.pw.PassSync.resumed()

    }

    private fun authenticate() {
        if (prompting) return
        val auth = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(this, "No screen lock is set on this phone, so app lock can't work", Toast.LENGTH_LONG).show()
            locked = false
            return
        }
        prompting = true
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false; locked = false
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { prompting = false }
        }).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock ${Extras.APP_NAME}")
                .setSubtitle("Use your fingerprint or screen lock")
                .setAllowedAuthenticators(auth)
                .build()
        )
    }

    private companion object {
        const val KEY_LOCKED = "locked"
        const val AUTO_LOCK_MS = 30_000L
    }
}

@Composable
private fun WalletApp(vm: WalletViewModel, onLock: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by vm.items.collectAsState()
    val loaded by vm.loaded.collectAsState()
    if (!loaded) return
    val settings by vm.settings.collectAsState()
    val toast by vm.toast.collectAsState()
    // route: "home" | "edit:<id>" | "new"; a pulled-out card is `selected`
    var route by rememberSaveable { mutableStateOf("home") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var homeTab by rememberSaveable { mutableStateOf("all") }
    var showSettings by remember { mutableStateOf(false) }
    var exportPw by remember { mutableStateOf<String?>(null) }
    var askExportPw by remember { mutableStateOf(false) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    var needsEncryption by remember { mutableStateOf<dev.sexywallet.data.WalletItem?>(null) }

    LaunchedEffect(toast) {
        toast?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.consumeToast() }
    }

    Extras.Overlay(items, vm::upsert, ctx as? MainActivity)

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pw = exportPw
        if (uri != null && pw != null) vm.export(uri, pw)
        exportPw = null
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            if (vm.needsPassword(uri)) importUri = uri else vm.import(uri, "")
        }
    }

    AnimatedContent(
        route,
        transitionSpec = {
            (fadeIn(tween(300, easing = Ease)) + slideInVertically(tween(300, easing = Ease)) { it / 60 }) togetherWith
                fadeOut(tween(150))
        },
        label = "nav",
    ) { r ->
        when {
            r == "home" -> HomeScreen(
                items = items,
                encrypted = true,
                demo = settings.demo,
                showBalance = settings.homeBalance,
                tab = homeTab,
                onTab = { homeTab = it },
                selectedId = selected,
                onSelect = { selected = it },
                onAdd = { route = "new" },
                onSettings = { showSettings = true },
                onEdit = { route = "edit:${it.id}" },
                onDelete = {
                    Extras.onDelete(ctx, it)
                    vm.delete(it.id); selected = null
                },
                onReorder = vm::reorder,
                onUpdate = vm::upsert,
                onVault = { route = "pw:" + it },
            )
            r.startsWith("pw:") -> dev.sexywallet.ui.pw.PasswordsScreen(start = r.removePrefix("pw:"), onBack = { route = "home" }) { w ->
                // a wallet entry opened from the vault: show it on the stack, or open its editor
                when {
                    w.startsWith("edit:") -> route = w
                    w.startsWith("tab:") -> { homeTab = w.removePrefix("tab:"); selected = null; route = "home" }
                    else -> { selected = w; homeTab = "all"; route = "home" }
                }
            }
            r == "ai" -> dev.sexywallet.ui.AiScreen(onBack = { route = "home" })
            r == "qrsettings" -> dev.sexywallet.ui.QrSettingsScreen(onBack = { route = "home" })
            r == "mail" -> dev.sexywallet.ui.MailScreen(items, onBack = { route = "home" })
            r == "new" -> dev.sexywallet.ui.AddHub(
                onPick = { k -> route = when (k) {
                    dev.sexywallet.ui.AddKind.BANK -> "add:bank"
                    dev.sexywallet.ui.AddKind.ID -> "add:id"
                    dev.sexywallet.ui.AddKind.CARD -> "add:card"
                } },
                onClose = { route = "home" },
            )
            r == "add:id" -> dev.sexywallet.ui.AddIdScreen(
                onPanScan = { route = "scanid" }, onPanManual = { route = "add:pan" },
                onAadhaarUidai = { route = if (Extras.UIDAI) "aadhaar" else "scanid" }, onAadhaarScan = { route = "scanid" },
                onOther = { route = "add:doc:$it" },
                onBack = { route = "new" },
            )
            r == "scanid" -> dev.sexywallet.ui.QrScanScreen(
                onCancel = { route = "add:id" },
                onOpenSettings = { route = "qrsettings" },
                onResult = { result ->
                    // both special designs list Classic first
                    val item = dev.sexywallet.services.idqr.IdQrImport.toItem(result, items, newTheme = 0)
                    if (vm.needsEncryptionFor(item)) needsEncryption = item
                    else { vm.upsert(item); selected = item.id; route = "home" }
                },
            )
            Extras.routes(r) -> Extras.Route(r, items, go = { route = it }) { item ->
                if (vm.needsEncryptionFor(item)) needsEncryption = item
                else { vm.upsert(item); selected = item.id; route = "home" }
            }
            else -> {
                val existing = if (r.startsWith("edit:")) items.firstOrNull { it.id == r.removePrefix("edit:") } else null
                EditScreen(
                    existing = existing,
                    initialType = if (r == "add:pan" || r.startsWith("add:doc:")) ItemType.ID else ItemType.CARD,
                    lockType = existing == null,
                    preset = when {
                        r == "add:pan" -> mapOf("docType" to "PAN")
                        r.startsWith("add:doc:") -> mapOf("docType" to r.removePrefix("add:doc:"))
                        else -> emptyMap()
                    },
                    onCancel = { route = if (existing != null) "home" else if (r == "add:pan" || r.startsWith("add:doc:")) "add:id" else "new" },
                    onAddAadhaar = { route = if (Extras.UIDAI) "aadhaar" else "scanid" },
                    onScanIdQr = { route = "scanid" },
                    onAddSbi = { route = "sbi" },
                    onAddKotak = { route = "kotak" },
                    onSave = {
                        if (vm.needsEncryptionFor(it)) needsEncryption = it
                        else { vm.upsert(it); selected = it.id; route = "home" }
                    },
                )
            }
        }
    }

    if (showSettings) SettingsSheet(
        settings = settings,
        onChange = vm::updateSettings,
        onDismiss = { showSettings = false },
        onExport = { showSettings = false; askExportPw = true },
        onImport = { showSettings = false; importLauncher.launch(arrayOf("*/*")) },
        onLock = { showSettings = false; onLock() },
        onAi = { showSettings = false; route = "ai" },
        onQrScanner = { showSettings = false; route = "qrsettings" },
        onMail = { showSettings = false; route = "mail" },
        onVault = { showSettings = false; route = "pw:settings" },
    )
    if (askExportPw) PasswordDialog("Export items", forExport = true, onDismiss = { askExportPw = false }) { pw ->
        askExportPw = false
        exportPw = pw
        val date = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        exportLauncher.launch(if (pw.isEmpty()) "sexywallet-$date.json" else "sexywallet-$date.swb")
    }
    needsEncryption?.let { item ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { needsEncryption = null },
            containerColor = dev.sexywallet.ui.Surface2,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            title = { androidx.compose.material3.Text("Turn on encryption") },
            text = {
                androidx.compose.material3.Text(
                    "Aadhaar, payment cards and bank logins are only stored encrypted, with a key kept in this phone's secure hardware. " +
                        "Turn on storage encryption to save this.",
                    color = dev.sexywallet.ui.TextMid,
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    vm.enableEncryptionAndSave(item); selected = item.id; route = "home"; needsEncryption = null
                }) { androidx.compose.material3.Text("Turn on and save", color = dev.sexywallet.ui.Brass) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { needsEncryption = null }) {
                    androidx.compose.material3.Text("Cancel", color = dev.sexywallet.ui.TextHi)
                }
            },
        )
    }
    importUri?.let { uri ->
        PasswordDialog("Backup password", forExport = false, onDismiss = { importUri = null }) { pw ->
            importUri = null
            vm.import(uri, pw)
        }
    }
}

