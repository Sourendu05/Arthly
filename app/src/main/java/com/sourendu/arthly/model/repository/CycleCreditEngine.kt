package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.ArthlyDao
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.CycleCategoryBudgetEntity
import com.sourendu.arthly.model.database.CycleSubBudgetEntity
import com.sourendu.arthly.model.database.PlannedItemEntity
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.AllocationMode
import com.sourendu.arthly.model.domain.AllocationValidator
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryAllocation
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CyclePlanner
import com.sourendu.arthly.model.domain.CycleWindow
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.PlanAllocator
import com.sourendu.arthly.model.domain.PlanInput
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.SalaryPreview
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Starting and undoing a salary cycle. Callers run these inside one database transaction, so a
 * credit lands completely or not at all. The preview and the credit share [plan], so what the
 * user is shown is what gets written.
 */
internal class CycleCreditEngine(
    private val dao: ArthlyDao,
    private val time: TimeProvider
) {

    internal class CreditPlan(
        val creditMillis: Long,
        val window: CycleWindow,
        val previous: BudgetCycleEntity?,
        val categoryPaise: List<Long>,
        val preview: SalaryPreview
    )

    private class Rollover(
        val carriedBySubcategory: Map<String, Long>,
        val sweeps: List<Pair<String, Long>>
    )

    suspend fun plan(amountPaise: Long, dateMillis: Long?): CreditPlan {
        val zone = time.zone()
        val now = time.nowMillis()
        val creditMillis = dateMillis ?: now
        val creditDate = LedgerDates.toLocalDate(creditMillis, zone)
        val today = LedgerDates.toLocalDate(now, zone)
        val settings = dao.getPlanSettingsDirect()
        val previous = dao.getActiveCycleDirect()
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy")

        if (amountPaise <= 0) errors += "Salary must be greater than zero."
        if (creditDate.isAfter(today)) errors += "The credit date can't be in the future."
        val previousStart = previous?.let { LedgerDates.toLocalDate(it.startDateMillis, zone) }
        if (previousStart != null && creditDate.isBefore(previousStart)) {
            errors += "The credit date is before the current cycle began on ${previousStart.format(dayFormat)}."
        }

        val window = CyclePlanner.windowFor(
            creditDate = creditDate,
            salaryDay = settings?.salaryDay ?: 1,
            isFirstCycle = dao.getLatestCycleDirect() == null
        )

        val planRows = dao.getPlanCategoryAllocationsDirect().associateBy { it.categoryKey }
        val inputs = CategoryKey.entries.map { cat ->
            planRows[cat.name]?.let { PlanInput(AllocationMode.valueOf(it.mode), it.value) }
                ?: PlanInput(AllocationMode.PERCENT, cat.defaultSplitBps.toLong())
        }
        val allocation = PlanAllocator.resolve(amountPaise.coerceAtLeast(0L), inputs)
        if (allocation.overAllocatedPaise > 0) {
            errors += "Your plan allocates ${Money.format(allocation.overAllocatedPaise)} more than this salary."
        }

        if (amountPaise > 0) {
            val subs = dao.getAllSubcategoriesDirect()
            val planSubs = dao.getPlanSubAllocationsDirect().associateBy { it.subcategoryId }
            CategoryKey.entries.forEachIndexed { index, cat ->
                val claimed = subs
                    .filter { it.categoryKey == cat.name && !it.isArchived && !it.isGeneral && survivesCredit(it.isRecurring, it.id) }
                    .sumOf { planSubs[it.id]?.value ?: 0L }
                val remainder = allocation.allocatedPaise[index] - claimed
                if (remainder < 0) {
                    errors += "${cat.displayName} bills and goals exceed its budget by " +
                        "${Money.format(-remainder)}. Lower one of them first."
                }
            }
        }

        if (previousStart != null) {
            val daysSince = ChronoUnit.DAYS.between(previousStart, creditDate)
            if (daysSince < CyclePlanner.DUPLICATE_CREDIT_DAYS) {
                val ago = if (daysSince == 0L) "today" else "$daysSince day${if (daysSince == 1L) "" else "s"} ago"
                warnings += "A salary was already credited $ago. This closes that cycle and starts a new one."
            }
            if (creditDate.isBefore(today)) {
                warnings += "Entries dated ${creditDate.format(dayFormat)} or later move into the new cycle."
            }
        }
        if (settings != null && amountPaise > 0 && settings.monthlySalaryPaise != amountPaise) {
            warnings += "This differs from your planned salary of ${Money.format(settings.monthlySalaryPaise)}. " +
                "Percent shares are rescaled; fixed amounts are not."
        }

        val preview = SalaryPreview(
            cycleName = window.displayName(),
            startMillis = window.startMillis(zone),
            endMillis = window.endMillis(zone),
            allocations = CategoryKey.entries.mapIndexed { i, cat -> CategoryAllocation(cat, allocation.allocatedPaise[i]) },
            unallocatedPaise = allocation.unallocatedPaise,
            errors = errors,
            warnings = warnings
        )
        return CreditPlan(creditMillis, window, previous, allocation.allocatedPaise, preview)
    }

    /** A one-off subcategory is retired at the next credit, unless a bill or goal depends on it. */
    private suspend fun survivesCredit(isRecurring: Boolean, subcategoryId: String): Boolean =
        isRecurring || isUsedByBillOrFund(subcategoryId)

    suspend fun isUsedByBillOrFund(subcategoryId: String): Boolean =
        dao.getAllPlannedItemsDirect().any { it.subcategoryId == subcategoryId } ||
            dao.getFundBySubcategory(subcategoryId) != null

    suspend fun defaultAccountId(): String = dao.getAllAccountsDirect().firstOrNull()?.id ?: BANK_ACCOUNT_ID

    suspend fun credit(amountPaise: Long, dateMillis: Long?, contributionFundIds: Set<String>): String {
        val plan = plan(amountPaise, dateMillis)
        plan.preview.errors.firstOrNull()?.let { throw BudgetRuleException(it) }

        val zone = time.zone()
        val now = time.nowMillis()
        val previous = plan.previous
        val newId = UUID.randomUUID().toString()
        val startMillis = plan.window.startMillis(zone)

        // 1. Close the old cycle and open the new one. Both rows exist before anything points at them.
        previous?.let { dao.updateCycle(it.copy(isClosed = true, closedAtMillis = now)) }
        dao.insertCycle(
            BudgetCycleEntity(
                id = newId,
                name = plan.preview.cycleName,
                startDateMillis = startMillis,
                endDateMillis = plan.window.endMillis(zone),
                salaryIncomePaise = amountPaise,
                unallocatedPaise = plan.preview.unallocatedPaise,
                previousCycleId = previous?.id
            )
        )

        // 2. Whatever now belongs to the new cycle moves before leftovers are worked out: entries
        // dated on or after its start (salary arriving late) and everything still unpaid.
        var rollover = Rollover(emptyMap(), emptyList())
        if (previous != null) {
            dao.moveRowsToCycle(previous.id, newId, startMillis)
            val previousStart = LedgerDates.toLocalDate(previous.startDateMillis, zone)
            // A credit on the very day the cycle began replaces it; nothing is left over from it.
            if (plan.window.start.isAfter(previousStart)) rollover = rolloverOf(previous)
        }

        // 3. One-off subcategories end with their cycle.
        dao.getAllSubcategoriesDirect()
            .filter { !it.isArchived && !it.isGeneral && !survivesCredit(it.isRecurring, it.id) }
            .forEach { dao.updateSubcategory(it.copy(isArchived = true, archivedByCreditOf = newId)) }

        // 4. Budgets: the user's plan, General takes the remainder, carry-forward adds on top.
        dao.insertCategoryBudgets(
            CategoryKey.entries.mapIndexed { i, cat ->
                CycleCategoryBudgetEntity(UUID.randomUUID().toString(), newId, cat.name, plan.categoryPaise[i])
            }
        )
        val subs = dao.getAllSubcategoriesDirect()
        val planSubs = dao.getPlanSubAllocationsDirect().associateBy { it.subcategoryId }
        val subBudgets = mutableListOf<CycleSubBudgetEntity>()
        CategoryKey.entries.forEachIndexed { index, cat ->
            val catSubs = subs.filter { it.categoryKey == cat.name && !it.isArchived }
            var claimed = 0L
            catSubs.filter { !it.isGeneral }.forEach { sub ->
                val planSub = planSubs[sub.id]
                val allocated = planSub?.value ?: 0L
                claimed += allocated
                subBudgets += CycleSubBudgetEntity(
                    id = UUID.randomUUID().toString(),
                    cycleId = newId,
                    subcategoryId = sub.id,
                    allocatedPaise = allocated,
                    carriedInPaise = rollover.carriedBySubcategory[sub.id] ?: 0L,
                    rolloverPolicy = if (isSharedBucket(sub)) RolloverPolicy.RESET.name
                    else planSub?.rolloverPolicy ?: RolloverPolicy.RESET.name
                )
            }
            catSubs.firstOrNull { it.isGeneral }?.let { general ->
                subBudgets += CycleSubBudgetEntity(
                    id = UUID.randomUUID().toString(),
                    cycleId = newId,
                    subcategoryId = general.id,
                    allocatedPaise = AllocationValidator.generalRemainder(cat, plan.categoryPaise[index], claimed),
                    rolloverPolicy = RolloverPolicy.RESET.name
                )
            }
        }
        dao.insertSubBudgets(subBudgets)

        // 5. A bill instance for every active item, due inside the cycle. One that already exists
        // for that due date (an unpaid one just moved over) is not duplicated.
        val account = defaultAccountId()
        val subsById = subs.associateBy { it.id }
        dao.getAllPlannedItemsDirect().forEach { item ->
            val sub = subsById[item.subcategoryId] ?: return@forEach
            val dueMillis = dueMillisIn(plan.window, item, zone)
            if (dao.getPlannedInstance(item.id, dueMillis) == null) {
                dao.insertTransaction(
                    TransactionEntity(
                        id = UUID.randomUUID().toString(),
                        cycleId = newId,
                        type = TransactionType.EXPENSE.name,
                        status = TransactionStatus.UNPAID.name,
                        amountPaise = item.amountPaise,
                        dateMillis = dueMillis,
                        subcategoryId = item.subcategoryId,
                        categoryKeySnapshot = sub.categoryKey,
                        accountId = account,
                        plannedItemId = item.id,
                        dueDateMillis = dueMillis,
                        note = item.name,
                        createdAtMillis = now,
                        kind = TransactionKind.PLANNED.name,
                        createdByCreditOf = newId
                    )
                )
            }
        }

        // 6. The salary itself, then the savings checklist at each fund's own monthly amount.
        val bank = dao.getAllAccountsDirect().firstOrNull { it.id == BANK_ACCOUNT_ID }?.id ?: account
        dao.insertTransaction(
            TransactionEntity(
                id = UUID.randomUUID().toString(),
                cycleId = newId,
                type = TransactionType.INCOME.name,
                status = TransactionStatus.PAID.name,
                amountPaise = amountPaise,
                dateMillis = plan.creditMillis,
                subcategoryId = null,
                categoryKeySnapshot = null,
                accountId = bank,
                note = "Monthly Salary Credit",
                createdAtMillis = now,
                kind = TransactionKind.SALARY.name,
                createdByCreditOf = newId
            )
        )
        contributionFundIds.forEach { fundId ->
            val fund = dao.getFundById(fundId)?.takeIf { !it.isArchived && it.monthlyContributionPaise > 0 } ?: return@forEach
            val sub = subsById[fund.subcategoryId] ?: return@forEach
            dao.insertTransaction(
                contribution(newId, fund.id, sub.id, sub.categoryKey, fund.monthlyContributionPaise, bank, plan.creditMillis,
                    "Contribution to ${fund.name}", now, TransactionKind.USER, newId)
            )
        }

        // 7. Leftovers swept into funds are recorded in the cycle they came from.
        previous?.let { closed ->
            rollover.sweeps.forEach { (fundId, amount) ->
                val fund = dao.getFundById(fundId) ?: return@forEach
                val sub = subsById[fund.subcategoryId] ?: return@forEach
                dao.insertTransaction(
                    contribution(closed.id, fund.id, sub.id, sub.categoryKey, amount, bank, plan.creditMillis,
                        "Swept into ${fund.name}", now, TransactionKind.ROLLOVER, newId)
                )
            }
        }
        return newId
    }

    /**
     * Reverses the open cycle's credit using the links it recorded, not timestamps: what it moved
     * goes back to the cycle it came from, what it created or archived is removed or restored, and
     * the cycle it closed reopens exactly as it was.
     */
    suspend fun undo() {
        val cycle = dao.getActiveCycleDirect() ?: throw BudgetRuleException("There is no open cycle to undo.")
        undoBlockReason(cycle, dao.getTransactionsForCycleDirect(cycle.id), time.nowMillis())
            ?.let { throw BudgetRuleException(it) }

        val previous = cycle.previousCycleId?.let { dao.getCycleById(it) }
        previous?.let { dao.returnMovedRows(cycle.id, it.id) }
        // The salary, bill instances and checklist in this cycle, and sweeps recorded in the old one.
        dao.deleteRowsCreatedByCredit(cycle.id)
        // Anything left was added and then deleted by the user in this cycle.
        dao.deleteTransactionsInCycle(cycle.id)
        dao.deleteAdjustmentsForCycle(cycle.id)
        dao.deleteSubBudgetsForCycle(cycle.id)
        dao.deleteCategoryBudgetsForCycle(cycle.id)
        dao.unarchiveSubcategoriesArchivedByCredit(cycle.id)
        previous?.let { dao.updateCycle(it.copy(isClosed = false, closedAtMillis = null)) }
        dao.deleteCycle(cycle.id)
    }

    private fun isSharedBucket(sub: SubcategoryEntity?): Boolean =
        sub != null && (sub.isGeneral || sub.name.equals(SHARED_OTHER_NAME, ignoreCase = true))

    private fun contribution(
        cycleId: String,
        fundId: String,
        subcategoryId: String,
        categoryKey: String,
        amountPaise: Long,
        accountId: String,
        dateMillis: Long,
        note: String,
        createdAtMillis: Long,
        kind: TransactionKind,
        creditOf: String
    ) = TransactionEntity(
        id = UUID.randomUUID().toString(),
        cycleId = cycleId,
        type = TransactionType.CONTRIBUTION.name,
        status = TransactionStatus.PAID.name,
        amountPaise = amountPaise,
        dateMillis = dateMillis,
        subcategoryId = subcategoryId,
        categoryKeySnapshot = categoryKey,
        accountId = accountId,
        note = note,
        createdAtMillis = createdAtMillis,
        fundId = fundId,
        kind = kind.name,
        createdByCreditOf = creditOf
    )

    private fun dueMillisIn(window: CycleWindow, item: PlannedItemEntity, zone: java.time.ZoneId): Long =
        LedgerDates.endOfDayMillis(CyclePlanner.dueDateWithin(window, item.dueDayOfMonth), zone)

    /**
     * What each subcategory has left once the cycle's money is settled. Unpaid bills are ignored:
     * they move into the next cycle and reserve their budget there again.
     */
    private suspend fun rolloverOf(closed: BudgetCycleEntity): Rollover {
        val paidBySub = dao.getSpendAggregatesDirect(closed.id)
            .groupBy { it.subcategoryId }
            .mapValues { (_, rows) -> rows.sumOf { it.paidPaise } }
        val planSubs = dao.getPlanSubAllocationsDirect().associateBy { it.subcategoryId }
        val subsById = dao.getAllSubcategoriesDirect().associateBy { it.id }
        val carried = mutableMapOf<String, Long>()
        val sweeps = mutableListOf<Pair<String, Long>>()

        dao.getSubBudgetsForCycleDirect(closed.id).forEach { budget ->
            val left = budget.allocatedPaise + budget.carriedInPaise + budget.movedInPaise -
                budget.movedOutPaise - (paidBySub[budget.subcategoryId] ?: 0L)
            // General and "Other" have no budget of their own: whatever is spent there is absorbed by
            // the category. Carrying their "leftover" would build a deficit that compounds each cycle.
            val policy = if (isSharedBucket(subsById[budget.subcategoryId])) {
                RolloverPolicy.RESET
            } else {
                RolloverPolicy.valueOf(budget.rolloverPolicy)
            }
            when (policy) {
                RolloverPolicy.RESET -> Unit
                RolloverPolicy.CARRY_FORWARD -> if (left != 0L) carried[budget.subcategoryId] = left
                // Only an explicitly linked fund is topped up; otherwise no money is invented.
                RolloverPolicy.SWEEP_TO_FUND -> {
                    val fundId = planSubs[budget.subcategoryId]?.linkedFundId
                    if (left > 0 && fundId != null) sweeps += fundId to left
                }
            }
        }
        return Rollover(carried, sweeps)
    }

    internal companion object {
        private const val BANK_ACCOUNT_ID = "acc_bank"
        private const val SHARED_OTHER_NAME = "Other"
        private const val UNDO_WINDOW_MILLIS = 24L * 60 * 60 * 1000

        /**
         * Why a credit can't be undone, or null if it can: only for 24 hours, and only while the
         * cycle holds nothing the user did. Rows the credit itself made or moved don't count; paying
         * a bill does. [rows] are the cycle's live (not deleted) transactions.
         */
        fun undoBlockReason(cycle: BudgetCycleEntity, rows: List<TransactionEntity>, nowMillis: Long): String? {
            if (cycle.isClosed) return "Only the current cycle's salary credit can be undone."
            val salary = rows.firstOrNull { it.kind == TransactionKind.SALARY.name && it.createdByCreditOf == cycle.id }
                ?: return "This cycle wasn't started by a salary credit."
            if (nowMillis - salary.createdAtMillis > UNDO_WINDOW_MILLIS) {
                return "A salary credit can only be undone within 24 hours."
            }
            val userActivity = rows.any { row ->
                val madeByCredit = row.createdByCreditOf == cycle.id
                val carriedOver = row.movedFromCycleId != null
                (!madeByCredit && !carriedOver) ||
                    (row.kind == TransactionKind.PLANNED.name && row.status != TransactionStatus.UNPAID.name)
            }
            return if (userActivity) "This cycle already has transactions, so the credit can't be undone." else null
        }
    }
}
