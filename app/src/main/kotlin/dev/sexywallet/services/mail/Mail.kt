package dev.sexywallet.services.mail

import dev.sexywallet.services.DebugLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

/** What services use to read mail. Everything here is read-only. */
object Mail {

    /** Logs in and opens the inbox. Returns a one-line summary for the setup screen. */
    suspend fun test(account: MailAccount): String = withContext(Dispatchers.IO) {
        session(account) { imap ->
            val f = imap.examine()
            "Connected · ${"%,d".format(f.exists)} messages in the inbox" + if (imap.canIdle) " · push" else ""
        }
    }

    /**
     * Messages received since [sinceMillis] from any of [senders] (addresses or domains), newest first.
     * The server filters by sender, so only matching mail is fetched.
     */
    suspend fun search(account: MailAccount, sinceMillis: Long, senders: List<String>, limit: Int = 50, maxBytes: Int = 256 * 1024): List<MailMessage> =
        withContext(Dispatchers.IO) {
            session(account) { imap ->
                imap.examine()
                val from = senders.mapNotNull { s -> Imap.quote(s.removePrefix("@"))?.let { "FROM $it" } }
                // IMAP's OR takes two keys: OR a OR b c
                val anyFrom = from.reduceRightOrNull { k, acc -> "OR $k $acc" }
                val criteria = listOfNotNull("SINCE ${Imap.dateArg(sinceMillis)}", anyFrom?.let { "($it)" }).joinToString(" ")
                val uids = imap.uidSearch(criteria).sortedDescending().take(limit)
                imap.fetch(uids, maxBytes).map { Mime.parse(it.raw, it.uid, it.internalDate) }
                    .filter { (senders.isEmpty() || it.isFrom(senders)) && (it.date == 0L || it.date >= sinceMillis - DAY) }
                    .sortedByDescending { it.date }
            }
        }

    /** A card's mail for one purpose, e.g. its recent transactions. */
    suspend fun search(link: MailLink, purpose: MailPurpose, sinceMillis: Long, limit: Int = 50): List<MailMessage> {
        val account = link.mailbox ?: return emptyList()
        val senders = link.senders(purpose).ifEmpty { return emptyList() }
        return search(account, sinceMillis, senders, limit)
    }

    private inline fun <T> session(account: MailAccount, block: (Imap) -> T): T {
        val imap = Imap.open(account)
        try {
            return block(imap)
        } finally {
            imap.close()
        }
    }

    private const val DAY = 24 * 3600 * 1000L
}

/**
 * Watches mailboxes for a message that arrives after [ready], e.g. an OTP mail during a sign-in.
 * Each mailbox gets its own connection, opened as soon as the watch is made, so start one early (when a sign-in
 * begins) and the connection is warm by the time the mail is on its way. Servers with IDLE push new mail at once;
 * others are polled every [pollMs]. The first message [pick] accepts wins.
 *
 *     val watch = MailWatch(scope, accounts) { msg -> OtpParser.extract(msg.text) }
 *     watch.ready()          // new-mail baseline taken
 *     requestOtp()
 *     val (account, otp) = watch.result.await()
 */
class MailWatch<T : Any>(
    scope: CoroutineScope,
    private val accounts: List<MailAccount>,
    private val pollMs: Long = 3_000,
    private val pick: (MailMessage) -> T?,
) {
    class Hit<T>(val account: MailAccount, val value: T, val message: MailMessage)

    val result = CompletableDeferred<Hit<T>>()
    private val baselines = accounts.map { CompletableDeferred<Unit>() }
    private val job: Job = scope.launch(Dispatchers.IO) {
        accounts.forEachIndexed { i, acc -> launch { watch(acc, baselines[i]) } }
    }

    init {
        if (accounts.isEmpty()) job.cancel()
    }

    /** Waits until every mailbox has noted where new mail starts (or failed trying), at most [timeoutMs]. */
    suspend fun ready(timeoutMs: Long = 8_000) {
        withTimeoutOrNull(timeoutMs) { baselines.forEach { it.await() } }
    }

    fun cancel() = job.cancel()

    private companion object {
        // well under the 29 minutes servers allow, and short enough to notice a dead connection
        const val IDLE_MS = 4 * 60 * 1000
    }

    private suspend fun watch(account: MailAccount, baseline: CompletableDeferred<Unit>) {
        var next = -1L
        var failures = 0
        while (coroutineContext.isActive && !result.isCompleted) {
            try {
                val imap = Imap.open(account)
                val closer = coroutineContext.job.invokeOnCompletion { imap.abort() }
                try {
                    val f = imap.examine()
                    if (next < 0) next = f.uidNext.takeIf { it > 0 } ?: (imap.uidSearch("ALL").maxOrNull()?.plus(1) ?: 1)
                    baseline.complete(Unit)
                    failures = 0
                    while (coroutineContext.isActive && !result.isCompleted) {
                        if (imap.canIdle) {
                            if (!imap.idle(IDLE_MS)) continue
                        } else {
                            delay(pollMs)
                            imap.noop()
                        }
                        val fresh = imap.uidSearch("UID $next:*").filter { it >= next }.sorted()
                        if (fresh.isEmpty()) continue
                        next = fresh.last() + 1
                        for (m in imap.fetch(fresh).map { Mime.parse(it.raw, it.uid, it.internalDate) }) {
                            pick(m)?.let { result.complete(Hit(account, it, m)); return }
                        }
                    }
                } finally {
                    closer.dispose()
                    imap.close()
                }
            } catch (t: Throwable) {
                if (!coroutineContext.isActive) return
                baseline.complete(Unit)
                DebugLog.line("mail watch ${account.host}: ${t.message}")
                if (++failures >= 5) return
                delay(pollMs * failures)
            }
        }
    }
}
