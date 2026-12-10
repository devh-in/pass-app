package dev.sexywallet.ai

/**
 * What a service's captcha looks like, so the model knows exactly what it's reading: how many characters, which
 * alphabet, and how to tell the look-alikes apart. Each service gets its own.
 */
data class CaptchaRules(
    val length: Int,
    val case: Case,
    val digits: Boolean = true,
    /** Characters this service never uses, if known: the model then never answers with them. */
    val never: String = "",
    val notes: String = "",
    /** Reject an answer of the wrong length instead of passing it on. */
    val strict: Boolean = true,
) {
    enum class Case { UPPER, LOWER, ANY }

    fun normalise(s: String): String {
        val c = when (case) { Case.UPPER -> s.uppercase(); Case.LOWER -> s.lowercase(); Case.ANY -> s }
        return c.filter { it !in never }
    }

    fun prompt(): String = buildString {
        append("Read the text in this captcha image. ")
        append("It has exactly $length characters")
        append(when (case) {
            Case.UPPER -> ", all CAPITAL letters A-Z"
            Case.LOWER -> ", all small letters a-z"
            Case.ANY -> ", letters A-Z or a-z"
        })
        if (digits) append(" and digits 0-9")
        append(". Read left to right. Ignore the noise, dots, and lines drawn across it.\n")
        if (never.isNotEmpty()) append("These never appear: ${never.toList().joinToString(" ")}.\n")
        append("Tell look-alikes apart carefully:\n")
        if (case != Case.LOWER) {
            append("- S is curved at both ends; 5 has a flat top bar and a sharp corner on its left.\n")
            append("- O is a wide round circle; 0 is narrower and taller, an upright oval.\n")
            append("- I is a plain straight bar (maybe with equal bars top and bottom); 1 has a slanted flag at the top and often a foot.\n")
            append("- B has a straight left side; 8 is two round loops with no straight side.\n")
            append("- Z has straight strokes and sharp corners; 2 has a curved top.\n")
            append("- G has an opening and a short bar on the right; 6 is closed at the bottom with a loop.\n")
            append("- D has a straight left side; 0 and O don't.\n")
        } else {
            append("- l (small L) is a plain tall bar; 1 has a flag at the top; i has a dot.\n")
            append("- o is a short round letter; 0 is a tall oval as high as the other digits.\n")
            append("- s is small and curved; 5 is tall with a flat top bar.\n")
            append("- g and q: g's tail curls left, q's tail goes straight down. 9 is as tall as other digits.\n")
            append("- b and 6: b has a tall straight stem.\n")
        }
        if (notes.isNotEmpty()) append(notes).append('\n')
        append("Reply with only the $length characters, nothing else.")
    }

    companion object {
        /** SBI YONO: five capitals and digits. */
        val SBI = CaptchaRules(length = 5, case = Case.UPPER)
        /** UIDAI: five, read case-insensitively. */
        val AADHAAR = CaptchaRules(length = 5, case = Case.LOWER, strict = false)
    }
}
