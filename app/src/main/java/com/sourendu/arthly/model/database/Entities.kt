package com.sourendu.arthly.model.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.AllocationMode
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val key: CategoryKey,
    val name: String,
    val behaviour: CategoryBehaviour,
    val sortOrder: Int
)

@Entity(
    tableName = "subcategories",
    indices = [Index(value = ["categoryKey"])]
)
data class SubcategoryEntity(
    @PrimaryKey val id: String,
    val categoryKey: CategoryKey,
    val name: String,
    val isGeneral: Boolean,
    val isArchived: Boolean = false,
    val isRecurring: Boolean = true,
    val sortOrder: Int = 0,
    /** The cycle whose salary credit archived this subcategory, so undoing that credit can restore it. */
    val archivedByCreditOf: String? = null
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
    @PrimaryKey val categoryKey: CategoryKey,
    val mode: AllocationMode,
    val value: Long   // basis points (0-10000) or paise
)

@Entity(
    tableName = "plan_sub_allocations",
    foreignKeys = [
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategoryId"])
    ]
)
data class PlanSubAllocationEntity(
    @PrimaryKey val subcategoryId: String,
    val categoryKey: CategoryKey,
    val mode: AllocationMode,
    val value: Long,
    val rolloverPolicy: RolloverPolicy,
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
    val closedAtMillis: Long? = null,
    /** The cycle this credit closed. Undoing the credit reopens it. */
    val previousCycleId: String? = null
)

@Entity(
    tableName = "cycle_category_budgets",
    indices = [Index(value = ["cycleId", "categoryKey"], unique = true)],
    foreignKeys = [
        ForeignKey(entity = BudgetCycleEntity::class, parentColumns = ["id"], childColumns = ["cycleId"])
    ]
)
data class CycleCategoryBudgetEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val categoryKey: CategoryKey,
    val allocatedPaise: Long
)

@Entity(
    tableName = "cycle_sub_budgets",
    indices = [
        Index(value = ["cycleId", "subcategoryId"], unique = true),
        Index(value = ["subcategoryId"])
    ],
    foreignKeys = [
        ForeignKey(entity = BudgetCycleEntity::class, parentColumns = ["id"], childColumns = ["cycleId"]),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategoryId"])
    ]
)
data class CycleSubBudgetEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val subcategoryId: String,
    val allocatedPaise: Long,
    val carriedInPaise: Long = 0L,
    val movedInPaise: Long = 0L,
    val movedOutPaise: Long = 0L,
    val rolloverPolicy: RolloverPolicy
)

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["cycleId"]),
        Index(value = ["subcategoryId"]),
        Index(value = ["dateMillis"]),
        Index(value = ["accountId"]),
        Index(value = ["fundId"]),
        Index(value = ["fundingSourceId"]),
        Index(value = ["plannedItemId", "dueDateMillis"], unique = true)
    ],
    foreignKeys = [
        ForeignKey(entity = BudgetCycleEntity::class, parentColumns = ["id"], childColumns = ["cycleId"]),
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategoryId"]),
        ForeignKey(entity = AccountEntity::class, parentColumns = ["id"], childColumns = ["accountId"]),
        ForeignKey(entity = PlannedItemEntity::class, parentColumns = ["id"], childColumns = ["plannedItemId"]),
        ForeignKey(entity = FundProfileEntity::class, parentColumns = ["id"], childColumns = ["fundId"]),
        ForeignKey(entity = FundProfileEntity::class, parentColumns = ["id"], childColumns = ["fundingSourceId"])
    ]
)
data class TransactionEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val type: TransactionType,
    val status: TransactionStatus,
    val amountPaise: Long,
    val dateMillis: Long,
    /** Null only for salary income. */
    val subcategoryId: String?,
    val categoryKeySnapshot: CategoryKey?,
    val accountId: String,
    /** Fund that pays for this expense (or receives its refund), instead of the monthly budget. */
    val fundingSourceId: String? = null,
    val plannedItemId: String? = null,
    val dueDateMillis: Long? = null,
    val note: String = "",
    val isDeleted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    /** Fund moved by a CONTRIBUTION or WITHDRAWAL. */
    val fundId: String? = null,
    @ColumnInfo(defaultValue = "USER")
    val kind: TransactionKind = TransactionKind.USER,
    /** The cycle this row was in before a later salary credit moved it into its current one. */
    val movedFromCycleId: String? = null,
    /** The cycle whose salary credit created this row (salary, bill instances, checklist, sweeps). */
    val createdByCreditOf: String? = null
)

@Entity(
    tableName = "planned_items",
    indices = [Index(value = ["subcategoryId"])],
    foreignKeys = [
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategoryId"])
    ]
)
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

@Entity(
    tableName = "fund_profiles",
    indices = [Index(value = ["subcategoryId"])],
    foreignKeys = [
        ForeignKey(entity = SubcategoryEntity::class, parentColumns = ["id"], childColumns = ["subcategoryId"])
    ]
)
data class FundProfileEntity(
    @PrimaryKey val id: String,
    val subcategoryId: String,
    val name: String,
    val categoryKey: CategoryKey,
    val monthlyContributionPaise: Long = 0L,
    /** Balance before the first ledger row. The current balance is always derived. */
    val openingBalancePaise: Long = 0L,
    val targetAmountPaise: Long? = null,
    val targetDateMillis: Long? = null,
    @ColumnInfo(defaultValue = "0")
    val isArchived: Boolean = false
)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: AccountType,
    /** Balance before the first ledger row. The current balance is always derived. */
    val openingBalancePaise: Long = 0L
)

/**
 * A change made to an entry of a closed cycle. No foreign key: the log outlives whatever happens
 * to the row it describes.
 */
@Entity(tableName = "transaction_edits", indices = [Index(value = ["transactionId"])])
data class TransactionEditEntity(
    @PrimaryKey val id: String,
    val transactionId: String,
    val editedAtMillis: Long,
    val summary: String
)

@Entity(
    tableName = "adjustments",
    indices = [Index(value = ["cycleId"])],
    foreignKeys = [
        ForeignKey(entity = BudgetCycleEntity::class, parentColumns = ["id"], childColumns = ["cycleId"])
    ]
)
data class AdjustmentEntity(
    @PrimaryKey val id: String,
    val cycleId: String,
    val fromSubcategoryId: String,
    val toSubcategoryId: String,
    val amountPaise: Long,
    val reason: String,
    val timestampMillis: Long = System.currentTimeMillis()
)
