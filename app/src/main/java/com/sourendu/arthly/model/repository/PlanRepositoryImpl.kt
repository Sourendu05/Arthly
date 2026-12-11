package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.AdjustmentEntity
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.CycleCategoryBudgetEntity
import com.sourendu.arthly.model.database.CycleSubBudgetEntity
import com.sourendu.arthly.model.database.PlanCategoryAllocationEntity
import com.sourendu.arthly.model.database.PlanSubAllocationEntity
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.domain.AllocationMode
import com.sourendu.arthly.model.domain.AllocationValidator
import com.sourendu.arthly.model.domain.BudgetEngine
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.PlanSummary
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.PlanRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/**
 * Subcategories, plan allocations and this cycle's budgets. They stay in one class because the
 * General remainder must be recalculated in exactly one place; bills and funds build on it.
 */
@Singleton
class PlanRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val time: TimeProvider
) : PlanRepository {

    private val dao = db.dao()

    override fun isSetupCompleted(): Flow<Boolean> =
        dao.getPlanSettings().map { it?.isSetupCompleted == true }.distinctUntilChanged()

    override suspend fun updateSalarySettings(monthlySalaryPaise: Long, salaryDay: Int) = db.write {
        if (monthlySalaryPaise <= 0) throw BudgetRuleException("Enter your monthly salary.")
        if (salaryDay !in 1..31) throw BudgetRuleException("The salary day must be between 1 and 31.")
        val current = dao.getPlanSettingsDirect() ?: throw BudgetRuleException("Finish setup first.")
        dao.insertPlanSettings(current.copy(monthlySalaryPaise = monthlySalaryPaise, salaryDay = salaryDay))
    }

    override suspend fun setSubcategoryBudget(subcategoryId: String, allocatedPaise: Long) = db.write {
        if (allocatedPaise < 0) throw BudgetRuleException("Budget cannot be negative.")
        val sub = findById(subcategoryId)?.takeIf { !it.isArchived }
            ?: throw BudgetRuleException("Pick a subcategory.")
        if (sub.isSharedBucket) throw BudgetRuleException("\"${sub.name}\" has no budget of its own.")

        keepingGeneralBalanced(listOf(sub.categoryKey)) {
            dao.getActiveCycleDirect()?.let { cycle ->
                val budget = dao.getSubBudget(cycle.id, sub.id)
                if (budget != null) dao.updateSubBudget(budget.copy(allocatedPaise = allocatedPaise))
                else insertSubBudget(cycle.id, sub.id, allocatedPaise, RolloverPolicy.RESET)
            }
            // For a goal, the budget is its monthly contribution; the two must not drift apart.
            if (allocatedPaise > 0) {
                dao.getFundBySubcategory(sub.id)?.let {
                    dao.updateFund(it.copy(monthlyContributionPaise = allocatedPaise))
                }
            }
            if (sub.isRecurring) {
                val planned = dao.getPlanSubAllocationsDirect().firstOrNull { it.subcategoryId == sub.id }
                if (planned == null) {
                    insertPlanSubAllocation(sub.id, sub.categoryKey, allocatedPaise, RolloverPolicy.RESET)
                } else {
                    dao.insertPlanSubAllocations(
                        listOf(planned.copy(mode = AllocationMode.FIXED, value = allocatedPaise))
                    )
                }
            }
        }
    }

    override fun getPlan(): Flow<PlanSummary?> =
        combine(dao.getPlanSettings(), dao.getPlanCategoryAllocations()) { settings, rows ->
            settings?.let {
                val byKey = rows.associateBy { row -> row.categoryKey }
                PlanSummary(
                    monthlySalaryPaise = it.monthlySalaryPaise,
                    salaryDay = it.salaryDay,
                    splitsBps = CategoryKey.entries.associateWith { category ->
                        val row = byKey[category]
                        when {
                            row == null -> category.defaultSplitBps
                            row.mode == AllocationMode.PERCENT -> row.value.toInt()
                            // A fixed amount, shown as the share of the planned salary it equals.
                            it.monthlySalaryPaise > 0 ->
                                (row.value * BudgetEngine.TOTAL_BPS / it.monthlySalaryPaise).toInt()
                            else -> 0
                        }
                    }
                )
            }
        }

    override suspend fun updatePlanCategorySplits(splitsBps: Map<CategoryKey, Int>, applyNow: Boolean) = db.write {
        if (splitsBps.values.sum() != BudgetEngine.TOTAL_BPS) {
            throw BudgetRuleException("Category allocations must sum to exactly 100%.")
        }
        dao.insertPlanCategoryAllocations(
            splitsBps.map { (category, bps) ->
                PlanCategoryAllocationEntity(category, AllocationMode.PERCENT, bps.toLong())
            }
        )

        // Plan edits apply from the next cycle unless the user asks to rewrite the open one too.
        val cycle = if (applyNow) dao.getActiveCycleDirect() else null
        if (cycle != null) {
            val bps = CategoryKey.entries.map { splitsBps[it] ?: it.defaultSplitBps }
            val distributed = BudgetEngine.distributeBasisPoints(cycle.salaryIncomePaise, bps)
            keepingGeneralBalanced(CategoryKey.entries) {
                dao.insertCategoryBudgets(
                    CategoryKey.entries.mapIndexed { index, category ->
                        CycleCategoryBudgetEntity(UUID.randomUUID().toString(), cycle.id, category, distributed[index])
                    }
                )
            }
        }
    }

    override suspend fun addSubcategory(
        categoryKey: CategoryKey,
        name: String,
        allocatedPaise: Long,
        rolloverPolicy: RolloverPolicy,
        isRecurring: Boolean
    ): String = db.write {
        if (allocatedPaise < 0) throw BudgetRuleException("Budget cannot be negative.")
        val siblings = activeSiblings(categoryKey)
        val validName = AllocationValidator.validSubcategoryName(name, siblings.map { it.name })
        AllocationValidator.requireRoomForSubcategory(siblings.size)

        val id = UUID.randomUUID().toString()
        keepingGeneralBalanced(listOf(categoryKey)) {
            dao.insertSubcategory(
                SubcategoryEntity(
                    id = id,
                    categoryKey = categoryKey,
                    name = validName,
                    isGeneral = false,
                    isRecurring = isRecurring,
                    sortOrder = (siblings.maxOfOrNull { it.sortOrder } ?: 0) + 1
                )
            )

            // Save plan allocation if recurring
            if (isRecurring) insertPlanSubAllocation(id, categoryKey, allocatedPaise, rolloverPolicy)

            dao.getActiveCycleDirect()?.let { cycle ->
                insertSubBudget(cycle.id, id, allocatedPaise, rolloverPolicy)
            }
        }
        id
    }

    override suspend fun removeSubcategory(subcategoryId: String) = db.write {
        val sub = findById(subcategoryId)
        // General can never be deleted
        if (sub != null && !sub.isGeneral) {
            if (sub.isSharedBucket) throw BudgetRuleException("\"$OTHER_NAME\" cannot be removed.")
            if (isUsedByBillOrFund(sub.id)) {
                throw BudgetRuleException("Delete the bill or goal linked to \"${sub.name}\" first.")
            }

            val cycle = dao.getActiveCycleDirect()
            val budget = cycle?.let { dao.getSubBudget(it.id, sub.id) }
            val hasMoves = budget != null &&
                (budget.carriedInPaise != 0L || budget.movedInPaise != 0L || budget.movedOutPaise != 0L)
            val hasHistory = hasMoves || dao.countSubcategoryReferences(sub.id) > 0

            dao.deletePlanSubAllocation(sub.id)
            if (!hasHistory) {
                keepingGeneralBalanced(listOf(sub.categoryKey)) {
                    cycle?.let { dao.deleteCycleSubBudget(it.id, sub.id) }
                    dao.deleteSubcategory(sub.id)
                }
            } else {
                dao.updateSubcategory(sub.copy(isArchived = true))
                if (cycle != null && budget != null) returnUnspentToGeneral(cycle.id, sub, budget)
            }
        }
    }

    override suspend fun moveMoney(
        fromSubcategoryId: String,
        toSubcategoryId: String,
        amountPaise: Long,
        reason: String
    ) = db.write {
        if (amountPaise <= 0) throw BudgetRuleException("Move amount must be greater than zero.")
        val cycle = dao.getActiveCycleDirect()
        if (cycle != null) {
            val from = dao.getSubBudget(cycle.id, fromSubcategoryId)
            val to = dao.getSubBudget(cycle.id, toSubcategoryId)
            // Moving only one side would create or destroy money.
            if (from == null || to == null) throw BudgetRuleException("Both subcategories need a budget in this cycle.")
            dao.updateSubBudget(from.copy(movedOutPaise = from.movedOutPaise + amountPaise))
            dao.updateSubBudget(to.copy(movedInPaise = to.movedInPaise + amountPaise))
            recordAdjustment(cycle.id, fromSubcategoryId, toSubcategoryId, amountPaise, reason)
        }
    }

    // region Shared with bills and funds. Callers are already inside a transaction.

    internal suspend fun findById(subcategoryId: String): SubcategoryEntity? =
        dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }

    /**
     * Renames or moves the subcategory behind a bill or goal and shifts its budget by the change
     * in monthly amount. Past transactions keep the category they were recorded under.
     */
    internal suspend fun reshapeSubcategory(
        subcategoryId: String,
        categoryKey: CategoryKey,
        name: String,
        oldAmountPaise: Long,
        newAmountPaise: Long
    ) {
        val sub = findById(subcategoryId) ?: return
        keepingGeneralBalanced(setOf(sub.categoryKey, categoryKey)) {
            // The shared "Other" and General rows are never renamed or moved.
            if (!sub.isSharedBucket) {
                val siblings = activeSiblings(categoryKey).filter { it.id != sub.id }
                val validName = AllocationValidator.validSubcategoryName(name, siblings.map { it.name })
                dao.updateSubcategory(sub.copy(name = validName, categoryKey = categoryKey))
                shiftAllocation(sub.id, newAmountPaise - oldAmountPaise)
                dao.getPlanSubAllocationsDirect().firstOrNull { it.subcategoryId == sub.id }?.let {
                    dao.insertPlanSubAllocations(listOf(it.copy(categoryKey = categoryKey)))
                }
            }
        }
    }

    /** After a bill or goal goes away: retire its subcategory, or give back just its share. */
    internal suspend fun releaseAllocation(subcategoryId: String, amountPaise: Long) {
        val sub = findById(subcategoryId) ?: return
        if (sub.isArchived || sub.isSharedBucket) return
        if (isUsedByBillOrFund(sub.id)) {
            keepingGeneralBalanced(listOf(sub.categoryKey)) { shiftAllocation(sub.id, -amountPaise) }
        } else {
            removeSubcategory(sub.id)
        }
    }

    // endregion

    private suspend fun activeSiblings(categoryKey: CategoryKey): List<SubcategoryEntity> =
        dao.getAllSubcategoriesDirect()
            .filter { it.categoryKey == categoryKey && !it.isArchived && !it.isGeneral }

    private suspend fun isUsedByBillOrFund(subcategoryId: String): Boolean =
        dao.getAllPlannedItemsDirect().any { it.subcategoryId == subcategoryId } ||
            dao.getFundBySubcategory(subcategoryId) != null

    /** Category allocation minus everything the non-General subcategories claim. */
    private suspend fun generalRoom(cycleId: String, category: CategoryKey): Long? {
        val categoryPaise = dao.getCategoryBudgetsForCycleDirect(cycleId)
            .firstOrNull { it.categoryKey == category }?.allocatedPaise ?: return null
        val otherIds = dao.getAllSubcategoriesDirect()
            .filter { it.categoryKey == category && !it.isGeneral }
            .map { it.id }.toSet()
        val others = dao.getSubBudgetsForCycleDirect(cycleId)
            .filter { it.subcategoryId in otherIds }
            .sumOf { it.allocatedPaise }
        return BudgetEngine.calculateGeneralAllocation(categoryPaise, others)
    }

    /**
     * The single place General is recalculated. Runs [change], then gives General whatever is left
     * in each category. A change that pushes a category over (or further over) is rejected, which
     * rolls back the whole transaction. Older over-allocated data can still be reduced.
     */
    private suspend fun <T> keepingGeneralBalanced(
        categories: Collection<CategoryKey>,
        change: suspend () -> T
    ): T {
        val cycle = dao.getActiveCycleDirect() ?: return change()
        val before = categories.associateWith { generalRoom(cycle.id, it) ?: 0L }
        val result = change()
        categories.forEach { category ->
            val after = generalRoom(cycle.id, category) ?: return@forEach
            if (after < 0 && after < minOf(before.getValue(category), 0L)) {
                val categoryPaise = dao.getCategoryBudgetsForCycleDirect(cycle.id)
                    .first { it.categoryKey == category }.allocatedPaise
                AllocationValidator.generalRemainder(category, categoryPaise, categoryPaise - after)
            }
            val general = dao.getAllSubcategoriesDirect()
                .firstOrNull { it.categoryKey == category && it.isGeneral } ?: return@forEach
            val allocation = max(0L, after)
            val budget = dao.getSubBudget(cycle.id, general.id)
            if (budget != null) {
                dao.updateSubBudget(budget.copy(allocatedPaise = allocation))
            } else {
                insertSubBudget(cycle.id, general.id, allocation, RolloverPolicy.RESET)
            }
        }
        return result
    }

    private suspend fun insertPlanSubAllocation(
        subcategoryId: String,
        categoryKey: CategoryKey,
        valuePaise: Long,
        rolloverPolicy: RolloverPolicy
    ) {
        dao.insertPlanSubAllocations(
            listOf(
                PlanSubAllocationEntity(
                    subcategoryId = subcategoryId,
                    categoryKey = categoryKey,
                    mode = AllocationMode.FIXED,
                    value = valuePaise,
                    rolloverPolicy = rolloverPolicy
                )
            )
        )
    }

    private suspend fun insertSubBudget(
        cycleId: String,
        subcategoryId: String,
        allocatedPaise: Long,
        rolloverPolicy: RolloverPolicy
    ) {
        dao.insertSubBudgets(
            listOf(
                CycleSubBudgetEntity(
                    id = UUID.randomUUID().toString(),
                    cycleId = cycleId,
                    subcategoryId = subcategoryId,
                    allocatedPaise = allocatedPaise,
                    rolloverPolicy = rolloverPolicy
                )
            )
        )
    }

    /** Changes both the current cycle's budget and the plan used for the next one. */
    private suspend fun shiftAllocation(subcategoryId: String, deltaPaise: Long) {
        dao.getActiveCycleDirect()?.let { cycle ->
            dao.getSubBudget(cycle.id, subcategoryId)?.let {
                dao.updateSubBudget(it.copy(allocatedPaise = max(0L, it.allocatedPaise + deltaPaise)))
            }
        }
        dao.getPlanSubAllocationsDirect().firstOrNull { it.subcategoryId == subcategoryId }?.let {
            dao.insertPlanSubAllocations(listOf(it.copy(value = max(0L, it.value + deltaPaise))))
        }
    }

    private suspend fun returnUnspentToGeneral(cycleId: String, sub: SubcategoryEntity, budget: CycleSubBudgetEntity) {
        val general = dao.getAllSubcategoriesDirect()
            .firstOrNull { it.categoryKey == sub.categoryKey && it.isGeneral } ?: return
        val generalBudget = dao.getSubBudget(cycleId, general.id) ?: return
        val spent = dao.getTransactionsForCycleDirect(cycleId).filter {
            it.subcategoryId == sub.id && it.categoryKeySnapshot == sub.categoryKey && it.fundingSourceId == null
        }
        val paid = spent.filter { it.status == TransactionStatus.PAID }.sumOf {
            when (it.type) {
                TransactionType.EXPENSE, TransactionType.CONTRIBUTION -> it.amountPaise
                TransactionType.REFUND -> -it.amountPaise
                else -> 0L
            }
        }
        val pending = spent.filter { it.status == TransactionStatus.UNPAID }.sumOf { it.amountPaise }
        val left = BudgetEngine.calculateLeft(
            budget.allocatedPaise, budget.carriedInPaise, budget.movedInPaise, budget.movedOutPaise, paid, pending
        )
        if (left > 0) {
            dao.updateSubBudget(budget.copy(movedOutPaise = budget.movedOutPaise + left))
            dao.updateSubBudget(generalBudget.copy(movedInPaise = generalBudget.movedInPaise + left))
            recordAdjustment(cycleId, sub.id, general.id, left, "Removed ${sub.name}")
        }
    }

    private suspend fun recordAdjustment(cycleId: String, fromId: String, toId: String, amountPaise: Long, reason: String) {
        dao.insertAdjustment(
            AdjustmentEntity(
                id = UUID.randomUUID().toString(),
                cycleId = cycleId,
                fromSubcategoryId = fromId,
                toSubcategoryId = toId,
                amountPaise = amountPaise,
                reason = reason,
                timestampMillis = time.nowMillis()
            )
        )
    }
}
