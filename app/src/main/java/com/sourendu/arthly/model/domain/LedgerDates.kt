package com.sourendu.arthly.model.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Conversions between points in time and the whole local days the ledger thinks in. */
object LedgerDates {
    private const val NOON_HOUR = 12

    fun toLocalDate(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    fun startOfDayMillis(date: LocalDate, zone: ZoneId): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    /** The last millisecond of [date], so something due that day is overdue only once it has passed. */
    fun endOfDayMillis(date: LocalDate, zone: ZoneId): Long =
        startOfDayMillis(date.plusDays(1), zone) - 1

    /**
     * The Material date picker reports the chosen day as UTC midnight. Today keeps the current
     * time of day so new entries sort last; any other day is placed at noon, local time.
     */
    fun fromPickerUtcMillis(utcMillis: Long, nowMillis: Long, zone: ZoneId): Long {
        val picked = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
        return if (picked == toLocalDate(nowMillis, zone)) {
            nowMillis
        } else {
            picked.atTime(NOON_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        }
    }

    /** The inverse, for showing a ledger timestamp in the picker. */
    fun toPickerUtcMillis(millis: Long, zone: ZoneId): Long =
        toLocalDate(millis, zone).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}
