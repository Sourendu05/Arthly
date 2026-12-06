package com.sourendu.arthly.model.domain

/** One category's line in the plan: a share of the credited salary, or a fixed amount. */
data class PlanInput(val mode: AllocationMode, val value: Long)

data class AllocationResult(
    /** Paise per input, in input order. */
    val allocatedPaise: List<Long>,
    val unallocatedPaise: Long,
    /** How far the plan exceeds the salary; 0 when it fits. */
    val overAllocatedPaise: Long
)

object PlanAllocator {

    /**
     * Percent lines share the credited amount, rounded so they sum exactly to their combined
     * share. Fixed lines are taken as they are. Over-allocation is reported, not hidden.
     */
    fun resolve(salaryPaise: Long, inputs: List<PlanInput>): AllocationResult {
        val percentIndexes = inputs.indices.filter { inputs[it].mode == AllocationMode.PERCENT }
        val percentAmounts = BudgetEngine.distributeBasisPoints(
            salaryPaise,
            percentIndexes.map { inputs[it].value.toInt() }
        )
        val allocated = inputs.map { it.value }.toMutableList()
        percentIndexes.forEachIndexed { slot, index -> allocated[index] = percentAmounts[slot] }

        val total = allocated.sum()
        return AllocationResult(
            allocatedPaise = allocated,
            unallocatedPaise = (salaryPaise - total).coerceAtLeast(0L),
            overAllocatedPaise = (total - salaryPaise).coerceAtLeast(0L)
        )
    }
}
