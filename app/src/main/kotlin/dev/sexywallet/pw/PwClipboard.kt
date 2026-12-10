package dev.sexywallet.pw

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/** Copies vault values and wipes secrets off the clipboard after [PwSession.clipboardClear] seconds. */
object PwClipboard {
    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    fun copy(ctx: Context, label: String, text: String, sensitive: Boolean, toast: Boolean = false) {
        val app = ctx.applicationContext
        dev.sexywallet.ui.copyToClipboard(app, label, text, sensitive)
        if (toast && Build.VERSION.SDK_INT >= 33) Toast.makeText(app, "$label copied", Toast.LENGTH_SHORT).show()
        pending?.let { main.removeCallbacks(it) }; pending = null
        val secs = PwSession.clipboardClear
        if (!sensitive || secs <= 0) return
        val r = Runnable {
            val cm = app.getSystemService(ClipboardManager::class.java)
            // in the background Android may not let us read it; then clear anyway, like Bitwarden
            val now = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
            if (now == null || now == text) runCatching {
                if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
            }
            pending = null
        }
        pending = r
        main.postDelayed(r, secs * 1000L)
    }
}
