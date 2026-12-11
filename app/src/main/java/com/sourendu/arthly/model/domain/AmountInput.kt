package com.sourendu.arthly.model.domain

/** The one rule for typing an amount of rupees: digits, at most one dot and two decimals. */
object AmountInput {
    private const val MAX_RUPEE_DIGITS = 9

    /** The largest amount a single entry may hold. */
    const val MAX_PAISE = 99_999_999_999L

    private val partial = Regex("""\d{0,$MAX_RUPEE_DIGITS}(\.\d{0,2})?""")

    /** The new field text after an edit: [proposed] if it is still a valid amount, else [current]. */
    fun accept(current: String, proposed: String): String {
        if (!partial.matches(proposed)) return current
        // "007" reads as a mistake, while "0." and "0.5" are on the way to an amount.
        return if (proposed.length > 1 && proposed[0] == '0' && proposed[1] != '.') proposed.drop(1) else proposed
    }

    /** Paise for the typed text; 0 when it is empty or not an amount. */
    fun toPaise(text: String): Long =
        if (partial.matches(text) && text.any(Char::isDigit)) Money.parseInputToPaise(text) else 0L

    /** Field text for an existing amount, without symbol or grouping. */
    fun fromPaise(paise: Long): String {
        if (paise <= 0) return ""
        val rupees = paise / Money.PAISE_PER_RUPEE
        val rest = paise % Money.PAISE_PER_RUPEE
        return if (rest == 0L) rupees.toString() else "$rupees.${rest.toString().padStart(2, '0')}"
    }

    /** Adds whole rupees to what is typed, keeping the old text if the sum is too large. */
    fun add(current: String, rupees: Long): String =
        accept(current, fromPaise(toPaise(current) + Money.rupeesToPaise(rupees)))
}
