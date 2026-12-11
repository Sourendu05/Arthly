package com.sourendu.arthly.model.domain

/**
 * When the app asks to be unlocked again: on a fresh start, and after it has been away for a
 * while. Short trips out (a file picker, a rotation, the unlock screen itself) don't count.
 */
class LockPolicy(private val timeoutMillis: Long = TIMEOUT_MILLIS) {
    var isUnlocked = false
        private set

    private var leftAtMillis: Long? = null
    private var allowedMillis = timeoutMillis
    private var nextAllowance: Long? = null

    /** The next trip out is to a system screen we opened, so it may take longer. */
    fun expectResult() {
        nextAllowance = EXTERNAL_SCREEN_MILLIS
    }

    /** [elapsedMillis] is a monotonic clock, so changing the device time can't skip the lock. */
    fun onLeft(elapsedMillis: Long) {
        if (!isUnlocked) return
        leftAtMillis = elapsedMillis
        allowedMillis = nextAllowance ?: timeoutMillis
        nextAllowance = null
    }

    fun onReturned(elapsedMillis: Long) {
        val left = leftAtMillis ?: return
        if (elapsedMillis - left >= allowedMillis) isUnlocked = false
        leftAtMillis = null
    }

    fun onUnlocked() {
        isUnlocked = true
        leftAtMillis = null
    }

    companion object {
        const val TIMEOUT_MILLIS = 30_000L
        const val EXTERNAL_SCREEN_MILLIS = 5 * 60_000L
    }
}
