package com.sourendu.arthly.model.domain

/**
 * Money utilities enforcing whole-paise integer storage (Long).
 * 1 Rupee = 100 paise.
 * Never use floating-point arithmetic for balances or allocations.
 */
object Money {
    const val PAISE_PER_RUPEE = 100L

    fun rupeesToPaise(rupees: Long): Long = rupees * PAISE_PER_RUPEE

    /**
     * "₹1,23,456.50": Indian grouping, paise only when there are any. Plain integer string work,
     * so it is exact, cheap enough to call while drawing, and safe on any thread.
     */
    fun format(paise: Long, showSign: Boolean = false): String {
        val digits = paise.toString().removePrefix("-").padStart(3, '0')
        val rupees = digits.dropLast(2)
        val remainder = digits.takeLast(2)
        val sign = when {
            paise < 0 -> "-"
            showSign && paise > 0 -> "+"
            else -> ""
        }
        val fraction = if (remainder == "00") "" else ".$remainder"
        return "$sign₹${groupIndian(rupees)}$fraction"
    }

    /** The last three digits form one group, every two digits before them another. */
    private fun groupIndian(digits: String): String {
        if (digits.length <= 3) return digits
        val head = digits.dropLast(3)
        val grouped = StringBuilder()
        val firstGroup = if (head.length % 2 == 0) 2 else 1
        grouped.append(head, 0, firstGroup)
        for (start in firstGroup until head.length step 2) {
            grouped.append(',').append(head, start, start + 2)
        }
        return grouped.append(',').append(digits.takeLast(3)).toString()
    }

    fun parseInputToPaise(input: String): Long {
        val sanitized = input.replace("₹", "").replace(",", "").trim()
        if (sanitized.isBlank()) return 0L
        return if (sanitized.contains(".")) {
            val parts = sanitized.split(".")
            val rupees = parts[0].toLongOrNull() ?: 0L
            val paise = parts.getOrNull(1)?.take(2)?.padEnd(2, '0')?.toLongOrNull() ?: 0L
            rupees * PAISE_PER_RUPEE + paise
        } else {
            (sanitized.toLongOrNull() ?: 0L) * PAISE_PER_RUPEE
        }
    }
}

fun Long.toFormattedRupees(showSign: Boolean = false): String = Money.format(this, showSign)
