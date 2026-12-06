package com.sourendu.arthly.model.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** A salary cycle in whole local days: [start] is the credit day, [endExclusive] the next expected one. */
data class CycleWindow(val start: LocalDate, val endExclusive: LocalDate) {
    val lastDay: LocalDate get() = endExclusive.minusDays(1)
    val lengthDays: Int get() = ChronoUnit.DAYS.between(start, endExclusive).toInt().coerceAtLeast(1)

    /** "5 Dec – 4 Jan". */
    fun displayName(locale: Locale = Locale.getDefault()): String {
        val format = DateTimeFormatter.ofPattern("d MMM", locale)
        return "${start.format(format)} – ${lastDay.format(format)}"
    }

    fun startMillis(zone: ZoneId): Long = start.atStartOfDay(zone).toInstant().toEpochMilli()
    fun endMillis(zone: ZoneId): Long = endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
}

/** Pure date arithmetic for salary cycles. Salary days past a month's end fall on its last day. */
object CyclePlanner {

    /** A second credit closer than this to the previous one is probably a mistake. */
    const val DUPLICATE_CREDIT_DAYS = 15

    fun salaryDate(month: YearMonth, salaryDay: Int): LocalDate =
        month.atDay(salaryDay.coerceIn(1, month.lengthOfMonth()))

    /**
     * The first cycle runs to the next salary day after its start, wherever the user began.
     * Later cycles anchor on the expected salary date nearest the credit, so salary paid a few
     * days early or late still ends the cycle on the next expected date.
     */
    fun windowFor(creditDate: LocalDate, salaryDay: Int, isFirstCycle: Boolean): CycleWindow {
        val end = if (isFirstCycle) {
            firstSalaryDateAfter(creditDate, salaryDay)
        } else {
            salaryDate(YearMonth.from(nearestSalaryDate(creditDate, salaryDay)).plusMonths(1), salaryDay)
        }
        return CycleWindow(creditDate, end)
    }

    fun nearestSalaryDate(date: LocalDate, salaryDay: Int): LocalDate {
        val month = YearMonth.from(date)
        return listOf(month.minusMonths(1), month, month.plusMonths(1))
            .map { salaryDate(it, salaryDay) }
            .minWith(compareBy({ abs(ChronoUnit.DAYS.between(date, it)) }, { it }))
    }

    fun firstSalaryDateAfter(date: LocalDate, salaryDay: Int): LocalDate {
        val month = YearMonth.from(date)
        val thisMonth = salaryDate(month, salaryDay)
        return if (thisMonth.isAfter(date)) thisMonth else salaryDate(month.plusMonths(1), salaryDay)
    }

    /** Where a first-time user's salary most likely last arrived. */
    fun latestSalaryDateOnOrBefore(date: LocalDate, salaryDay: Int): LocalDate {
        val month = YearMonth.from(date)
        val thisMonth = salaryDate(month, salaryDay)
        return if (thisMonth.isAfter(date)) salaryDate(month.minusMonths(1), salaryDay) else thisMonth
    }

    /** The first date inside [window] on the item's due day, or the window's last day if none fits. */
    fun dueDateWithin(window: CycleWindow, dueDayOfMonth: Int): LocalDate {
        var month = YearMonth.from(window.start)
        val lastMonth = YearMonth.from(window.lastDay)
        while (!month.isAfter(lastMonth)) {
            val candidate = salaryDate(month, dueDayOfMonth)
            if (!candidate.isBefore(window.start) && candidate.isBefore(window.endExclusive)) return candidate
            month = month.plusMonths(1)
        }
        return window.lastDay
    }

    /** Calendar days still ahead of [today], never negative. Today counts while the cycle runs. */
    fun daysRemaining(today: LocalDate, window: CycleWindow): Int =
        ChronoUnit.DAYS.between(today, window.endExclusive).toInt().coerceAtLeast(0)

    /** 0 while the next salary isn't due; otherwise days since its expected date (0 on the day). */
    fun daysOverdue(today: LocalDate, window: CycleWindow): Int =
        ChronoUnit.DAYS.between(window.endExclusive, today).toInt()
}
