package com.sourendu.arthly.model.domain

/** Percentages are stored as whole basis points: 12.5% is 1250. */
object Percent {

    /** Accepts "12", "12.5" and "12.50"; anything else, or a value above 100, is null. */
    fun parseToBps(text: String): Int? {
        val trimmed = text.trim().removeSuffix("%").trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split('.')
        if (parts.size > 2) return null
        val whole = parts[0].ifEmpty { "0" }
        val fraction = parts.getOrNull(1).orEmpty()
        if (fraction.length > 2 || whole.length > 3) return null
        if (!whole.all(Char::isDigit) || !fraction.all(Char::isDigit)) return null
        val bps = whole.toInt() * 100 + fraction.padEnd(2, '0').toInt()
        return bps.takeIf { it <= BudgetEngine.TOTAL_BPS }
    }

    fun format(bps: Int): String {
        val whole = bps / 100
        val fraction = bps % 100
        return when {
            fraction == 0 -> "$whole"
            fraction % 10 == 0 -> "$whole.${fraction / 10}"
            else -> "$whole.${fraction.toString().padStart(2, '0')}"
        }
    }
}
