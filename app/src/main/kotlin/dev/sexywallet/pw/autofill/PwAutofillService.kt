package dev.sexywallet.pw.autofill

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.slice.Slice
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi
import dev.sexywallet.R
import dev.sexywallet.pw.PwItem
import dev.sexywallet.pw.PwProviderActivity
import dev.sexywallet.pw.PwSearch
import dev.sexywallet.pw.PwSession
import dev.sexywallet.pw.PwState
import dev.sexywallet.pw.Totp
import dev.sexywallet.pw.baseDomain
import dev.sexywallet.pw.hostOf
import java.util.concurrent.atomic.AtomicInteger

/**
 * Android autofill: offers the vault's logins for the site (from the browser's web domain) or the app, fills
 * usernames, passwords and one-time codes, and offers to save what you typed. When the vault is locked the
 * suggestion is "Unlock ${dev.sexywallet.Extras.APP_NAME}", which unlocks and then fills in one go.
 */
class PwAutofillService : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        PwSession.init(this)
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess(null)
        val screen = AutofillParser.parse(structure)
        if (!screen.fillable || screen.pkg == packageName || PwSession.state.value == PwState.NONE) return callback.onSuccess(null)
        val blocked = PwSession.blocked
        if (screen.pkg in blocked || screen.webDomain?.let { hostOf(it) }?.let { h -> h in blocked || baseDomain(h) in blocked } == true) return callback.onSuccess(null)
        val inline = if (Build.VERSION.SDK_INT >= 30) request.inlineSuggestionsRequest?.inlinePresentationSpecs.orEmpty() else emptyList()
        callback.onSuccess(response(this, screen, inline))
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        PwSession.init(this)
        val structure = request.fillContexts.lastOrNull()?.structure ?: return callback.onSuccess()
        val screen = AutofillParser.parse(structure)
        val password = screen.first(screen.newPassword) ?: screen.first(screen.password)
        if (password.isNullOrEmpty()) return callback.onSuccess()
        // earlier screens of a two-step login may hold the username
        val user = screen.first(screen.username) ?: request.fillContexts.reversed().firstNotNullOfOrNull { c ->
            AutofillParser.parse(c.structure).let { it.first(it.username) }
        }.orEmpty()
        val i = Intent(this, PwProviderActivity::class.java).setAction(PwProviderActivity.AUTOFILL_SAVE)
            .putExtra("username", user).putExtra("password", password)
            .putExtra("domain", screen.webDomain).putExtra("pkg", screen.pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        callback.onSuccess(PendingIntent.getActivity(this, codes.incrementAndGet(), i,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_CANCEL_CURRENT).intentSender)
    }

    companion object {
        private val codes = AtomicInteger(5000)

        /** The full response for [screen]: datasets when unlocked, an unlock row when not; plus save info. */
        fun response(ctx: Context, screen: ParsedScreen, inline: List<InlinePresentationSpec>): FillResponse {
            val b = FillResponse.Builder()
            val ids = screen.all.toTypedArray()
            if (!PwSession.unlocked) {
                // a dataset (not response) authentication, so unlocking can hand back the login and fill at once
                val i = pending(ctx, pickIntent(ctx, PwProviderActivity.AUTOFILL_UNLOCK, screen))
                val ds = Dataset.Builder(presentation(ctx, "Unlock ${dev.sexywallet.Extras.APP_NAME}", label(screen))).setAuthentication(i.intentSender)
                ids.forEach { id -> @Suppress("DEPRECATION") ds.setValue(id, null) }
                if (Build.VERSION.SDK_INT >= 30) inline.firstOrNull()?.let { spec ->
                    inlineOf(ctx, spec, "Unlock ${dev.sexywallet.Extras.APP_NAME}", null, i)?.let { ds.setInlinePresentation(it) }
                }
                b.addDataset(ds.build())
            } else {
                val matches = PwSearch.forTarget(PwSession.items.value, screen.webDomain, screen.pkg).take(6)
                val max = (inline.size - 1).coerceAtLeast(0)
                matches.forEachIndexed { n, item ->
                    b.addDataset(dataset(ctx, screen, item, if (n < max) inline.getOrNull(n) else null))
                }
                // always one way into the whole vault, for logins saved under another name
                val pick = pending(ctx, pickIntent(ctx, PwProviderActivity.AUTOFILL_PICK, screen))
                val ds = Dataset.Builder(presentation(ctx, if (matches.isEmpty()) "Search ${dev.sexywallet.Extras.APP_NAME}" else "Other logins…", label(screen)))
                    .setAuthentication(pick.intentSender)
                ids.forEach { id -> @Suppress("DEPRECATION") ds.setValue(id, null) }
                if (Build.VERSION.SDK_INT >= 30) inline.lastOrNull()?.let { spec ->
                    inlineOf(ctx, spec, if (matches.isEmpty()) dev.sexywallet.Extras.APP_NAME else "More", null, pick)?.let { ds.setInlinePresentation(it) }
                }
                b.addDataset(ds.build())
            }
            saveInfo(screen)?.let { b.setSaveInfo(it) }
            return b.build()
        }

        /** One login as a dataset; the one-time code is worked out now so it's fresh. */
        @SuppressLint("NewApi")
        fun dataset(ctx: Context, screen: ParsedScreen, item: PwItem, spec: InlinePresentationSpec?, checked: Boolean = false): Dataset {
            val sub = item.username.ifBlank { item.hosts.firstOrNull().orEmpty() }
            if (item.reprompt && !checked) {
                // protected: nothing leaves the vault until the master password is given again
                val i = pending(ctx, pickIntent(ctx, PwProviderActivity.AUTOFILL_REPROMPT, screen).putExtra("item", item.id))
                val ds = Dataset.Builder(presentation(ctx, "🔒 " + item.title, sub)).setAuthentication(i.intentSender)
                screen.all.forEach { id -> @Suppress("DEPRECATION") ds.setValue(id, null) }
                if (spec != null && Build.VERSION.SDK_INT >= 30) inlineOf(ctx, spec, item.title, sub, i)?.let { ds.setInlinePresentation(it) }
                return ds.build()
            }
            val ds = Dataset.Builder(presentation(ctx, item.title, sub))
            @Suppress("DEPRECATION") run {
                screen.username.forEach { ds.setValue(it, AutofillValue.forText(item.username)) }
                screen.password.forEach { ds.setValue(it, AutofillValue.forText(item.password)) }
                if (screen.password.isEmpty()) screen.newPassword.forEach { ds.setValue(it, AutofillValue.forText(item.password)) }
                val code = Totp.parse(item.totp)?.code()
                if (code != null) screen.otp.forEach { ds.setValue(it, AutofillValue.forText(code)) }
            }
            if (spec != null && Build.VERSION.SDK_INT >= 30) {
                val attribution = pending(ctx, Intent(ctx, PwProviderActivity::class.java).setAction("noop"))
                inlineOf(ctx, spec, item.title, sub, attribution)?.let { ds.setInlinePresentation(it) }
            }
            return ds.build()
        }

        private fun saveInfo(screen: ParsedScreen): SaveInfo? {
            if (!PwSession.askToSave) return null
            val pw = screen.newPassword.ifEmpty { screen.password }
            if (pw.isEmpty()) return null
            val type = SaveInfo.SAVE_DATA_TYPE_PASSWORD or (if (screen.username.isNotEmpty()) SaveInfo.SAVE_DATA_TYPE_USERNAME else 0)
            return SaveInfo.Builder(type, pw.toTypedArray())
                .apply { if (screen.username.isNotEmpty()) setOptionalIds(screen.username.toTypedArray()) }
                .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
                .build()
        }

        private fun label(s: ParsedScreen) = s.webDomain ?: s.pkg

        private fun pickIntent(ctx: Context, action: String, s: ParsedScreen) = Intent(ctx, PwProviderActivity::class.java).setAction(action)
            .putExtra("domain", s.webDomain).putExtra("pkg", s.pkg)
            .putParcelableArrayListExtra("user", ArrayList<AutofillId>(s.username))
            .putParcelableArrayListExtra("pass", ArrayList<AutofillId>(s.password))
            .putParcelableArrayListExtra("newpass", ArrayList<AutofillId>(s.newPassword))
            .putParcelableArrayListExtra("otp", ArrayList<AutofillId>(s.otp))

        fun pending(ctx: Context, i: Intent): PendingIntent =
            PendingIntent.getActivity(ctx, codes.incrementAndGet(), i, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_CANCEL_CURRENT)

        fun presentation(ctx: Context, title: String, sub: String?) = RemoteViews(ctx.packageName, R.layout.pw_autofill_item).apply {
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.subtitle, sub.orEmpty())
        }

        @SuppressLint("RestrictedApi")
        private fun inlineOf(ctx: Context, spec: InlinePresentationSpec, title: String, sub: String?, attribution: PendingIntent): InlinePresentation? {
            if (Build.VERSION.SDK_INT < 30) return null
            if (!UiVersions.getVersions(spec.style).contains(UiVersions.INLINE_UI_VERSION_1)) return null
            val content = InlineSuggestionUi.newContentBuilder(attribution)
                .setTitle(title)
                .apply { if (!sub.isNullOrBlank()) setSubtitle(sub) }
                .setStartIcon(Icon.createWithResource(ctx, R.drawable.ic_pw_key))
                .build()
            val slice: Slice = content.slice
            return InlinePresentation(slice, spec, false)
        }

        /** Rebuilds [ParsedScreen] from the extras [pickIntent] wrote. */
        @Suppress("DEPRECATION")
        fun screenFrom(i: Intent) = ParsedScreen(
            pkg = i.getStringExtra("pkg").orEmpty(), webDomain = i.getStringExtra("domain"),
            username = i.getParcelableArrayListExtra<AutofillId>("user").orEmpty(),
            password = i.getParcelableArrayListExtra<AutofillId>("pass").orEmpty(),
            newPassword = i.getParcelableArrayListExtra<AutofillId>("newpass").orEmpty(),
            otp = i.getParcelableArrayListExtra<AutofillId>("otp").orEmpty(),
            values = emptyMap(),
        )
    }
}
