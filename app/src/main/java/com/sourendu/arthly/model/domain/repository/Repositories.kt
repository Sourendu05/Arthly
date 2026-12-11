package com.sourendu.arthly.model.domain.repository

import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleInfo
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.TransactionEdit
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.Flow

/*
 * The ledger's contracts, split along consistency boundaries. Every write is atomic.
 *
 * Screens read from these directly, but write only through the use cases in
 * model/domain/usecase. That is a convention: the app is one module, so nothing enforces it.
 * Writes that break a budget rule throw BudgetRuleException and change nothing.
 */

/** Salary cycles: setup, credit, undo and the open cycle's dashboard. */
interface CycleRepository {
    /** Creates the five categories, their holder subcategories and the accounts, if missing. */
    suspend fun ensureSeeded()

    /** [startDateMillis] is when the first salary arrived; it defaults to now. */
    suspend fun completeOnboarding(
        monthlySalaryPaise: Long,
        salaryDay: Int,
        customCategorySplitsBps: Map<CategoryKey, Int>? = null,
        startDateMillis: Long? = null
    )

    /** Null when there is no open salary cycle. */
    fun getActiveCycleDashboard(): Flow<CycleDashboardState?>

    /** What crediting [amountPaise] would do; nothing is written. [dateMillis] defaults to now. */
    suspend fun previewSalaryCredit(amountPaise: Long, dateMillis: Long? = null): SalaryPreview

    /**
     * Closes the open cycle, rolls its leftovers forward and opens the next one, in one step.
     * Each fund in [contributionFundIds] gets its monthly contribution. Throws if the preview has errors.
     */
    suspend fun creditSalary(
        amountPaise: Long,
        dateMillis: Long? = null,
        contributionFundIds: Set<String> = emptySet()
    ): String

    /** Reverses the latest credit within 24 hours, while nothing else was recorded in its cycle. */
    suspend fun undoSalaryCredit()
}

/** The reusable plan, subcategories and this cycle's allocations. */
interface PlanRepository {
    fun isSetupCompleted(): Flow<Boolean>
    fun getPlan(): Flow<PlanSummary?>

    /** The expected salary and credit day, used from the next credit. */
    suspend fun updateSalarySettings(monthlySalaryPaise: Long, salaryDay: Int)

    /** Sets this cycle's budget of a subcategory and, if recurring, the plan's. */
    suspend fun setSubcategoryBudget(subcategoryId: String, allocatedPaise: Long)

    /** The plan applies from the next cycle; [applyNow] also rewrites the open one. */
    suspend fun updatePlanCategorySplits(splitsBps: Map<CategoryKey, Int>, applyNow: Boolean = false)

    suspend fun addSubcategory(
        categoryKey: CategoryKey,
        name: String,
        allocatedPaise: Long = 0L,
        rolloverPolicy: RolloverPolicy = RolloverPolicy.RESET,
        isRecurring: Boolean = true
    ): String

    /** Deletes an unused subcategory; archives one with history. Unspent money returns to General. */
    suspend fun removeSubcategory(subcategoryId: String)

    suspend fun moveMoney(fromSubcategoryId: String, toSubcategoryId: String, amountPaise: Long, reason: String)
}

/** The transactions themselves. */
interface LedgerRepository {
    fun getAllTransactions(): Flow<List<TransactionItem>>

    /** Newest first. */
    fun getCycleTransactions(cycleId: String): Flow<List<TransactionItem>>

    /** Every cycle, newest first. */
    fun getCycles(): Flow<List<CycleInfo>>

    /** The user's latest entries, most recently typed first. */
    fun getRecentEntries(): Flow<List<TransactionItem>>

    /** Null once deleted. */
    fun getTransaction(id: String): Flow<TransactionItem?>
    fun getTransactionEdits(id: String): Flow<List<TransactionEdit>>

    /** Whether the same thing was recorded within the last minute. */
    suspend fun isRecentDuplicate(draft: TransactionDraft): Boolean

    /** Changes one of the user's own rows. Changes in a closed cycle are logged. */
    suspend fun editTransaction(id: String, draft: TransactionDraft)

    suspend fun addTransaction(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String?,
        accountId: String,
        status: TransactionStatus = TransactionStatus.PAID,
        dateMillis: Long? = null,
        note: String = "",
        fundingSourceId: String? = null,
        plannedItemId: String? = null
    ): String

    suspend fun deleteTransaction(id: String)

    /** Soft-deletes the user's own rows and returns their ids. Salary and bill rows are left alone. */
    suspend fun deleteTransactions(ids: Set<String>): Set<String>
    suspend fun restoreTransactions(ids: Set<String>)

    suspend fun exportTransactionsCsv(): String
}

/** Planned bills and their instances in the open cycle. */
interface BillRepository {
    fun getPlannedItems(): Flow<List<BillItem>>

    suspend fun addPlannedBillDirect(categoryKey: CategoryKey, name: String, amountPaise: Long, dueDayOfMonth: Int): String
    suspend fun updatePlannedBillDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    )

    /** Adds a bill to an existing subcategory without changing its budget. */
    suspend fun addPlannedItem(
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean = false
    ): String

    suspend fun markBillPaid(billId: String, paidAmountPaise: Long? = null, accountId: String? = null)
    suspend fun markBillUnpaid(billId: String)
    suspend fun skipBill(billId: String)
    suspend fun deletePlannedItem(id: String)
}

/** Savings goals and reserve funds. */
interface FundRepository {
    fun getFunds(): Flow<List<FundSummary>>

    suspend fun addGoalDirect(categoryKey: CategoryKey, name: String, monthlyAmountPaise: Long, targetAmountPaise: Long?): String
    suspend fun updateGoalDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    )

    suspend fun removeGoalOrReserve(fundId: String)
    suspend fun markGoalPaid(fundId: String, accountId: String? = null)
    suspend fun markGoalUnpaid(fundId: String)
    suspend fun recordContribution(fundId: String, amountPaise: Long, accountId: String)
    suspend fun recordWithdrawal(fundId: String, amountPaise: Long, accountId: String, reason: String)
}

interface AccountRepository {
    fun getAccounts(): Flow<List<Account>>
    suspend fun addAccount(name: String, type: AccountType, initialBalancePaise: Long): String
}
