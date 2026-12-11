package com.sourendu.arthly.view.components

import com.sourendu.arthly.model.domain.LedgerDates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Dates as the screens show them, in the device's zone. */
object Formats {
    private fun zone() = ZoneId.systemDefault()

    private fun pattern(pattern: String, millis: Long): String =
        DateTimeFormatter.ofPattern(pattern).format(Instant.ofEpochMilli(millis).atZone(zone()))

    fun date(millis: Long): String = pattern("d MMM yyyy", millis)

    fun shortDate(millis: Long): String = pattern("d MMM", millis)

    fun dateTime(millis: Long): String = pattern("d MMM yyyy, h:mm a", millis)

    /** "Today", "Yesterday" or "Mon, 7 Dec". */
    fun dayLabel(date: LocalDate, today: LocalDate = LocalDate.now(zone())): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(
            DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy")
        )
    }

    fun localDate(millis: Long): LocalDate = LedgerDates.toLocalDate(millis, zone())
}
