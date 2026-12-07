package com.sourendu.arthly.model.repository

import androidx.room.withTransaction
import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.database.ArthlyDao
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.CycleSubBudgetEntity
import com.sourendu.arthly.model.database.FundProfileEntity
import com.sourendu.arthly.model.database.PlannedItemEntity
import com.sourendu.arthly.model.database.SpendAggregate
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.Account
import com.sourendu.arthly.model.domain.CycleInfo
import com.sourendu.arthly.model.domain.CycleWindow
import com.sourendu.arthly.model.domain.FundInfo
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.LedgerEntry
import com.sourendu.arthly.model.domain.PlannedBill
import com.sourendu.arthly.model.domain.Spend
import com.sourendu.arthly.model.domain.SubBudget
import com.sourendu.arthly.model.domain.SubcategoryInfo
import com.sourendu.arthly.model.domain.TimeProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

internal const val OTHER_NAME = "Other"
internal const val BANK_ACCOUNT_ID = "acc_bank"

/** Every multi-row write goes through here: all of it lands, or none of it. Nesting is fine. */
internal suspend fun <T> ArthlyDatabase.write(block: suspend () -> T): T = withTransaction { block() }

internal suspend fun ArthlyDao.defaultAccountId(): String =
    getAllAccountsDirect().firstOrNull()?.id ?: BANK_ACCOUNT_ID

/** General and the shared "Other" have no budget of their own. */
internal val SubcategoryEntity.isSharedBucket: Boolean
    get() = isGeneral || name.equals(OTHER_NAME, ignoreCase = true)

internal fun BudgetCycleEntity.window(time: TimeProvider): CycleWindow {
    val zone = time.zone()
    return CycleWindow(
        LedgerDates.toLocalDate(startDateMillis, zone),
        LedgerDates.toLocalDate(endDateMillis, zone)
    )
}

internal fun ArthlyDao.fundInfos(): Flow<List<FundInfo>> =
    combine(getActiveFunds(), getFundBalances()) { funds, balances ->
        val byId = balances.associate { it.id to it.balancePaise }
        funds.map { it.toInfo(byId[it.id] ?: it.openingBalancePaise) }
    }

internal fun BudgetCycleEntity.toInfo() = CycleInfo(
    id = id,
    name = name,
    startDateMillis = startDateMillis,
    endDateMillis = endDateMillis,
    salaryIncomePaise = salaryIncomePaise,
    unallocatedPaise = unallocatedPaise,
    isClosed = isClosed
)

internal fun SubcategoryEntity.toInfo() = SubcategoryInfo(
    id = id,
    categoryKey = categoryKey,
    name = name,
    isGeneral = isGeneral,
    isArchived = isArchived,
    isRecurring = isRecurring
)

internal fun CycleSubBudgetEntity.toDomain() = SubBudget(
    subcategoryId = subcategoryId,
    allocatedPaise = allocatedPaise,
    carriedInPaise = carriedInPaise,
    movedInPaise = movedInPaise,
    movedOutPaise = movedOutPaise,
    rolloverPolicy = rolloverPolicy
)

internal fun SpendAggregate.toDomain() = Spend(subcategoryId, categoryKey, paidPaise, pendingPaise)

internal fun TransactionEntity.toEntry() = LedgerEntry(
    id = id,
    cycleId = cycleId,
    type = type,
    status = status,
    amountPaise = amountPaise,
    dateMillis = dateMillis,
    subcategoryId = subcategoryId,
    categoryKey = categoryKeySnapshot,
    accountId = accountId,
    fundingSourceId = fundingSourceId,
    plannedItemId = plannedItemId,
    dueDateMillis = dueDateMillis,
    note = note,
    kind = kind,
    createdAtMillis = createdAtMillis,
    fundId = fundId,
    movedFromCycleId = movedFromCycleId,
    createdByCreditOf = createdByCreditOf
)

internal fun AccountEntity.toDomain() = Account(id, name, type)

internal fun FundProfileEntity.toInfo(balancePaise: Long) = FundInfo(
    id = id,
    subcategoryId = subcategoryId,
    name = name,
    monthlyContributionPaise = monthlyContributionPaise,
    balancePaise = balancePaise,
    targetAmountPaise = targetAmountPaise
)

internal fun PlannedItemEntity.toDomain() = PlannedBill(id, name, amountPaise, subcategoryId, dueDayOfMonth)
