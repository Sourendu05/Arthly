package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.FundProfileEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.DashboardCalculator
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FundRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val plan: PlanRepositoryImpl,
    private val ledger: LedgerRepository
) : FundRepository {

    private val dao = db.dao()

    override fun getFunds(): Flow<List<FundSummary>> =
        dao.getActiveCycle().flatMapLatest { cycle ->
            val cycleRows = if (cycle == null) flowOf(emptyList()) else dao.getTransactionsForCycle(cycle.id)
            combine(dao.fundInfos(), dao.getAllSubcategories(), cycleRows) { funds, subs, rows ->
                DashboardCalculator.fundSummaries(funds, subs.map { it.toInfo() }, rows.map { it.toEntry() })
            }
        }

    override suspend fun addGoalDirect(
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ): String = db.write {
        requireNameAndAmount(name, monthlyAmountPaise)

        val existing = plan.findActiveSubcategory(categoryKey, name)
        // One active fund per subcategory, so each contribution belongs to exactly one balance.
        if (existing != null && dao.getFundBySubcategory(existing.id) != null) {
            throw BudgetRuleException("A goal named \"${name.trim()}\" already exists.")
        }
        val subId = if (existing != null) {
            plan.adoptSubcategory(existing, monthlyAmountPaise, RolloverPolicy.SWEEP_TO_FUND)
        } else {
            plan.addSubcategory(
                categoryKey = categoryKey,
                name = name,
                allocatedPaise = monthlyAmountPaise,
                rolloverPolicy = RolloverPolicy.SWEEP_TO_FUND,
                isRecurring = true
            )
        }

        val id = UUID.randomUUID().toString()
        dao.insertFund(
            FundProfileEntity(
                id = id,
                subcategoryId = subId,
                name = name.trim(),
                categoryKey = categoryKey,
                monthlyContributionPaise = monthlyAmountPaise,
                targetAmountPaise = targetAmountPaise
            )
        )
        id
    }

    override suspend fun updateGoalDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ) = db.write {
        requireNameAndAmount(name, monthlyAmountPaise)

        val fund = dao.getFundById(id)
        if (fund != null) {
            plan.reshapeSubcategory(
                fund.subcategoryId, categoryKey, name, fund.monthlyContributionPaise, monthlyAmountPaise
            )
            dao.updateFund(
                fund.copy(
                    name = name.trim(),
                    categoryKey = categoryKey,
                    monthlyContributionPaise = monthlyAmountPaise,
                    targetAmountPaise = targetAmountPaise
                )
            )
        }
    }

    override suspend fun removeGoalOrReserve(fundId: String) = db.write {
        val fund = dao.getFundById(fundId)
        if (fund != null) {
            if (dao.countFundReferences(fundId) > 0) {
                dao.updateFund(fund.copy(isArchived = true))
            } else {
                dao.deleteFund(fundId)
            }
            plan.releaseAllocation(fund.subcategoryId, fund.monthlyContributionPaise)
        }
    }

    override suspend fun markGoalPaid(fundId: String, accountId: String?) = db.write {
        val fund = dao.getFundById(fundId)
        if (fund != null && findContribution(fundId) == null) {
            recordContribution(fundId, fund.monthlyContributionPaise, accountId ?: dao.defaultAccountId())
        }
    }

    override suspend fun markGoalUnpaid(fundId: String) = db.write {
        findContribution(fundId)?.let { ledger.deleteTransaction(it.id) }
        Unit
    }

    override suspend fun recordContribution(fundId: String, amountPaise: Long, accountId: String) =
        recordFundMovement(fundId, TransactionType.CONTRIBUTION, amountPaise, accountId) { "Contribution to ${it.name}" }

    override suspend fun recordWithdrawal(fundId: String, amountPaise: Long, accountId: String, reason: String) =
        recordFundMovement(fundId, TransactionType.WITHDRAWAL, amountPaise, accountId) { "Withdrawal: $reason" }

    private suspend fun recordFundMovement(
        fundId: String,
        type: TransactionType,
        amountPaise: Long,
        accountId: String,
        note: (FundProfileEntity) -> String
    ) = db.write {
        val fund = dao.getFundById(fundId)
        if (fund != null) {
            ledger.addTransaction(
                type = type,
                amountPaise = amountPaise,
                subcategoryId = fund.subcategoryId,
                accountId = accountId,
                note = note(fund)
            )
        }
    }

    private suspend fun findContribution(fundId: String): TransactionEntity? {
        val cycle = dao.getActiveCycleDirect() ?: return null
        return dao.getTransactionsForCycleDirect(cycle.id)
            .firstOrNull { it.type == TransactionType.CONTRIBUTION && it.fundId == fundId }
    }

    private fun requireNameAndAmount(name: String, monthlyAmountPaise: Long) {
        if (name.isBlank()) throw BudgetRuleException("Goal name cannot be blank.")
        if (monthlyAmountPaise <= 0) throw BudgetRuleException("Monthly amount must be greater than zero.")
    }
}
