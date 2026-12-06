package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.AllocationMode.FIXED
import com.sourendu.arthly.model.domain.AllocationMode.PERCENT
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.Percent
import com.sourendu.arthly.model.domain.PlanAllocator
import com.sourendu.arthly.model.domain.PlanInput
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class PlanAllocatorTest {

    @Test
    fun percentLines_sumToTheirShare() {
        val result = PlanAllocator.resolve(
            5_400_000L,
            listOf(4500, 1500, 500, 1500, 2000).map { PlanInput(PERCENT, it.toLong()) }
        )
        assertThat(result.allocatedPaise).containsExactly(2_430_000L, 810_000L, 270_000L, 810_000L, 1_080_000L).inOrder()
        assertThat(result.unallocatedPaise).isEqualTo(0L)
        assertThat(result.overAllocatedPaise).isEqualTo(0L)
    }

    @Test
    fun fixedLines_areTakenAsTheyAre_andPercentLinesShareTheRest() {
        val result = PlanAllocator.resolve(
            1_000_000L,
            listOf(PlanInput(FIXED, 300_000L), PlanInput(PERCENT, 3000), PlanInput(PERCENT, 2000))
        )
        // Percent lines are shares of the whole credit, not of what fixed lines leave behind.
        assertThat(result.allocatedPaise).containsExactly(300_000L, 300_000L, 200_000L).inOrder()
        assertThat(result.unallocatedPaise).isEqualTo(200_000L)
    }

    @Test
    fun decimalPercentages_roundWithoutLosingPaise() {
        val result = PlanAllocator.resolve(
            5_333_333L,
            listOf(PlanInput(PERCENT, 3333), PlanInput(PERCENT, 3333), PlanInput(PERCENT, 3334))
        )
        assertThat(result.allocatedPaise.sum()).isEqualTo(5_333_333L)
    }

    @Test
    fun overAllocation_isReported() {
        val fixed = PlanAllocator.resolve(100_000L, listOf(PlanInput(FIXED, 150_000L)))
        assertThat(fixed.overAllocatedPaise).isEqualTo(50_000L)
        assertThat(fixed.unallocatedPaise).isEqualTo(0L)

        val percent = PlanAllocator.resolve(100_000L, listOf(PlanInput(PERCENT, 6000), PlanInput(PERCENT, 6000)))
        assertThat(percent.overAllocatedPaise).isEqualTo(20_000L)
    }

    @Test
    fun percent_parsesAndFormatsBasisPoints() {
        assertThat(Percent.parseToBps("45")).isEqualTo(4500)
        assertThat(Percent.parseToBps("12.5")).isEqualTo(1250)
        assertThat(Percent.parseToBps("12.50%")).isEqualTo(1250)
        assertThat(Percent.parseToBps(".5")).isEqualTo(50)
        assertThat(Percent.parseToBps("100")).isEqualTo(10_000)

        assertThat(Percent.parseToBps("")).isNull()
        assertThat(Percent.parseToBps("12.555")).isNull()
        assertThat(Percent.parseToBps("1.2.3")).isNull()
        assertThat(Percent.parseToBps("100.01")).isNull()
        assertThat(Percent.parseToBps("-5")).isNull()
        assertThat(Percent.parseToBps("abc")).isNull()

        assertThat(Percent.format(4500)).isEqualTo("45")
        assertThat(Percent.format(1250)).isEqualTo("12.5")
        assertThat(Percent.format(1205)).isEqualTo("12.05")
    }

    @Test
    fun pickerDate_isReadAsALocalDay() {
        val ist = ZoneId.of("Asia/Kolkata")
        // 06 Dec 2026, 00:30 in India is still 05 Dec in UTC; the picker must still mean the 6th.
        val now = Instant.parse("2026-12-05T19:00:00Z").toEpochMilli()
        val pickedSixth = Instant.parse("2026-12-06T00:00:00Z").toEpochMilli()
        assertThat(LedgerDates.fromPickerUtcMillis(pickedSixth, now, ist)).isEqualTo(now)

        val pickedFifth = Instant.parse("2026-12-05T00:00:00Z").toEpochMilli()
        val noonFifth = Instant.parse("2026-12-05T06:30:00Z").toEpochMilli()
        assertThat(LedgerDates.fromPickerUtcMillis(pickedFifth, now, ist)).isEqualTo(noonFifth)

        assertThat(LedgerDates.toPickerUtcMillis(now, ist)).isEqualTo(pickedSixth)
        assertThat(LedgerDates.toPickerUtcMillis(now, ZoneOffset.UTC)).isEqualTo(pickedFifth)
    }
}
