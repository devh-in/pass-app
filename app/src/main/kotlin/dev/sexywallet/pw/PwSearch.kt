package dev.sexywallet.pw

import java.text.Normalizer

/** Where a hit landed, so the list can highlight it. */
data class Hit(val item: PwItem, val score: Int, val titleSpans: List<IntRange>, val subSpans: List<IntRange>)

/**
 * Search over everything you'd remember an entry by: title, username, sites, notes, custom (not hidden) fields,
 * passkey user names, folder. Every query word must match somewhere; ranking prefers whole-title prefixes, then
 * word starts, then substrings, then loose in-order letters ("gthb" finds GitHub), then the less visible fields.
 * Recently and often used entries win ties.
 */
object PwSearch {
    private val MARKS = Regex("\\p{Mn}+")
    private val SPACES = Regex("\\s+")
    private fun norm(s: String): String {
        val l = s.lowercase()
        return if (l.all { it.code < 128 }) l else Normalizer.normalize(l, Normalizer.Form.NFD).replace(MARKS, "")
    }

    /** An item's searchable text, normalised once per item and reused for every keystroke. */
    private class Doc(val title: String, val sub: String, val others: List<String>)
    // by identity: hashing a whole item each keystroke would cost what the cache saves. Edits make new items, so the odd stale one is fine.
    private val docs = java.util.IdentityHashMap<PwItem, Doc>()
    private fun doc(it: PwItem): Doc = synchronized(docs) { docs[it] } ?: makeDoc(it).also { d -> synchronized(docs) { if (docs.size > 20_000) docs.clear(); docs[it] = d } }
    private fun makeDoc(it: PwItem) = run {
        Doc(norm(it.title), norm(it.subtitle), buildList {
            add(norm(it.username)); it.uris.forEach { u -> add(norm(u)) }; add(norm(it.folder))
            add(norm(it.notes)); it.fields.filter { f -> !f.hidden }.forEach { f -> add(norm(f.name)); add(norm(f.value)) }
            it.passkeys.forEach { p -> add(norm(p.userName)); add(norm(p.rpId)) }
            it.card["brand"]?.let { b -> add(norm(b)) }; it.card["holder"]?.let { b -> add(norm(b)) }
            it.wallet?.let { w -> WalletBridge.searchable(w).forEach { v -> add(norm(v)) } }
        }.filter { s -> s.isNotEmpty() })
    }

    fun search(items: List<PwItem>, query: String): List<Hit> {
        val words = norm(query).split(SPACES).filter { it.isNotEmpty() }
        if (words.isEmpty()) return items.map { Hit(it, 0, emptyList(), emptyList()) }
        val out = ArrayList<Hit>()
        for (it in items) {
            val d = doc(it)
            val title = d.title
            val sub = d.sub
            val others = d.others
            var total = 0
            val tSpans = ArrayList<IntRange>(); val sSpans = ArrayList<IntRange>()
            var ok = true
            for (w in words) {
                val s = score(title, w, tSpans) * 3
                val s2 = if (s == 0) score(sub, w, sSpans) * 2 else 0
                val s3 = if (s == 0 && s2 == 0) others.maxOfOrNull { o -> score(o, w, null, fuzzy = false) } ?: 0 else 0
                val best = maxOf(s, s2, s3)
                if (best == 0) { ok = false; break }
                total += best
            }
            if (!ok) continue
            if (it.favorite) total += 5
            if (it.lastUsed > 0) total += 3
            out += Hit(it, total, tSpans, sSpans)
        }
        return out.sortedWith(compareByDescending<Hit> { it.score }.thenByDescending { it.item.lastUsed }.thenBy { it.item.title.lowercase() })
    }

    /** 0 = no match. Collects matched character ranges into [spans] when given. */
    private fun score(hay: String, w: String, spans: MutableList<IntRange>?, fuzzy: Boolean = true): Int {
        if (hay.isEmpty()) return 0
        if (hay.startsWith(w)) { spans?.add(0 until w.length); return 100 }
        var i = hay.indexOf(w)
        while (i > 0) {
            if (!hay[i - 1].isLetterOrDigit()) { spans?.add(i until i + w.length); return 70 }
            i = hay.indexOf(w, i + 1)
        }
        i = hay.indexOf(w)
        if (i >= 0) { spans?.add(i until i + w.length); return 45 }
        if (!fuzzy || w.length < 2) return 0
        // letters in order, each run counted; tight runs score higher
        var h = 0; val hits = ArrayList<Int>()
        for (c in w) {
            while (h < hay.length && hay[h] != c) h++
            if (h == hay.length) return 0
            hits += h; h++
        }
        val spread = hits.last() - hits.first() + 1
        if (spread > w.length * 3) return 0
        spans?.addAll(hits.map { it..it })
        return 20 + (10 * w.length / spread)
    }

    /**
     * Logins for a site or app, honouring each URI's match rule (Bitwarden's URI match detection): exact URL, then
     * same host, then same registrable domain; for apps, the package name. Rules set to Never are skipped.
     */
    fun forTarget(items: List<PwItem>, domain: String?, pkg: String?): List<PwItem> {
        val d = domain?.let { hostOf(it) }
        val url = domain?.trim()?.let { if ("://" in it) it else "https://$it" }?.lowercase()
        val def = runCatching { PwSession.defaultMatch }.getOrDefault(UriMatch.DOMAIN)
        return items.filter { it.kind == PwKind.LOGIN && !it.trashed }.mapNotNull { item ->
            var best = 0
            for (u in item.uris) {
                val rule = item.uriMatch[u]?.takeIf { it != UriMatch.DEFAULT } ?: def
                val s = if (u.startsWith("androidapp://")) {
                    if (pkg != null && d == null && hostOf(u) == pkg) 3 else 0
                } else if (d != null) uriScore(u, rule, d, url!!) else 0
                if (s < 0) { best = -1; break }   // a Never rule on a matching host hides the login there
                best = maxOf(best, s)
            }
            if (best == 0 && pkg != null && d == null && item.hosts.any { h -> pkgMatches(pkg, h) }) best = 1
            if (best > 0) item to best else null
        }.sortedWith(compareByDescending<Pair<PwItem, Int>> { it.second }.thenByDescending { it.first.lastUsed }).map { it.first }
    }

    /** 3 exact, 2 host, 1 domain, 0 no match, -1 matched a Never rule. */
    private fun uriScore(uri: String, rule: UriMatch, d: String, url: String): Int {
        val h = hostOf(uri) ?: return 0
        val full = (if ("://" in uri) uri else "https://$uri").lowercase().trimEnd('/')
        return when (rule) {
            UriMatch.NEVER -> if (h == d || baseDomain(h) == baseDomain(d)) -1 else 0
            UriMatch.EXACT -> if (full == url.trimEnd('/')) 3 else 0
            UriMatch.STARTS_WITH -> if (url.startsWith(full) || url.trimEnd('/') == full) 3 else 0
            UriMatch.REGEX -> if (runCatching { Regex(uri, RegexOption.IGNORE_CASE).containsMatchIn(url) }.getOrDefault(false)) 3 else 0
            UriMatch.HOST -> if (h == d) 2 else 0
            UriMatch.DOMAIN, UriMatch.DEFAULT -> when { h == d -> 2; baseDomain(h) == baseDomain(d) -> 1; else -> 0 }
        }
    }

    /** "com.github.android" ↔ "github.com": an app's package read backwards contains the site's name. */
    private fun pkgMatches(pkg: String, host: String): Boolean {
        val name = baseDomain(host).substringBefore('.')
        if (name.length < 3) return false
        return pkg.split('.').any { it == name }
    }
}
