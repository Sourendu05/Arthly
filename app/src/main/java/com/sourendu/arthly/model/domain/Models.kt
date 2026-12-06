package com.sourendu.arthly.model.domain

/**
 * Five fixed categories seeded once with stable keys.
 */
enum class CategoryKey(
    val displayName: String,
    val behaviour: CategoryBehaviour,
    val verb: String,
    val description: String,
    val defaultSplitBps: Int // in basis points (1% = 100 bps, 100% = 10000 bps)
) {
    ESSENTIALS(
        displayName = "Essentials",
        behaviour = CategoryBehaviour.SPEND,
        verb = "Spent",
        description = "Rent, groceries & utilities",
        defaultSplitBps = 4500 // 45%
    ),
    LIFESTYLE(
        displayName = "Lifestyle",
        behaviour = CategoryBehaviour.SPEND,
        verb = "Spent",
        description = "Dining, shopping & leisure",
        defaultSplitBps = 1500 // 15%
    ),
    COMMITMENTS(
        displayName = "Commitments",
        behaviour = CategoryBehaviour.SPEND,
        verb = "Paid",
        description = "EMIs, bills & insurance",
        defaultSplitBps = 500 // 5%
    ),
    SAFETY_NET(
        displayName = "Safety Net",
        behaviour = CategoryBehaviour.RESERVE,
        verb = "Saved",
        description = "Emergency fund & buffer",
        defaultSplitBps = 1500 // 15%
    ),
    WEALTH_BUILDING(
        displayName = "Wealth Building",
        behaviour = CategoryBehaviour.INVEST,
        verb = "Invested",
        description = "SIPs, stocks & investments",
        defaultSplitBps = 2000 // 20%
    );

    companion object {
        fun fromKey(key: String): CategoryKey = entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: ESSENTIALS
    }
}

enum class CategoryBehaviour {
    SPEND,   // Resets across months
    RESERVE, // Accumulates as fund balances
    INVEST   // Accumulates as contribution totals
}

enum class AllocationMode {
    PERCENT, // Basis points (0 to 10000)
    FIXED    // Exact paise amount
}

enum class RolloverPolicy {
    RESET,          // Releases unspent money at month end (default for Spend)
    CARRY_FORWARD,  // Adds leftover to next cycle (default for non-monthly bills)
    SWEEP_TO_FUND   // Sweeps unspent surplus into a linked fund
}

enum class TransactionType {
    EXPENSE,      // Raises Paid, lowers Left (or charges Fund if fund-funded)
    REFUND,       // Lowers Paid in original subcategory
    CONTRIBUTION, // Raises a fund balance and cycle's Saved/Invested
    WITHDRAWAL,   // Lowers a fund balance (not an expense)
    INCOME,       // Adds to cycle income
    TRANSFER      // Between accounts; no category effect
}

enum class TransactionStatus {
    PAID,    // Actual completed transaction
    UNPAID,  // Planned/pending transaction (reserves budget)
    SKIPPED  // Released for this cycle
}

/** What created a ledger row. SALARY and PLANNED rows are owned by the app and can't be deleted by hand. */
enum class TransactionKind {
    USER,
    SALARY,
    PLANNED,

    /** A leftover swept into a fund when a cycle closed. */
    ROLLOVER
}

enum class AccountType {
    CASH,
    UPI,
    BANK_ACCOUNT
}

enum class PaceStatus {
    UNDER_PACED, // Spending slower than time elapsed
    ON_TRACK,    // Spending in line with days remaining
    OVER_PACED   // Spending faster than days remaining; caution
}

data class CategorySummary(
    val key: CategoryKey,
    val allocatedPaise: Long,
    val carriedInPaise: Long,
    val movedInPaise: Long,
    val movedOutPaise: Long,
    val paidPaise: Long,
    val pendingPaise: Long,
    val subcategories: List<SubcategorySummary>
) {
    val totalAvailablePaise: Long get() = allocatedPaise + carriedInPaise + movedInPaise - movedOutPaise
    val leftPaise: Long get() = totalAvailablePaise - paidPaise - pendingPaise
    val isOverspent: Boolean get() = leftPaise < 0
    val overspentPaise: Long get() = if (leftPaise < 0) -leftPaise else 0L
    val spentPercentage: Float get() = if (totalAvailablePaise > 0) ((paidPaise + pendingPaise).toFloat() / totalAvailablePaise).coerceIn(0f, 2f) else 0f
}

data class SubcategorySummary(
    val id: String,
    val categoryKey: CategoryKey,
    val name: String,
    val isGeneral: Boolean,
    val isRecurring: Boolean = true,
    val allocatedPaise: Long,
    val carriedInPaise: Long,
    val movedInPaise: Long,
    val movedOutPaise: Long,
    val paidPaise: Long,
    val pendingPaise: Long,
    val rolloverPolicy: RolloverPolicy
) {
    val totalAvailablePaise: Long get() = allocatedPaise + carriedInPaise + movedInPaise - movedOutPaise
    val leftPaise: Long get() = totalAvailablePaise - paidPaise - pendingPaise
    val isOverspent: Boolean get() = leftPaise < 0
    val overspentPaise: Long get() = if (leftPaise < 0) -leftPaise else 0L
    val spentPercentage: Float get() = if (totalAvailablePaise > 0) ((paidPaise + pendingPaise).toFloat() / totalAvailablePaise).coerceIn(0f, 2f) else 0f
}

data class CycleDashboardState(
    val cycleId: String,
    val cycleName: String,
    val startDateMillis: Long,
    val endDateMillis: Long,
    val daysRemaining: Int,
    val totalDays: Int,
    val salaryIncomePaise: Long,
    val unallocatedPaise: Long,
    val totalSpendLeftPaise: Long,
    val totalSpendPendingPaise: Long,
    val safePerDayPaise: Long,
    val paceStatus: PaceStatus,
    val categories: List<CategorySummary>,
    val upcomingBills: List<BillItem>,
    val fundProfiles: List<FundSummary>,
    val recentTransactions: List<TransactionItem>,
    val alerts: List<String>,
    /** Null while the next salary isn't due; 0 on the expected day, then the days since. */
    val salaryOverdueDays: Int? = null,
    /** True for 24 hours after a credit, while nothing else has been recorded in the cycle. */
    val canUndoSalaryCredit: Boolean = false
)

data class CategoryAllocation(val key: CategoryKey, val allocatedPaise: Long)

/** What a salary credit would do, computed without changing anything. Errors block; warnings don't. */
data class SalaryPreview(
    val cycleName: String,
    val startMillis: Long,
    val endMillis: Long,
    val allocations: List<CategoryAllocation>,
    val unallocatedPaise: Long,
    val errors: List<String>,
    val warnings: List<String>
) {
    val canCredit: Boolean get() = errors.isEmpty()
}

/** The reusable plan: expected salary, credit day and each bucket's share. */
data class PlanSummary(
    val monthlySalaryPaise: Long,
    val salaryDay: Int,
    val splitsBps: Map<CategoryKey, Int>
)

data class BillItem(
    val id: String,
    val name: String,
    val amountPaise: Long,
    val subcategoryId: String,
    val subcategoryName: String,
    val categoryKey: CategoryKey,
    val dueDateMillis: Long,
    val dueDayOfMonth: Int,
    val isPaid: Boolean,
    val isOverdue: Boolean,
    val transactionId: String?
)

data class FundSummary(
    val id: String,
    val subcategoryId: String,
    val name: String,
    val categoryKey: CategoryKey,
    val monthlyContributionPaise: Long,
    val currentBalancePaise: Long,
    val targetAmountPaise: Long?,
    val isPaidThisCycle: Boolean,
    val transactionId: String?
)

data class TransactionItem(
    val id: String,
    val cycleId: String,
    val type: TransactionType,
    val status: TransactionStatus,
    val amountPaise: Long,
    val dateMillis: Long,
    val subcategoryId: String?,
    val subcategoryName: String,
    /** Null for salary income, which belongs to no spending category. */
    val categoryKey: CategoryKey?,
    val accountId: String,
    val accountName: String,
    val fundingSourceId: String?,
    val note: String,
    val isFundFunded: Boolean
)
