package dev.sexywallet.pw.autofill

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.sexywallet.R
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwProviderActivity
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.Totp

/**
 * The fallback for apps and browsers that don't speak Android autofill. When a password box gets focus, a small
 * brass chip appears under it; tapping it picks a login (after unlock) and types it in with accessibility actions.
 * Browsers' address bars give us the site so the right logins come first.
 */
class PwAccessibilityService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var chip: LinearLayout? = null
    private var chipFor: String? = null
    private val wm by lazy { getSystemService(WindowManager::class.java) }

    /** Web domain of the browser page in front, read from its URL bar. */
    private var lastUrl: String? = null
    private var lastPkg: String? = null

    override fun onServiceConnected() { instance = this; PwSession.init(this) }
    override fun onDestroy() { instance = null; hideChip(); super.onDestroy() }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!PwSession.accessibility) { hideChip(); return }
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui") return
        if (pkg != lastPkg) { lastPkg = pkg; lastUrl = null }
        URL_BARS[pkg]?.let { idName -> readUrl(idName)?.let { lastUrl = it } }

        pending?.let { p ->
            if (p.pkg == pkg && SystemClock.elapsedRealtime() - p.at < 15_000) { main.postDelayed({ fillNow(p) }, 250); pending = null }
        }

        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED, AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val n = e.source ?: return
                if (n.isPassword && n.isEditable) showChip(n, pkg) else if (n.isEditable && !looksLogin(n)) hideChip()
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> hideChip()
        }
    }

    private fun looksLogin(n: AccessibilityNodeInfo): Boolean {
        val root = rootInActiveWindow ?: return false
        return findAll(root) { it.isPassword && it.isEditable }.isNotEmpty()
    }

    private fun readUrl(idName: String): String? {
        val root = rootInActiveWindow ?: return null
        val n = root.findAccessibilityNodeInfosByViewId(idName).firstOrNull() ?: return null
        if (n.isFocused) return null   // being typed into
        val t = n.text?.toString()?.trim().orEmpty()
        if (t.isEmpty() || t.contains(' ')) return null
        return dev.sexywallet.pw.hostOf(if (t.contains("://")) t else "https://$t")
    }

    // ---------------------------------------------------------------- chip

    private fun showChip(field: AccessibilityNodeInfo, pkg: String) {
        val r = Rect().also { field.getBoundsInScreen(it) }
        hideChip()
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt() }
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(8f), dp(14f), dp(8f))
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(0xFF1F1F21.toInt()); setStroke(dp(1f), 0x29EDEDED) }
            elevation = dp(6f).toFloat()
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pw_key) }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
            addView(TextView(context).apply {
                text = "Fill with ${dev.sexywallet.Extras.APP_NAME}"; setTextColor(0xFFEDEDED.toInt()); textSize = 13f; setPadding(dp(8f), 0, 0, 0)
            })
            setOnClickListener { hideChip(); openPicker(pkg) }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = r.left; y = r.bottom + dp(4f) }
        runCatching { wm.addView(v, lp); chip = v; chipFor = pkg }
        v.alpha = 0f; v.translationY = -dp(6f).toFloat()
        v.animate().alpha(1f).translationY(0f).setDuration(180).start()
        main.removeCallbacksAndMessages(CHIP_TIMEOUT)
        main.postAtTime({ hideChip() }, CHIP_TIMEOUT, SystemClock.uptimeMillis() + 8000)
    }

    private fun hideChip() {
        chip?.let { runCatching { wm.removeView(it) } }
        chip = null; chipFor = null
    }

    private fun openPicker(pkg: String) {
        startActivity(Intent(this, PwProviderActivity::class.java).setAction(PwProviderActivity.A11Y_PICK)
            .putExtra("pkg", pkg).putExtra("domain", if (pkg in URL_BARS) lastUrl else null)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
    }

    // ---------------------------------------------------------------- fill

    private data class Pending(val pkg: String, val item: PwItem, val at: Long)

    private fun fillNow(p: Pending) {
        val root = rootInActiveWindow ?: return
        val edits = findAll(root) { it.isEditable && it.isVisibleToUser }
        val pw = edits.filter { it.isPassword }
        val firstPw = edits.indexOfFirst { it.isPassword }
        val user = if (firstPw > 0) edits[firstPw - 1] else edits.firstOrNull { !it.isPassword && it.isFocused }
        if (user != null && p.item.username.isNotEmpty() && !user.isPassword) setText(user, p.item.username)
        pw.firstOrNull()?.let { setText(it, p.item.password) }
        if (pw.isEmpty()) Totp.parse(p.item.totp)?.code()?.let { code -> edits.firstOrNull { it.isFocused }?.let { setText(it, code) } }
    }

    private fun setText(n: AccessibilityNodeInfo, s: String) {
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        })
    }

    private fun findAll(n: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(x: AccessibilityNodeInfo?) {
            x ?: return
            if (pred(x)) out += x
            for (i in 0 until x.childCount) walk(x.getChild(i))
        }
        walk(n)
        return out
    }

    companion object {
        @Volatile var instance: PwAccessibilityService? = null
        @Volatile private var pending: Pending? = null
        private val CHIP_TIMEOUT = Any()

        /** Called by the picker once a login is chosen: fills when the app comes back to the front. */
        fun fillWhenBack(pkg: String, item: PwItem) {
            pending = Pending(pkg, item, SystemClock.elapsedRealtime())
            instance?.let { s -> s.main.postDelayed({ pending?.let { p -> if (s.rootInActiveWindow?.packageName == p.pkg) { pending = null; s.fillNow(p) } } }, 600) }
        }

        val enabled get() = instance != null

        private val URL_BARS = mapOf(
            "com.android.chrome" to "com.android.chrome:id/url_bar",
            "com.chrome.beta" to "com.chrome.beta:id/url_bar",
            "com.brave.browser" to "com.brave.browser:id/url_bar",
            "com.microsoft.emmx" to "com.microsoft.emmx:id/url_bar",
            "com.vivaldi.browser" to "com.vivaldi.browser:id/url_bar",
            "com.kiwibrowser.browser" to "com.kiwibrowser.browser:id/url_bar",
            "org.mozilla.firefox" to "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
            "org.mozilla.fenix" to "org.mozilla.fenix:id/mozac_browser_toolbar_url_view",
            "org.mozilla.focus" to "org.mozilla.focus:id/mozac_browser_toolbar_url_view",
            "com.duckduckgo.mobile.android" to "com.duckduckgo.mobile.android:id/omnibarTextInput",
            "com.sec.android.app.sbrowser" to "com.sec.android.app.sbrowser:id/location_bar_edit_text",
            "com.opera.browser" to "com.opera.browser:id/url_field",
            "com.heytap.browser" to "com.heytap.browser:id/url_bar",
        )
    }
}
