package com.sourendu.arthly.model.domain

/** The two things Home says about savings. */
data class FundOverview(
    val totalPaise: Long,
    /** Months of fixed and essential spending the Safety Net covers, in tenths; null without a budget. */
    val monthsOfCoverTenths: Int?,
    /** The unfinished goal closest to its target. */
    val nearestGoal: FundSummary?
) {
    companion object {
        fun of(funds: List<FundSummary>, categories: List<CategorySummary>): FundOverview {
            val safety = funds.filter { it.categoryKey == CategoryKey.SAFETY_NET }.sumOf { it.currentBalancePaise }
            // What has to be paid in a hard month.
            val monthly = categories
                .filter { it.key == CategoryKey.ESSENTIALS || it.key == CategoryKey.COMMITMENTS }
                .sumOf { it.allocatedPaise }
            val nearest = funds
                .filter { fund ->
                    val target = fund.targetAmountPaise
                    target != null && target > 0 && fund.currentBalancePaise < target
                }
                .maxByOrNull { it.currentBalancePaise.toDouble() / it.targetAmountPaise!! }
            return FundOverview(
                totalPaise = funds.sumOf { it.currentBalancePaise },
                monthsOfCoverTenths = if (monthly > 0) (safety.coerceAtLeast(0L) * 10 / monthly).toInt() else null,
                nearestGoal = nearest
            )
        }
    }
}
