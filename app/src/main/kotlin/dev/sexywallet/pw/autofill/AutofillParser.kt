package dev.sexywallet.pw.autofill

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

/** The fields we can fill on one screen, and who the screen belongs to. */
class ParsedScreen(
    val pkg: String,
    val webDomain: String?,
    val username: List<AutofillId>,
    val password: List<AutofillId>,
    val newPassword: List<AutofillId>,
    val otp: List<AutofillId>,
    val values: Map<AutofillId, String>,
) {
    val all get() = (username + password + newPassword + otp).distinct()
    val fillable get() = username.isNotEmpty() || password.isNotEmpty() || newPassword.isNotEmpty() || otp.isNotEmpty()
    val focusIsLogin get() = password.isNotEmpty() || newPassword.isNotEmpty() || username.isNotEmpty()
    fun first(ids: List<AutofillId>) = ids.firstNotNullOfOrNull { values[it]?.takeIf { v -> v.isNotBlank() } }
}

object AutofillParser {
    private val USER_WORDS = listOf("user", "email", "e-mail", "login", "account", "phone", "mobile", "userid", "customer", "identifier", "handle")
    private val PASS_WORDS = listOf("password", "passwd", "pass", "pwd", "pin", "mpin", "secret")
    private val OTP_WORDS = listOf("otp", "one-time", "onetime", "2fa", "totp", "verification code", "auth code", "token")
    private val NOT_LOGIN = listOf("search", "query", "captcha", "coupon", "promo", "amount", "address", "zip", "city")

    private enum class Kind { USER, PASS, NEW_PASS, OTP, TEXT, NONE }

    fun parse(structure: AssistStructure): ParsedScreen {
        val pkg = structure.activityComponent.packageName
        var domain: String? = null
        val order = ArrayList<Pair<AutofillId, Kind>>()
        val values = HashMap<AutofillId, String>()

        fun visit(n: AssistStructure.ViewNode) {
            n.webDomain?.takeIf { it.isNotBlank() }?.let { if (domain == null) domain = it }
            val id = n.autofillId
            if (id != null && n.autofillType == View.AUTOFILL_TYPE_TEXT && n.visibility == View.VISIBLE) {
                val k = classify(n)
                if (k != Kind.NONE) order += id to k
                n.autofillValue?.takeIf { it.isText }?.textValue?.toString()?.let { values[id] = it }
            }
            for (i in 0 until n.childCount) visit(n.getChildAt(i))
        }
        for (i in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(i).rootViewNode)

        val user = order.filter { it.second == Kind.USER }.map { it.first }.toMutableList()
        val pass = order.filter { it.second == Kind.PASS }.map { it.first }
        val newPass = order.filter { it.second == Kind.NEW_PASS }.map { it.first }
        val otp = order.filter { it.second == Kind.OTP }.map { it.first }
        // no labelled username: the plain text field just before the first password field
        val firstPw = order.indexOfFirst { it.second == Kind.PASS || it.second == Kind.NEW_PASS }
        if (user.isEmpty() && firstPw > 0) order.subList(0, firstPw).lastOrNull { it.second == Kind.TEXT }?.let { user += it.first }
        return ParsedScreen(pkg, domain, user, pass, newPass, otp, values)
    }

    private fun classify(n: AssistStructure.ViewNode): Kind {
        n.autofillHints?.map { it.lowercase() }?.let { hints ->
            when {
                hints.any { it.contains("newpassword") || it == "new-password" } -> return Kind.NEW_PASS
                hints.any { it.contains("password") } -> return Kind.PASS
                hints.any { it.contains("otp") || it.contains("one-time") || it.contains("smsotp") } -> return Kind.OTP
                hints.any { it.contains("username") || it.contains("email") || it.contains("phone") } -> return Kind.USER
                else -> {}
            }
        }
        val html = n.htmlInfo
        if (html != null) {
            val attrs = html.attributes.orEmpty().associate { it.first.lowercase() to (it.second ?: "").lowercase() }
            if (html.tag.lowercase() != "input") return Kind.NONE
            val type = attrs["type"] ?: "text"
            val ac = attrs["autocomplete"].orEmpty()
            val words = listOf(attrs["name"], attrs["id"], attrs["placeholder"], attrs["aria-label"], attrs["label"]).joinToString(" ") { it.orEmpty() }
            return when {
                type in setOf("hidden", "submit", "button", "checkbox", "radio", "search", "file", "image") -> Kind.NONE
                ac.contains("new-password") -> Kind.NEW_PASS
                type == "password" || ac.contains("current-password") -> Kind.PASS
                ac.contains("one-time-code") || OTP_WORDS.any { words.contains(it) } -> Kind.OTP
                ac.contains("username") || type == "email" || ac.contains("email") || type == "tel" && USER_WORDS.any { words.contains(it) } -> Kind.USER
                NOT_LOGIN.any { words.contains(it) } -> Kind.NONE
                USER_WORDS.any { words.contains(it) } -> Kind.USER
                type == "text" || type == "tel" || type.isEmpty() -> Kind.TEXT
                else -> Kind.NONE
            }
        }
        val it = n.inputType
        val cls = it and InputType.TYPE_MASK_CLASS
        val variation = it and InputType.TYPE_MASK_VARIATION
        val words = listOfNotNull(n.idEntry, n.hint, n.contentDescription?.toString(), n.text?.toString().takeIf { _ -> false })
            .joinToString(" ").lowercase()
        if (cls == InputType.TYPE_CLASS_TEXT) {
            when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ->
                    return if (words.contains("new") || words.contains("confirm")) Kind.NEW_PASS else Kind.PASS
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> return Kind.USER
            }
        }
        if (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return Kind.PASS
        if (OTP_WORDS.any { words.contains(it) }) return Kind.OTP
        if (PASS_WORDS.any { words.contains(it) } && cls != 0) return Kind.PASS
        if (NOT_LOGIN.any { words.contains(it) }) return Kind.NONE
        if (USER_WORDS.any { words.contains(it) }) return Kind.USER
        return if (cls == InputType.TYPE_CLASS_TEXT || cls == InputType.TYPE_CLASS_PHONE) Kind.TEXT else Kind.NONE
    }
}
