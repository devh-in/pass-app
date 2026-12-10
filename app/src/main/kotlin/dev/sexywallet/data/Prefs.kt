package dev.sexywallet.data

import android.content.Context

data class Settings(
    val appLock: Boolean = false,
    val encrypt: Boolean = false,
    val blockScreenshots: Boolean = false,
    val demo: Boolean = false,
    /** Seconds away from the app before it locks again; 0 locks as soon as you leave. */
    val lockAfter: Int = 60,
    /** The total balance at the top of home; off shows the plain "Wallet" title. */
    val homeBalance: Boolean = true,
)

/** The choices offered for [Settings.lockAfter]. */
val LOCK_AFTER_CHOICES = listOf(0 to "Immediately", 30 to "30 s", 60 to "1 min", 300 to "5 min", 900 to "15 min")

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = Settings(
        appLock = sp.getBoolean("appLock", false),
        encrypt = sp.getBoolean("encrypt", false),
        blockScreenshots = sp.getBoolean("blockScreenshots", false),
        demo = sp.getBoolean("demo", false),
        lockAfter = sp.getInt("lockAfter", 60),
        homeBalance = sp.getBoolean("homeBalance", true),
    )

    fun save(s: Settings) {
        sp.edit()
            .putBoolean("appLock", s.appLock)
            .putBoolean("encrypt", s.encrypt)
            .putBoolean("blockScreenshots", s.blockScreenshots)
            .putBoolean("demo", s.demo)
            .putInt("lockAfter", s.lockAfter)
            .putBoolean("homeBalance", s.homeBalance)
            .apply()
    }
}

/**
 * When the app was last left, kept on disk so it survives Android recreating the activity or killing the process
 * while it's in the background. Uses the time since boot, so changing the clock can't skip the lock and a reboot
 * always locks.
 */
class LockClock(context: Context) {
    private val sp = context.getSharedPreferences("lock", Context.MODE_PRIVATE)

    fun left(unlocked: Boolean) {
        sp.edit().putLong("at", android.os.SystemClock.elapsedRealtime()).putBoolean("unlocked", unlocked).apply()
    }

    /** True when the wallet should ask again: it was locked when left, or has been away longer than [graceSeconds]. */
    fun expired(graceSeconds: Int): Boolean {
        val at = sp.getLong("at", 0L)
        val now = android.os.SystemClock.elapsedRealtime()
        if (at == 0L || at > now || !sp.getBoolean("unlocked", false)) return true
        return now - at > graceSeconds * 1000L
    }
}
