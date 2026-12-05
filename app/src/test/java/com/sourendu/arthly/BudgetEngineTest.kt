package com.sourendu.arthly

import com.sourendu.arthly.model.domain.BudgetEngine
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.PaceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetEngineTest {

    @Test
    fun starterSplit_exactDistribution_sumsToSalary() {
        // Reference user: ₹54,000 = 5,400,000 paise
        val salaryPaise = 5400000L
        val splits = CategoryKey.entries.map { it.defaultSplitBps } // 4500, 1500, 500, 1500, 2000

        val distributed = BudgetEngine.distributeBasisPoints(salaryPaise, splits)

        // Sum must equal salary
        assertEquals(salaryPaise, distributed.sum())

        // Essentials: 45% of 54,000 = ₹24,300 = 2,430,000 paise
        assertEquals(2430000L, distributed[0])
        // Lifestyle: 15% of 54,000 = ₹8,100 = 810,000 paise
        assertEquals(810000L, distributed[1])
        // Commitments: 5% of 54,000 = ₹2,700 = 270,000 paise
        assertEquals(270000L, distributed[2])
        // Safety Net: 15% of 54,000 = ₹8,100 = 810,000 paise
        assertEquals(810000L, distributed[3])
        // Wealth Building: 20% of 54,000 = ₹10,800 = 1,080,000 paise
        assertEquals(1080000L, distributed[4])
    }

    @Test
    fun oddAmountDistribution_noPaiseLost() {
        // ₹53,333.33 = 5,333,333 paise
        val salaryPaise = 5333333L
        val splits = listOf(3333, 3333, 3334)

        val distributed = BudgetEngine.distributeBasisPoints(salaryPaise, splits)
        assertEquals(salaryPaise, distributed.sum())
    }

    @Test
    fun partialSplit_neverHandsOutMoreThanItsShare() {
        // 3 x 33.33% of 10 paise is 9.999, so 9 paise: the tenth stays unallocated.
        val distributed = BudgetEngine.distributeBasisPoints(10L, listOf(3333, 3333, 3333))
        assertEquals(9L, distributed.sum())

        val half = BudgetEngine.distributeBasisPoints(5333333L, listOf(2500, 2500))
        assertEquals(2666666L, half.sum())
    }

    @Test
    fun coreBudgetFormula_calculatesLeftAccurately() {
        // Left = Allocated + CarriedIn + MovedIn - MovedOut - Paid - Pending
        val left = BudgetEngine.calculateLeft(
            allocatedPaise = 180000L, // ₹1,800
            carriedInPaise = 20000L,  // +₹200
            movedInPaise = 10000L,    // +₹100
            movedOutPaise = 0L,
            paidPaise = 65000L,       // -₹650
            pendingPaise = 79900L     // -₹799
        )
        // 180,000 + 20,000 + 10,000 - 65,000 - 79,900 = 65,100 paise = ₹651
        assertEquals(65100L, left)
    }

    @Test
    fun overspending_returnsNegativeLeft() {
        val left = BudgetEngine.calculateLeft(
            allocatedPaise = 100000L,
            paidPaise = 120000L
        )
        assertEquals(-20000L, left)
        assertTrue(left < 0)
    }

    @Test
    fun safePerDay_calculatesCorrectly() {
        val safe = BudgetEngine.calculateSafePerDay(
            spendLeftPaise = 300000L, // ₹3,000 left
            daysRemaining = 10
        )
        assertEquals(30000L, safe) // ₹300 per day
    }

    @Test
    fun paceStatus_detectsOnTrackAndOverPaced() {
        // Total days: 30, remaining: 15 (halfway). Available: ₹10,000, Spent: ₹5,000 (halfway)
        val onTrack = BudgetEngine.calculatePaceStatus(
            totalDays = 30,
            daysRemaining = 15,
            totalAvailablePaise = 1000000L,
            spentPaise = 500000L
        )
        assertEquals(PaceStatus.ON_TRACK, onTrack)

        // Halfway in time (day 15 of 30), but 90% spent (₹9,000 out of ₹10,000)
        val overPaced = BudgetEngine.calculatePaceStatus(
            totalDays = 30,
            daysRemaining = 15,
            totalAvailablePaise = 1000000L,
            spentPaise = 900000L
        )
        assertEquals(PaceStatus.OVER_PACED, overPaced)
    }

    @Test
    fun money_formattingAndParsing() {
        val paise = 5400000L
        val formatted = Money.format(paise)
        assertTrue(formatted.contains("54,000"))

        val parsed = Money.parseInputToPaise("54000")
        assertEquals(5400000L, parsed)

        val parsedWithDecimals = Money.parseInputToPaise("1250.50")
        assertEquals(125050L, parsedWithDecimals)
    }
}
