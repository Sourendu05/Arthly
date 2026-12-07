package com.sourendu.arthly.model.domain

/** When a salary credit may still be undone. */
object SalaryUndoRule {
    private const val UNDO_WINDOW_MILLIS = 24L * 60 * 60 * 1000

    /**
     * Why the credit that opened [cycle] can't be undone, or null if it can: only for 24 hours, and
     * only while the cycle holds nothing the user did. Rows the credit itself made or moved don't
     * count; paying a bill does. [rows] are the cycle's live (not deleted) entries.
     */
    fun blockReason(cycle: CycleInfo, rows: List<LedgerEntry>, nowMillis: Long): String? {
        if (cycle.isClosed) return "Only the current cycle's salary credit can be undone."
        val salary = rows.firstOrNull { it.kind == TransactionKind.SALARY && it.createdByCreditOf == cycle.id }
            ?: return "This cycle wasn't started by a salary credit."
        if (nowMillis - salary.createdAtMillis > UNDO_WINDOW_MILLIS) {
            return "A salary credit can only be undone within 24 hours."
        }
        val userActivity = rows.any { row ->
            val madeByCredit = row.createdByCreditOf == cycle.id
            val carriedOver = row.movedFromCycleId != null
            (!madeByCredit && !carriedOver) ||
                (row.kind == TransactionKind.PLANNED && row.status != TransactionStatus.UNPAID)
        }
        return if (userActivity) "This cycle already has transactions, so the credit can't be undone." else null
    }
}
