package com.sourendu.arthly.model.domain

import java.text.NumberFormat
import java.util.Locale

/**
 * Money utilities enforcing whole-paise integer storage (Long).
 * 1 Rupee = 100 paise.
 * Never use floating-point arithmetic for balances or allocations.
 */
object Money {
    const val PAISE_PER_RUPEE = 100L

    fun rupeesToPaise(rupees: Long): Long = rupees * PAISE_PER_RUPEE

    fun rupeesDoubleToPaise(rupees: Double): Long = Math.round(rupees * PAISE_PER_RUPEE)

    fun paiseToRupeesDouble(paise: Long): Double = paise.toDouble() / PAISE_PER_RUPEE

    fun format(paise: Long, showSign: Boolean = false): String {
        val isNegative = paise < 0
        val absPaise = kotlin.math.abs(paise)
        val rupees = absPaise / PAISE_PER_RUPEE
        val remainingPaise = absPaise % PAISE_PER_RUPEE

        val indianFormat = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
        indianFormat.maximumFractionDigits = if (remainingPaise == 0L) 0 else 2
        indianFormat.minimumFractionDigits = if (remainingPaise == 0L) 0 else 2

        val formattedAmount = try {
            val symbol = indianFormat.currency?.symbol ?: "₹"
            val numStr = NumberFormat.getNumberInstance(Locale("en", "IN")).apply {
                maximumFractionDigits = if (remainingPaise == 0L) 0 else 2
                minimumFractionDigits = if (remainingPaise == 0L) 0 else 2
            }.format(rupees + (remainingPaise.toDouble() / 100.0))
            "$symbol$numStr"
        } catch (_: Exception) {
            if (remainingPaise == 0L) "₹$rupees" else "₹$rupees.${remainingPaise.toString().padStart(2, '0')}"
        }

        return when {
            isNegative -> "-$formattedAmount"
            showSign && paise > 0 -> "+$formattedAmount"
            else -> formattedAmount
        }
    }

    fun parseInputToPaise(input: String): Long {
        val sanitized = input.replace("₹", "").replace(",", "").trim()
        if (sanitized.isBlank()) return 0L
        return try {
            if (sanitized.contains(".")) {
                val parts = sanitized.split(".")
                val rupees = parts[0].toLongOrNull() ?: 0L
                val paiseStr = parts.getOrNull(1)?.take(2)?.padEnd(2, '0') ?: "00"
                val paise = paiseStr.toLongOrNull() ?: 0L
                (rupees * 100L) + paise
            } else {
                (sanitized.toLongOrNull() ?: 0L) * 100L
            }
        } catch (_: Exception) {
            0L
        }
    }
}

fun Long.toFormattedRupees(showSign: Boolean = false): String = Money.format(this, showSign)
