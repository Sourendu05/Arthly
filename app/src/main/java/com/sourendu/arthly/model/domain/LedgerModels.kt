package com.sourendu.arthly.model.domain

/*
 * What the domain reads from the ledger, free of any database type. The data layer maps its rows
 * onto these; DashboardCalculator and SalaryUndoRule work on nothing else.
 */

data class CycleInfo(
    val id: String,
    val name: String,
    val startDateMillis: Long,
    val endDateMillis: Long,
    val salaryIncomePaise: Long,
    val unallocatedPaise: Long,
    val isClosed: Boolean
)

data class SubcategoryInfo(
    val id: String,
    val categoryKey: CategoryKey,
    val name: String,
    val isGeneral: Boolean,
    val isArchived: Boolean,
    val isRecurring: Boolean
)

data class SubBudget(
    val subcategoryId: String,
    val allocatedPaise: Long,
    val carriedInPaise: Long,
    val movedInPaise: Long,
    val movedOutPaise: Long,
    val rolloverPolicy: RolloverPolicy
)

/** Paid and still-pending money of one subcategory, under the category it was recorded in. */
data class Spend(
    val subcategoryId: String?,
    val categoryKey: CategoryKey,
    val paidPaise: Long,
    val pendingPaise: Long
)

data class LedgerEntry(
    val id: String,
    val cycleId: String,
    val type: TransactionType,
    val status: TransactionStatus,
    val amountPaise: Long,
    val dateMillis: Long,
    val subcategoryId: String?,
    val categoryKey: CategoryKey?,
    val accountId: String,
    val fundingSourceId: String?,
    val plannedItemId: String?,
    val dueDateMillis: Long?,
    val note: String,
    val kind: TransactionKind,
    val createdAtMillis: Long,
    val fundId: String?,
    val movedFromCycleId: String?,
    val createdByCreditOf: String?
) {
    /** When it falls due: bills have a due date, everything else its own date. */
    val dueOrDateMillis: Long get() = dueDateMillis ?: dateMillis
}

data class FundInfo(
    val id: String,
    val subcategoryId: String,
    val name: String,
    val monthlyContributionPaise: Long,
    val balancePaise: Long,
    val targetAmountPaise: Long?
)

data class PlannedBill(
    val id: String,
    val name: String,
    val amountPaise: Long,
    val subcategoryId: String,
    val dueDayOfMonth: Int
)
