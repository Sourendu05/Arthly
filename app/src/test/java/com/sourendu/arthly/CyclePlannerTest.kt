package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.CyclePlanner
import com.sourendu.arthly.model.domain.CycleWindow
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class CyclePlannerTest {

    private fun date(text: String) = LocalDate.parse(text)

    private fun window(credit: String, salaryDay: Int, first: Boolean) =
        CyclePlanner.windowFor(date(credit), salaryDay, first)

    @Test
    fun regularCredit_endsOnTheNextSalaryDay() {
        val w = window("2026-12-05", 5, first = false)
        assertThat(w.endExclusive).isEqualTo(date("2027-01-05"))
        assertThat(w.displayName(Locale.ENGLISH)).isEqualTo("5 Dec – 4 Jan")
    }

    @Test
    fun salaryPaidEarly_stillEndsOnTheNextExpectedDate() {
        // Salary day 1 paid on Nov 29: the cycle covers December and ends Jan 1.
        assertThat(window("2026-11-29", 1, first = false).endExclusive).isEqualTo(date("2027-01-01"))
    }

    @Test
    fun salaryPaidLate_stillEndsOnTheNextExpectedDate() {
        assertThat(window("2026-12-03", 1, first = false).endExclusive).isEqualTo(date("2027-01-01"))
    }

    @Test
    fun firstCycleStartedMidMonth_endsAtTheNextSalaryDay() {
        assertThat(window("2026-12-20", 1, first = true).endExclusive).isEqualTo(date("2027-01-01"))
    }

    @Test
    fun firstCycleStartedOnSalaryDay_runsAFullMonth() {
        assertThat(window("2026-12-01", 1, first = true).endExclusive).isEqualTo(date("2027-01-01"))
    }

    @Test
    fun salaryDayPastMonthEnd_fallsOnTheLastDay() {
        assertThat(CyclePlanner.salaryDate(java.time.YearMonth.of(2026, 2), 31)).isEqualTo(date("2026-02-28"))
        assertThat(CyclePlanner.salaryDate(java.time.YearMonth.of(2028, 2), 31)).isEqualTo(date("2028-02-29"))
        // Paid Jan 31: the next expected date is Feb 28 in a common year.
        assertThat(window("2027-01-31", 31, first = false).endExclusive).isEqualTo(date("2027-02-28"))
        assertThat(window("2028-01-31", 31, first = false).endExclusive).isEqualTo(date("2028-02-29"))
    }

    @Test
    fun cycleSpanningTheYearBoundary_isNamedWithBothMonths() {
        assertThat(window("2026-12-31", 31, first = false).displayName(Locale.ENGLISH))
            .isEqualTo("31 Dec – 30 Jan")
    }

    @Test
    fun defaultFirstStartDate_isTheLatestSalaryDayNotInTheFuture() {
        assertThat(CyclePlanner.latestSalaryDateOnOrBefore(date("2026-12-20"), 1)).isEqualTo(date("2026-12-01"))
        assertThat(CyclePlanner.latestSalaryDateOnOrBefore(date("2026-12-03"), 5)).isEqualTo(date("2026-11-05"))
        assertThat(CyclePlanner.latestSalaryDateOnOrBefore(date("2026-12-05"), 5)).isEqualTo(date("2026-12-05"))
    }

    @Test
    fun billDueDate_isTheFirstMatchingDayInsideTheCycle() {
        val w = CycleWindow(date("2026-12-25"), date("2027-01-25"))
        // The 5th already passed before the cycle began, so it falls in January.
        assertThat(CyclePlanner.dueDateWithin(w, 5)).isEqualTo(date("2027-01-05"))
        assertThat(CyclePlanner.dueDateWithin(w, 28)).isEqualTo(date("2026-12-28"))
        assertThat(CyclePlanner.dueDateWithin(w, 25)).isEqualTo(date("2026-12-25"))
    }

    @Test
    fun billDueDay31_clampsToShortMonths() {
        val w = CycleWindow(date("2027-02-10"), date("2027-03-10"))
        assertThat(CyclePlanner.dueDateWithin(w, 31)).isEqualTo(date("2027-02-28"))
    }

    @Test
    fun billDueOutsideAShortCycle_fallsOnTheLastDay() {
        val w = CycleWindow(date("2026-12-20"), date("2027-01-01"))
        assertThat(CyclePlanner.dueDateWithin(w, 10)).isEqualTo(date("2026-12-31"))
    }

    @Test
    fun daysRemaining_countsCalendarDays() {
        val w = CycleWindow(date("2026-12-05"), date("2027-01-05"))
        assertThat(CyclePlanner.daysRemaining(date("2026-12-05"), w)).isEqualTo(31)
        assertThat(CyclePlanner.daysRemaining(date("2027-01-04"), w)).isEqualTo(1)
        assertThat(CyclePlanner.daysRemaining(date("2027-01-05"), w)).isEqualTo(0)
        assertThat(CyclePlanner.daysRemaining(date("2027-01-09"), w)).isEqualTo(0)
    }

    @Test
    fun daysOverdue_startsOnTheExpectedSalaryDate() {
        val w = CycleWindow(date("2026-12-05"), date("2027-01-05"))
        assertThat(CyclePlanner.daysOverdue(date("2027-01-04"), w)).isLessThan(0)
        assertThat(CyclePlanner.daysOverdue(date("2027-01-05"), w)).isEqualTo(0)
        assertThat(CyclePlanner.daysOverdue(date("2027-01-09"), w)).isEqualTo(4)
    }
}
