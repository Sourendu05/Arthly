package com.sourendu.arthly.model.domain

import java.time.ZoneId

/** Everything the dashboard is computed from, for one open cycle. */
data class DashboardInput(
    val cycle: CycleInfo,
    val categoryAllocations: Map<CategoryKey, Long>,
    val subBudgets: List<SubBudget>,
    val spend: List<Spend>,
    /** Includes archived subcategories, so history keeps its names. */
    val subcategories: List<SubcategoryInfo>,
    val funds: List<FundInfo>,
    val accounts: List<Account>,
    /** The cycle's live entries, newest first. */
    val entries: List<LedgerEntry>
)

/** Pure arithmetic from ledger inputs to what the screens show. */
object DashboardCalculator {

    private const val UPCOMING_BILLS = 3
    private const val RECENT_ENTRIES = 5

    fun calculate(input: DashboardInput, nowMillis: Long, zone: ZoneId): CycleDashboardState {
        val cycle = input.cycle
        val subsById = input.subcategories.associateBy { it.id }
        val accountsById = input.accounts.associateBy { it.id }
        val categories = categorySummaries(input)

        val spendCategories = categories.filter { it.key.behaviour == CategoryBehaviour.SPEND }
        val spendLeft = spendCategories.sumOf { it.leftPaise }

        val window = CycleWindow(
            LedgerDates.toLocalDate(cycle.startDateMillis, zone),
            LedgerDates.toLocalDate(cycle.endDateMillis, zone)
        )
        val today = LedgerDates.toLocalDate(nowMillis, zone)
        val daysRemaining = CyclePlanner.daysRemaining(today, window)
        // Null until the expected salary date; 0 on the day itself.
        val salaryOverdueDays = CyclePlanner.daysOverdue(today, window).takeIf { it >= 0 }

        // Only bills: a future-dated expense is unpaid too, but it is not something to "mark paid".
        val unpaid = input.entries.filter {
            it.kind == TransactionKind.PLANNED && it.status == TransactionStatus.UNPAID
        }
        // Derived, so deleting or restoring the entry needs no bookkeeping.
        val extraIncome = input.entries
            .filter {
                it.type == TransactionType.INCOME && it.kind != TransactionKind.SALARY &&
                    it.status == TransactionStatus.PAID
            }
            .sumOf { it.amountPaise }
        val unallocated = cycle.unallocatedPaise + extraIncome
        val upcoming = unpaid.sortedBy { it.dueOrDateMillis }
            .take(UPCOMING_BILLS)
            .map { billFrom(it, subsById, nowMillis, zone) }

        return CycleDashboardState(
            cycleId = cycle.id,
            cycleName = cycle.name,
            startDateMillis = cycle.startDateMillis,
            endDateMillis = cycle.endDateMillis,
            daysRemaining = daysRemaining,
            totalDays = window.lengthDays,
            salaryIncomePaise = cycle.salaryIncomePaise,
            unallocatedPaise = unallocated,
            extraIncomePaise = extraIncome,
            totalSpendLeftPaise = spendLeft,
            totalSpendPendingPaise = spendCategories.sumOf { it.pendingPaise },
            safePerDayPaise = BudgetEngine.calculateSafePerDay(spendLeft, daysRemaining),
            paceStatus = BudgetEngine.calculatePaceStatus(
                totalDays = window.lengthDays,
                daysRemaining = daysRemaining,
                totalAvailablePaise = spendCategories.sumOf { it.totalAvailablePaise },
                spentPaise = spendCategories.sumOf { it.paidPaise }
            ),
            categories = categories,
            upcomingBills = upcoming,
            fundProfiles = fundSummaries(input.funds, input.subcategories, input.entries),
            recentTransactions = input.entries
                // What has actually happened: bills and future entries still to come are not "recent".
                .filter { it.kind != TransactionKind.SALARY && it.status == TransactionStatus.PAID }
                .take(RECENT_ENTRIES)
                .map { transactionItem(it, subsById, accountsById) },
            alerts = alerts(
                unallocatedPaise = unallocated,
                categories = categories,
                salaryOverdueDays = salaryOverdueDays,
                overdueBills = unpaid.count { it.dueOrDateMillis < nowMillis }
            ),
            salaryOverdueDays = salaryOverdueDays,
            canUndoSalaryCredit = SalaryUndoRule.blockReason(cycle, input.entries, nowMillis) == null
        )
    }

    private fun categorySummaries(input: DashboardInput): List<CategorySummary> {
        val subsById = input.subcategories.associateBy { it.id }
        val budgetsBySub = input.subBudgets.associateBy { it.subcategoryId }
        val spendByCategory = input.spend.groupBy { it.categoryKey }

        return CategoryKey.entries.map { category ->
            val categorySpend = spendByCategory[category].orEmpty()
            val spendBySub = categorySpend.associateBy { it.subcategoryId }
            // Archived subcategories are hidden as rows but still count towards the category.
            val categoryBudgets = input.subBudgets.filter { subsById[it.subcategoryId]?.categoryKey == category }

            CategorySummary(
                key = category,
                allocatedPaise = input.categoryAllocations[category] ?: 0L,
                carriedInPaise = categoryBudgets.sumOf { it.carriedInPaise },
                movedInPaise = categoryBudgets.sumOf { it.movedInPaise },
                movedOutPaise = categoryBudgets.sumOf { it.movedOutPaise },
                paidPaise = categorySpend.sumOf { it.paidPaise },
                pendingPaise = categorySpend.sumOf { it.pendingPaise },
                subcategories = input.subcategories
                    .filter { it.categoryKey == category && !it.isArchived }
                    .map { sub ->
                        val budget = budgetsBySub[sub.id]
                        SubcategorySummary(
                            id = sub.id,
                            categoryKey = category,
                            name = sub.name,
                            isGeneral = sub.isGeneral,
                            isRecurring = sub.isRecurring,
                            allocatedPaise = budget?.allocatedPaise ?: 0L,
                            carriedInPaise = budget?.carriedInPaise ?: 0L,
                            movedInPaise = budget?.movedInPaise ?: 0L,
                            movedOutPaise = budget?.movedOutPaise ?: 0L,
                            paidPaise = spendBySub[sub.id]?.paidPaise ?: 0L,
                            pendingPaise = spendBySub[sub.id]?.pendingPaise ?: 0L,
                            rolloverPolicy = budget?.rolloverPolicy ?: RolloverPolicy.RESET
                        )
                    }
            )
        }
    }

    private fun alerts(
        unallocatedPaise: Long,
        categories: List<CategorySummary>,
        salaryOverdueDays: Int?,
        overdueBills: Int
    ): List<String> = buildList {
        if (salaryOverdueDays != null) {
            add(
                if (salaryOverdueDays == 0) "Your salary is due today. Credit it when it arrives."
                else "Your salary is $salaryOverdueDays day${if (salaryOverdueDays == 1) "" else "s"} late."
            )
        }
        if (unallocatedPaise > 0) {
            add("Unallocated money: ${Money.format(unallocatedPaise)} not in any budget.")
        }
        categories.filter { it.isOverspent }.forEach {
            add("${it.key.displayName} is over budget by ${Money.format(it.overspentPaise)}.")
        }
        // General and Other have no budget of their own, so being "over" there means nothing.
        categories.flatMap { it.subcategories }
            .filter { !it.isGeneral && it.totalAvailablePaise > 0 && it.isOverspent }
            .forEach { add("${it.name} is over budget by ${Money.format(it.overspentPaise)}.") }
        if (overdueBills > 0) {
            add("$overdueBills bill${if (overdueBills > 1) "s are" else " is"} overdue.")
        }
    }

    private fun billFrom(
        entry: LedgerEntry,
        subsById: Map<String, SubcategoryInfo>,
        nowMillis: Long,
        zone: ZoneId
    ): BillItem {
        val sub = subsById[entry.subcategoryId]
        return BillItem(
            id = entry.plannedItemId ?: entry.id,
            name = entry.note.ifBlank { sub?.name ?: "Bill" },
            amountPaise = entry.amountPaise,
            subcategoryId = entry.subcategoryId.orEmpty(),
            subcategoryName = sub?.name ?: "General",
            categoryKey = entry.categoryKey ?: CategoryKey.COMMITMENTS,
            dueDateMillis = entry.dueOrDateMillis,
            dueDayOfMonth = LedgerDates.toLocalDate(entry.dueOrDateMillis, zone).dayOfMonth,
            isPaid = entry.status == TransactionStatus.PAID,
            isOverdue = entry.status == TransactionStatus.UNPAID && entry.dueOrDateMillis < nowMillis,
            transactionId = entry.id
        )
    }

    /**
     * Each bill with the state of its instance in the open cycle: the oldest unpaid one, else the
     * latest paid. [cycleEntries] are empty when no cycle is open.
     */
    fun billStatuses(
        bills: List<PlannedBill>,
        subcategories: List<SubcategoryInfo>,
        cycleEntries: List<LedgerEntry>,
        nowMillis: Long
    ): List<BillItem> {
        val subsById = subcategories.associateBy { it.id }
        val instances = cycleEntries.filter { it.plannedItemId != null }
            .sortedBy { it.dueOrDateMillis }
            .groupBy { it.plannedItemId }
        return bills.map { bill ->
            val sub = subsById[bill.subcategoryId]
            val rows = instances[bill.id].orEmpty()
            val linked = rows.firstOrNull { it.status == TransactionStatus.UNPAID } ?: rows.lastOrNull()
            val isPaid = linked?.status == TransactionStatus.PAID
            val isSkipped = linked?.status == TransactionStatus.SKIPPED
            val due = linked?.dueDateMillis ?: nowMillis
            BillItem(
                id = bill.id,
                name = bill.name,
                amountPaise = bill.amountPaise,
                subcategoryId = bill.subcategoryId,
                subcategoryName = sub?.name ?: "General",
                categoryKey = sub?.categoryKey ?: CategoryKey.COMMITMENTS,
                dueDateMillis = due,
                dueDayOfMonth = bill.dueDayOfMonth,
                isPaid = isPaid,
                isOverdue = !isPaid && !isSkipped && due < nowMillis,
                transactionId = linked?.id,
                isSkipped = isSkipped
            )
        }
    }

    fun fundSummaries(
        funds: List<FundInfo>,
        subcategories: List<SubcategoryInfo>,
        cycleEntries: List<LedgerEntry>
    ): List<FundSummary> {
        val subsById = subcategories.associateBy { it.id }
        return funds.map { fund ->
            val contribution = cycleEntries.firstOrNull {
                it.type == TransactionType.CONTRIBUTION && it.fundId == fund.id
            }
            FundSummary(
                id = fund.id,
                subcategoryId = fund.subcategoryId,
                name = fund.name,
                categoryKey = subsById[fund.subcategoryId]?.categoryKey ?: CategoryKey.SAFETY_NET,
                monthlyContributionPaise = fund.monthlyContributionPaise,
                currentBalancePaise = fund.balancePaise,
                targetAmountPaise = fund.targetAmountPaise,
                isPaidThisCycle = contribution?.status == TransactionStatus.PAID,
                transactionId = contribution?.id
            )
        }
    }

    fun transactionItem(
        entry: LedgerEntry,
        subsById: Map<String, SubcategoryInfo>,
        accountsById: Map<String, Account>
    ) = TransactionItem(
        id = entry.id,
        cycleId = entry.cycleId,
        type = entry.type,
        status = entry.status,
        amountPaise = entry.amountPaise,
        dateMillis = entry.dateMillis,
        subcategoryId = entry.subcategoryId,
        subcategoryName = subsById[entry.subcategoryId]?.name
            ?: when {
                entry.kind == TransactionKind.SALARY -> "Salary"
                entry.type == TransactionType.INCOME -> "Income"
                else -> "General"
            },
        // The category recorded at the time, so later edits never rewrite history.
        categoryKey = entry.categoryKey,
        accountId = entry.accountId,
        accountName = accountsById[entry.accountId]?.name ?: "Account",
        fundingSourceId = entry.fundingSourceId,
        note = entry.note,
        isFundFunded = entry.fundingSourceId != null,
        kind = entry.kind,
        createdAtMillis = entry.createdAtMillis,
        fundId = entry.fundId
    )
}
