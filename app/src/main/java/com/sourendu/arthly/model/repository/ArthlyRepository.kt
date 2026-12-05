package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.Flow

interface ArthlyRepository {
    fun isSetupCompleted(): Flow<Boolean>
    suspend fun ensureSeeded()
    suspend fun completeOnboarding(
        monthlySalaryPaise: Long,
        salaryDay: Int,
        customCategorySplitsBps: Map<CategoryKey, Int>? = null
    )

    fun getActiveCycleDashboard(): Flow<CycleDashboardState?>
    /** [dateMillis] defaults to now. */
    suspend fun creditSalary(amountPaise: Long, dateMillis: Long? = null): String
    suspend fun closeCurrentCycle()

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

    suspend fun updatePlanCategorySplits(
        splitsBps: Map<CategoryKey, Int>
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
