package com.sourendu.arthly.model.domain

/** Single source of "now", so date-dependent behaviour can be tested deterministically. */
fun interface TimeProvider {
    fun nowMillis(): Long
}
