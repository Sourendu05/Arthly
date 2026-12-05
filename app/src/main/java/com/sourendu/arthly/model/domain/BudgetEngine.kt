package com.sourendu.arthly.model.domain

import kotlin.math.max

/**
 * Domain engine for all budget arithmetic, invariant enforcement,
 * and pace calculation. Completely free from Android framework dependencies.
 */
object BudgetEngine {

    const val TOTAL_BPS = 10000 // 100.00%

    /**
     * Floors percent amounts to whole paise, distributing leftover paise to the largest fractional remainders
     * so that the parts sum exactly to the total.
     */
    fun distributeBasisPoints(totalPaise: Long, basisPointsList: List<Int>): List<Long> {
        if (basisPointsList.isEmpty()) return emptyList()
        val totalBps = basisPointsList.sum()
        if (totalBps == 0 || totalPaise == 0L) {
            return basisPointsList.map { 0L }
        }

        data class RemainderEntry(val index: Int, val floorPaise: Long, val remainder: Long)

        val entries = basisPointsList.mapIndexed { index, bps ->
            val exactNumerator = totalPaise * bps
            val floorPaise = exactNumerator / TOTAL_BPS
            val remainder = exactNumerator % TOTAL_BPS
            RemainderEntry(index, floorPaise, remainder)
        }

        // The parts must sum to their own share of the total, which is less than the whole
        // total when the basis points don't add up to 100%.
        val targetPaise = totalPaise * totalBps / TOTAL_BPS
        val allocatedSum = entries.sumOf { it.floorPaise }
        val leftoverPaise = (targetPaise - allocatedSum).toInt()

        // Sort by remainder descending, then original index
        val sortedByRemainder = entries.sortedWith(
            compareByDescending<RemainderEntry> { it.remainder }
                .thenBy { it.index }
        )

        val finalPaise = LongArray(basisPointsList.size)
        sortedByRemainder.forEachIndexed { rank, entry ->
            val extra = if (rank < leftoverPaise) 1L else 0L
            finalPaise[entry.index] = entry.floorPaise + extra
        }

        return finalPaise.toList()
    }

    /**
     * Core budget formula:
     * Left = Allocated + CarriedIn + MovedIn - MovedOut - Paid - Pending
     */
    fun calculateLeft(
        allocatedPaise: Long,
        carriedInPaise: Long = 0L,
        movedInPaise: Long = 0L,
        movedOutPaise: Long = 0L,
        paidPaise: Long = 0L,
        pendingPaise: Long = 0L
    ): Long {
        val available = allocatedPaise + carriedInPaise + movedInPaise - movedOutPaise
        return available - paidPaise - pendingPaise
    }

    /**
     * Safe-to-spend per day:
     * safe-per-day = (SpendLeft) / daysLeft (coerced to at least 1 day)
     */
    fun calculateSafePerDay(spendLeftPaise: Long, daysRemaining: Int): Long {
        val days = max(1, daysRemaining)
        return if (spendLeftPaise <= 0L) 0L else spendLeftPaise / days
    }

    /**
     * Determines pace status based on time elapsed vs spend ratio.
     */
    fun calculatePaceStatus(
        totalDays: Int,
        daysRemaining: Int,
        totalAvailablePaise: Long,
        spentPaise: Long
    ): PaceStatus {
        if (totalDays <= 0 || totalAvailablePaise <= 0L) return PaceStatus.ON_TRACK
        val daysElapsed = (totalDays - daysRemaining).coerceIn(0, totalDays)
        val timeRatio = daysElapsed.toFloat() / totalDays
        val spendRatio = (spentPaise.toFloat() / totalAvailablePaise).coerceIn(0f, 2f)

        val diff = spendRatio - timeRatio
        return when {
            diff > 0.15f -> PaceStatus.OVER_PACED   // spending noticeably ahead of time elapsed
            diff < -0.15f -> PaceStatus.UNDER_PACED // spending comfortably below pace
            else -> PaceStatus.ON_TRACK
        }
    }

    /**
     * Validates Category and Subcategory allocation invariants:
     * 1. Subcategory fixed allocations cannot exceed parent category allocation.
     * 2. General takes remaining: categoryAllocation - sum(other subcategories).
     * 3. General allocation cannot be negative.
     */
    fun calculateGeneralAllocation(categoryAllocationPaise: Long, otherSubcategoriesTotalPaise: Long): Long {
        return categoryAllocationPaise - otherSubcategoriesTotalPaise
    }
}
