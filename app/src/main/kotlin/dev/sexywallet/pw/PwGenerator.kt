package dev.sexywallet.pw

import java.security.SecureRandom

@kotlinx.serialization.Serializable
data class GenOptions(
    val length: Int = 20,
    val upper: Boolean = true,
    val lower: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val avoidAmbiguous: Boolean = true,
    val minDigits: Int = 1,
    val minSymbols: Int = 1,
    val passphrase: Boolean = false,
    val words: Int = 5,
    val separator: String = "-",
    val capitalize: Boolean = true,
    val withNumber: Boolean = true,
)

/** What kind of username to make. */
enum class UserKind(val label: String) { WORD("Random word"), PLUS("Plus-addressed email"), CATCHALL("Catch-all email"), RANDOM("Random characters") }

object PwGenerator {
    private val rng = SecureRandom()

    fun generate(o: GenOptions): String = if (o.passphrase) phrase(o) else chars(o)

    private fun chars(o: GenOptions): String {
        val amb = "Il1O0o"
        fun set(s: String) = if (o.avoidAmbiguous) s.filter { it !in amb } else s
        val lower = set("abcdefghijklmnopqrstuvwxyz"); val upper = set("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        val digits = set("23456789".let { if (o.avoidAmbiguous) it else "0123456789" }); val symbols = "!@#$%^&*-_=+?"
        // every required character first, then the rest from the whole pool, then shuffled
        val need = buildList {
            if (o.lower) add(lower)
            if (o.upper) add(upper)
            if (o.digits) repeat(o.minDigits.coerceAtLeast(1)) { add(digits) }
            if (o.symbols) repeat(o.minSymbols.coerceAtLeast(1)) { add(symbols) }
        }
        val pool = buildString { if (o.lower) append(lower); if (o.upper) append(upper); if (o.digits) append(digits); if (o.symbols) append(symbols) }
            .ifEmpty { lower }
        val len = o.length.coerceAtLeast(need.size).coerceAtLeast(4)
        val out = (need.map { it[rng.nextInt(it.length)] } + List(len - need.size) { pool[rng.nextInt(pool.length)] }).toMutableList()
        out.shuffle(rng)
        return String(out.toCharArray())
    }

    private fun phrase(o: GenOptions): String {
        val words = MutableList(o.words.coerceIn(3, 20)) { WORDS[rng.nextInt(WORDS.size)].let { w -> if (o.capitalize) w.replaceFirstChar { c -> c.uppercase() } else w } }
        // the number goes on the end of one random word, as Bitwarden does
        if (o.withNumber) { val i = rng.nextInt(words.size); words[i] = words[i] + rng.nextInt(10) }
        return words.joinToString(o.separator)
    }

    /** A username: a word or two with a number, an alias of [email] ("you+abcd@x.com"), or anything@[domain]. */
    fun username(kind: UserKind, email: String = "", domain: String = "", capitalize: Boolean = false, number: Boolean = true): String {
        fun rnd(n: Int) = (1..n).map { "abcdefghijkmnpqrstuvwxyz23456789"[rng.nextInt(32)] }.joinToString("")
        return when (kind) {
            UserKind.WORD -> WORDS[rng.nextInt(WORDS.size)].let { if (capitalize) it.replaceFirstChar { c -> c.uppercase() } else it } + (if (number) rng.nextInt(10000).toString().padStart(4, '0') else "")
            UserKind.PLUS -> email.trim().let { e -> if ('@' !in e) "" else e.substringBefore('@').substringBefore('+') + "+" + rnd(8) + "@" + e.substringAfter('@') }
            UserKind.CATCHALL -> domain.trim().removePrefix("@").let { d -> if (d.isBlank()) "" else rnd(8) + "@" + d }
            UserKind.RANDOM -> rnd(12)
        }
    }

    /** Rough entropy in bits, for the strength meter. */
    fun entropy(p: String): Double {
        if (p.isEmpty()) return 0.0
        var pool = 0
        if (p.any { it.isLowerCase() }) pool += 26
        if (p.any { it.isUpperCase() }) pool += 26
        if (p.any { it.isDigit() }) pool += 10
        if (p.any { !it.isLetterOrDigit() }) pool += 20
        val uniq = p.toSet().size.toDouble() / p.length
        return p.length * kotlin.math.ln(pool.toDouble().coerceAtLeast(2.0)) / kotlin.math.ln(2.0) * (0.5 + uniq / 2)
    }

    private val COMMON = setOf("password", "123456", "12345678", "qwerty", "abc123", "111111", "123123", "letmein", "welcome", "admin", "iloveyou",
        "monkey", "dragon", "football", "passw0rd", "password1", "1234567890", "000000", "sunshine", "princess", "india123")

    /** 0..4 */
    fun strength(p: String): Int = if (p.lowercase() in COMMON || p.length < 6) 0 else when (entropy(p)) {
        in 0.0..28.0 -> 0
        in 28.0..45.0 -> 1
        in 45.0..64.0 -> 2
        in 64.0..90.0 -> 3
        else -> 4
    }

    private val WORDS = ("acid acorn actor adapt adobe agent alarm album alert alien alloy amber angle ankle apple apron arena argue " +
        "armor arrow aspen atlas attic audio aunt award bacon badge bagel baker bamboo banjo barge baron basil batch beach beard " +
        "bench berry bison blade blaze blend bliss bloom board bonus boost brass brave bread brick bride brook brush bucket buddy " +
        "bugle cabin cable cacao camel canal candy canoe cargo carol cedar chalk charm chess chief chili choir cider cinema civic " +
        "clamp cliff cloak clock cloud coach cobra cocoa comet coral couch crane crisp crown crumb cubic curry cycle daisy dance " +
        "delta denim depot diary disco dodge dough draft drama dream drift drum dune eagle easel ebony echo elbow elder ember " +
        "emoji envoy epoch equip fable fairy falcon fancy feast fern ferry fiber field flame flash fleet flint flora flute focus " +
        "forge frost fudge fungi gala gecko genie ghost giant ginger glade glide globe glove gnome grape gravy guava guild habit " +
        "harbor hazel hedge heron hippo honey hotel husky icon igloo inbox index ivory jazz jelly jewel jolly judge juice jumbo " +
        "kayak kebab kettle kiosk koala label lager lemon lilac linen llama lobby lotus lunar lyric magic mango maple marsh medal " +
        "melon metro mint mocha molar motel mural nacho navel nectar ninja noble novel nylon oasis ocean olive omega onion opera " +
        "orbit otter oxide paddle panda parka pasta pearl pecan penny pepper piano pilot pixel pizza plaza plume polar poppy " +
        "prism pulse quail quartz quest quill radar radio raven relic rhino ridge rival robin rocket rumba sable salsa satin " +
        "sauna scout shark shelf siren sitar skate slate sloth solar sonic spice squid stamp storm sugar sushi swamp syrup tango " +
        "tapir tempo thorn tiger toast topaz torch tulip tundra turbo twist ultra umbra unity vapor velvet venom vigor viola " +
        "vivid vocal waffle walnut whale wheat widow willow wizard yacht yodel yogurt zebra zesty zinc zippy").split(' ')
}
