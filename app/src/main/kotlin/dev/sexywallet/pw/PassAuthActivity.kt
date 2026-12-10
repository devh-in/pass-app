package dev.sexywallet.pw

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Where pass.devh.in sends the browser back: sexywallet://pass/callback?code=… (or ?linked=…, ?error=…). */
class PassAuthActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PwSession.init(this)
        val uri = intent?.data
        val code = uri?.getQueryParameter("code")
        val linked = uri?.getQueryParameter("linked")
        val error = uri?.getQueryParameter("error")
        val app = applicationContext
        val toast = { m: String -> Toast.makeText(app, m, Toast.LENGTH_LONG).show() }
        when {
            code != null -> CoroutineScope(Dispatchers.Main).launch {
                val err = PassSync.finishSignIn(code)
                toast(err ?: "Signed in to pass.devh.in · syncing")
            }
            linked != null -> {
                toast(when (linked) {
                    "ok" -> "Address added"
                    "same" -> "That address is already on your account"
                    "moved" -> "The two accounts are now one"
                    "both_vaults" -> "That address has its own vault. Reset it on pass.devh.in first, then add it again."
                    "too_many" -> "An account can have up to 10 addresses"
                    else -> "Couldn't add the address"
                })
                CoroutineScope(Dispatchers.IO).launch { runCatching { PassSync.refreshMe() } }
            }
            error != null -> toast(if (error == "cancelled") "Sign-in cancelled" else "Sign-in failed. Try again.")
        }
        // back to the app where the person started
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
