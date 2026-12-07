package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.CategoryEntity
import com.sourendu.arthly.model.database.PlanCategoryAllocationEntity
import com.sourendu.arthly.model.database.PlanSettingsEntity
import com.sourendu.arthly.model.database.PlanSubAllocationEntity
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.AllocationMode
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.DashboardCalculator
import com.sourendu.arthly.model.domain.DashboardInput
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.repository.CycleRepository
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
class CycleRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val time: TimeProvider
) : CycleRepository {

    private val dao = db.dao()
    private val creditEngine = CycleCreditEngine(dao, time)

    override suspend fun ensureSeeded() = db.write {
        if (dao.getAllCategoriesDirect().isEmpty()) {
            dao.insertCategories(
                CategoryKey.entries.mapIndexed { index, category ->
                    CategoryEntity(category, category.displayName, category.behaviour, sortOrder = index + 1)
                }
            )
        }

        // Each category has a visible default "Other" subcategory and an internal General holder.
        val subs = dao.getAllSubcategoriesDirect()
        val missing = mutableListOf<SubcategoryEntity>()
        CategoryKey.entries.forEach { category ->
            if (subs.none { it.categoryKey == category && it.isGeneral }) {
                missing += SubcategoryEntity(UUID.randomUUID().toString(), category, "General", isGeneral = true, sortOrder = 99)
            }
            if (subs.none { it.categoryKey == category && it.name.equals(OTHER_NAME, ignoreCase = true) }) {
                missing += SubcategoryEntity(
                    "sub_other_${category.name.lowercase()}", category, OTHER_NAME, isGeneral = false, sortOrder = 90
                )
            }
        }
        if (missing.isNotEmpty()) dao.insertSubcategories(missing)

        val accounts = dao.getAllAccountsDirect()
        listOf(
            AccountEntity("acc_cash", "Cash", AccountType.CASH),
            AccountEntity("acc_upi", "UPI", AccountType.UPI),
            AccountEntity(BANK_ACCOUNT_ID, "Bank Account", AccountType.BANK_ACCOUNT)
        ).forEach { account ->
            if (accounts.none { it.name.equals(account.name, ignoreCase = true) }) dao.insertAccount(account)
        }
    }

    override suspend fun completeOnboarding(
        monthlySalaryPaise: Long,
        salaryDay: Int,
        customCategorySplitsBps: Map<CategoryKey, Int>?,
        startDateMillis: Long?
    ) = db.write {
        if (monthlySalaryPaise <= 0) throw BudgetRuleException("Enter your monthly salary.")
        if (salaryDay !in 1..31) throw BudgetRuleException("The salary day must be between 1 and 31.")
        ensureSeeded()

        dao.insertPlanSettings(
            PlanSettingsEntity(
                monthlySalaryPaise = monthlySalaryPaise,
                salaryDay = salaryDay,
                isSetupCompleted = true
            )
        )

        // The starter 45/15/5/15/20 split, or a custom one.
        val splits = customCategorySplitsBps ?: CategoryKey.entries.associateWith { it.defaultSplitBps }
        dao.insertPlanCategoryAllocations(
            splits.map { (category, bps) ->
                PlanCategoryAllocationEntity(category, AllocationMode.PERCENT, bps.toLong())
            }
        )

        dao.insertPlanSubAllocations(
            dao.getAllSubcategoriesDirect().filter { !it.isArchived }.map { sub ->
                PlanSubAllocationEntity(
                    subcategoryId = sub.id,
                    categoryKey = sub.categoryKey,
                    mode = AllocationMode.FIXED,
                    value = 0L, // General gets the remainder
                    rolloverPolicy = defaultRollover(sub)
                )
            }
        )

        creditSalary(monthlySalaryPaise, startDateMillis)
        Unit
    }

    /** General and "Other" never carry anything: they have no budget of their own. */
    private fun defaultRollover(sub: SubcategoryEntity): RolloverPolicy = when {
        sub.isSharedBucket -> RolloverPolicy.RESET
        sub.categoryKey == CategoryKey.COMMITMENTS -> RolloverPolicy.CARRY_FORWARD
        sub.categoryKey == CategoryKey.SAFETY_NET ||
            sub.categoryKey == CategoryKey.WEALTH_BUILDING -> RolloverPolicy.SWEEP_TO_FUND
        else -> RolloverPolicy.RESET
    }

    override suspend fun previewSalaryCredit(amountPaise: Long, dateMillis: Long?): SalaryPreview =
        creditEngine.plan(amountPaise, dateMillis).preview

    override suspend fun creditSalary(
        amountPaise: Long,
        dateMillis: Long?,
        contributionFundIds: Set<String>
    ): String = db.write {
        ensureSeeded()
        creditEngine.credit(amountPaise, dateMillis, contributionFundIds)
    }

    override suspend fun undoSalaryCredit() = db.write { creditEngine.undo() }

    override fun getActiveCycleDashboard(): Flow<CycleDashboardState?> =
        dao.getActiveCycle().flatMapLatest { cycle ->
            if (cycle == null) flowOf(null) else dashboardOf(cycle)
        }

    private fun dashboardOf(cycle: BudgetCycleEntity): Flow<CycleDashboardState> {
        val budgets = combine(
            dao.getCategoryBudgetsForCycle(cycle.id),
            dao.getSubBudgetsForCycle(cycle.id),
            dao.getSpendAggregates(cycle.id)
        ) { categories, subs, spend -> Triple(categories, subs, spend) }
        val reference = combine(
            dao.getAllSubcategories(),
            dao.fundInfos(),
            dao.getAllAccounts()
        ) { subs, funds, accounts -> Triple(subs, funds, accounts) }

        return combine(budgets, reference, dao.getTransactionsForCycle(cycle.id)) { b, r, rows ->
            val (categoryBudgets, subBudgets, spend) = b
            val (subs, funds, accounts) = r
            val input = DashboardInput(
                cycle = cycle.toInfo(),
                categoryAllocations = categoryBudgets.associate { it.categoryKey to it.allocatedPaise },
                subBudgets = subBudgets.map { it.toDomain() },
                spend = spend.map { it.toDomain() },
                subcategories = subs.map { it.toInfo() },
                funds = funds,
                accounts = accounts.map { it.toDomain() },
                entries = rows.map { it.toEntry() }
            )
            DashboardCalculator.calculate(input, time.nowMillis(), time.zone())
        }
    }
}
