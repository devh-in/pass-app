package dev.sexywallet.pw

import dev.sexywallet.data.CardNetwork
import dev.sexywallet.data.ItemType
import dev.sexywallet.data.Specs
import dev.sexywallet.data.WalletItem

/** Wallet entries (cards, UPI, banks, IDs) inside the one encrypted vault. */
object WalletBridge {
    fun kindOf(t: ItemType) = when (t) { ItemType.CARD -> PwKind.CARD; ItemType.UPI -> PwKind.UPI; ItemType.BANK -> PwKind.BANK; ItemType.ID -> PwKind.ID }

    /** [w] as a vault entry, keeping what only the vault knows (favourite, folder, re-prompt…) from [old]. */
    fun toPw(w: WalletItem, old: PwItem?): PwItem {
        val base = old ?: PwItem(id = w.id, created = w.createdAt)
        val same = old?.wallet == w && old.title == w.title
        return base.copy(
            kind = kindOf(w.type), title = w.title, wallet = w, notes = w["note"],
            updated = if (same) base.updated else System.currentTimeMillis(), deletedAt = old?.deletedAt ?: 0,
        )
    }

    /** A card typed into the password manager (or imported) becomes a wallet card, so every card sits on the stack. */
    fun legacyCard(p: PwItem): PwItem {
        val c = p.card
        val exp = listOfNotNull(c["expMonth"]?.takeIf { it.isNotBlank() }?.padStart(2, '0'), c["expYear"]?.takeIf { it.isNotBlank() }?.takeLast(2)).joinToString("/")
        val w = WalletItem(
            id = p.id, type = ItemType.CARD, title = p.title.ifBlank { c["brand"].orEmpty().ifBlank { "Card" } }, createdAt = p.created,
            fields = mapOf("number" to c["number"].orEmpty(), "holder" to c["holder"].orEmpty().uppercase(), "expiry" to exp,
                "cvv" to c["code"].orEmpty(), "bank" to c["brand"].orEmpty(), "note" to p.notes).filterValues { it.isNotBlank() },
        )
        return p.copy(kind = PwKind.CARD, wallet = w, card = emptyMap())
    }

    /** The plain shape exports understand: wallet cards as Bitwarden cards, the rest as notes with fields. */
    fun forExport(p: PwItem): PwItem {
        val w = p.wallet ?: return p
        return when (w.type) {
            ItemType.CARD -> p.copy(card = mapOf(
                "holder" to w["holder"], "number" to w["number"].filter { it.isDigit() }, "code" to w["cvv"],
                "expMonth" to w["expiry"].substringBefore('/'), "expYear" to w["expiry"].substringAfter('/', "").let { if (it.length == 2) "20$it" else it },
                "brand" to CardNetwork.detect(w["number"]).ifBlank { w["bank"] },
            ).filterValues { it.isNotBlank() }, fields = extra(w, setOf("holder", "number", "cvv", "expiry", "note")) + p.fields)
            else -> p.copy(fields = extra(w, setOf("note")) + p.fields)
        }
    }

    private fun extra(w: WalletItem, skip: Set<String>): List<PwField> {
        val specs = Specs.of(w.type).associateBy { it.key }
        return w.fields.filter { (k, v) -> k !in skip && v.isNotBlank() && (specs.containsKey(k) || !k.startsWith("_")) }
            .map { (k, v) -> PwField(specs[k]?.label ?: k, v, hidden = specs[k]?.sensitive == true) }
    }

    /** Words search can match in a wallet entry: everything not marked sensitive. */
    fun searchable(w: WalletItem): List<String> {
        val sens = Specs.of(w.type).filter { it.sensitive }.map { it.key }.toSet()
        return w.fields.filter { (k, v) -> k !in sens && v.length < 200 }.values.toList()
    }
}
