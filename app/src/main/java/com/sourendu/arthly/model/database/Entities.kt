package com.sourendu.arthly.model.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val key: String,
    val name: String,
    val behaviour: String,
    val sortOrder: Int
)

@Entity(
    tableName = "subcategories",
    indices = [Index(value = ["categoryKey"])]
)
data class SubcategoryEntity(
    @PrimaryKey val id: String,
    val categoryKey: String,
    val name: String,
    val isGeneral: Boolean,
    val isArchived: Boolean = false,
    val isRecurring: Boolean = true,
    val sortOrder: Int = 0
)

@Entity(tableName = "plan_settings")
data class PlanSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val monthlySalaryPaise: Long,
    val salaryDay: Int,
    val isSetupCompleted: Boolean = false,
    val isAppLockEnabled: Boolean = false
)

@Entity(tableName = "plan_category_allocations")
data class PlanCategoryAllocationEntity(
    @PrimaryKey val categoryKey: String,
    val mode: String, // PERCENT, FIXED
    val value: Long   // basis points (0-10000) or paise
)

@Entity(tableName = "plan_sub_allocations")
data class PlanSubAllocationEntity(
    @PrimaryKey val subcategoryId: String,
    val categoryKey: String,
    val mode: String, // PERCENT, FIXED
    val value: Long,
    val rolloverPolicy: String,
    val linkedFundId: String? = null
)

@Entity(tableName = "budget_cycles")
data class BudgetCycleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val startDateMillis: Long,
    val endDateMillis: Long,
    val salaryIncomePaise: Long,
    val unallocatedPaise: Long,
    val isClosed: Boolean = false,
    val closedAtMillis: Long? = null
)

@Entity(
    tableName = "cycle_category_budgets",
    indices = [Index(value = ["cycleId", "categoryKey"], unique = true)]
)
data class CycleCategoryBudgetEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val categoryKey: String,
    val allocatedPaise: Long
)

@Entity(
    tableName = "cycle_sub_budgets",
    indices = [Index(value = ["cycleId", "subcategoryId"], unique = true)]
)
data class CycleSubBudgetEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val subcategoryId: String,
    val allocatedPaise: Long,
    val carriedInPaise: Long = 0L,
    val movedInPaise: Long = 0L,
    val movedOutPaise: Long = 0L,
    val rolloverPolicy: String
)

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["cycleId"]),
        Index(value = ["subcategoryId"]),
        Index(value = ["dateMillis"])
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val type: String, // EXPENSE, REFUND, CONTRIBUTION, WITHDRAWAL, INCOME, TRANSFER
    val status: String, // PAID, UNPAID, SKIPPED
    val amountPaise: Long,
    val dateMillis: Long,
    val subcategoryId: String,
    val categoryKeySnapshot: String,
    val accountId: String,
    val fundingSourceId: String? = null,
    val plannedItemId: String? = null,
    val dueDateMillis: Long? = null,
    val note: String = "",
    val isDeleted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "planned_items")
data class PlannedItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val amountPaise: Long,
    val subcategoryId: String,
    val dueDayOfMonth: Int,
    val isAutoDebit: Boolean = false,
    val isRecurring: Boolean = true,
    val isActive: Boolean = true
)

@Entity(tableName = "fund_profiles")
data class FundProfileEntity(
    @PrimaryKey val id: String,
    val subcategoryId: String,
    val name: String,
    val categoryKey: String,
    val monthlyContributionPaise: Long = 0L,
    val currentBalancePaise: Long = 0L,
    val targetAmountPaise: Long? = null,
    val targetDateMillis: Long? = null
)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String, // CASH, BANK_ACCOUNT, CREDIT_CARD
    val balancePaise: Long = 0L
)

@Entity(tableName = "adjustments")
data class AdjustmentEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val fromSubcategoryId: String,
    val toSubcategoryId: String,
    val amountPaise: Long,
    val reason: String,
    val timestampMillis: Long = System.currentTimeMillis()
)
