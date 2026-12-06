package com.sourendu.arthly.model.domain

import java.time.ZoneId

/** Single source of "now" and of the user's time zone, so date-dependent behaviour is testable. */
interface TimeProvider {
    fun nowMillis(): Long

    fun zone(): ZoneId = ZoneId.systemDefault()

    companion object {
        /** A provider reading [clock], in the device time zone. */
        operator fun invoke(clock: () -> Long): TimeProvider = object : TimeProvider {
            override fun nowMillis(): Long = clock()
        }
    }
}
