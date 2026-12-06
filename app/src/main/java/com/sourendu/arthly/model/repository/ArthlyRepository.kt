package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.Flow

interface ArthlyRepository {
    fun isSetupCompleted(): Flow<Boolean>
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

    fun getPlan(): Flow<PlanSummary?>

    /** What crediting [amountPaise] would do; nothing is written. [dateMillis] defaults to now. */
    suspend fun previewSalaryCredit(amountPaise: Long, dateMillis: Long? = null): SalaryPreview

    /**
     * Closes the open cycle, rolls its leftovers forward and opens the next one, in one step.
     * Each fund in [contributionFundIds] gets its monthly contribution. Throws a
     * [com.sourendu.arthly.model.domain.BudgetRuleException] if the preview has errors.
     */
    suspend fun creditSalary(
        amountPaise: Long,
        dateMillis: Long? = null,
        contributionFundIds: Set<String> = emptySet()
    ): String

    /** Reverses the latest credit within 24 hours, while nothing else was recorded in its cycle. */
    suspend fun undoSalaryCredit()

    fun getAllTransactions(): Flow<List<TransactionItem>>
    suspend fun addTransaction(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String,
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

    suspend fun moveMoney(
        fromSubcategoryId: String,
        toSubcategoryId: String,
        amountPaise: Long,
        reason: String
    )

    suspend fun addSubcategory(
        categoryKey: CategoryKey,
        name: String,
        allocatedPaise: Long = 0L,
        rolloverPolicy: RolloverPolicy = RolloverPolicy.RESET,
        isRecurring: Boolean = true
    ): String

    suspend fun removeSubcategory(subcategoryId: String)

    /** The plan applies from the next cycle; [applyNow] also rewrites the open one. */
    suspend fun updatePlanCategorySplits(
        splitsBps: Map<CategoryKey, Int>,
        applyNow: Boolean = false
    )

    fun getPlannedItems(): Flow<List<BillItem>>
    suspend fun addPlannedBillDirect(
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ): String
    suspend fun updatePlannedBillDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    )

    suspend fun addPlannedItem(
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean = false
    ): String
    suspend fun updatePlannedItem(
        id: String,
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean = false
    )
    suspend fun markBillPaid(
        billId: String,
        paidAmountPaise: Long? = null,
        accountId: String? = null
    )
    suspend fun markBillUnpaid(billId: String)
    suspend fun skipBill(billId: String)
    suspend fun deletePlannedItem(id: String)

    fun getFunds(): Flow<List<FundSummary>>
    suspend fun addGoalDirect(
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ): String
    suspend fun updateGoalDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    )

    suspend fun addGoalOrReserve(
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?,
        subcategoryId: String
    ): String
    suspend fun removeGoalOrReserve(fundId: String)
    suspend fun markGoalPaid(fundId: String, accountId: String? = null)
    suspend fun markGoalUnpaid(fundId: String)
    suspend fun recordContribution(fundId: String, amountPaise: Long, accountId: String)
    suspend fun recordWithdrawal(fundId: String, amountPaise: Long, accountId: String, reason: String)

    fun getAccounts(): Flow<List<AccountEntity>>
    suspend fun addAccount(name: String, type: AccountType, initialBalancePaise: Long): String

    suspend fun exportTransactionsCsv(): String

    fun isAppLockEnabled(): Flow<Boolean>
    suspend fun setAppLockEnabled(enabled: Boolean)
}
