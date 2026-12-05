package com.sourendu.arthly.model.repository

import androidx.room.withTransaction
import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.database.AdjustmentEntity
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.CategoryEntity
import com.sourendu.arthly.model.database.CycleCategoryBudgetEntity
import com.sourendu.arthly.model.database.CycleSubBudgetEntity
import com.sourendu.arthly.model.database.FundProfileEntity
import com.sourendu.arthly.model.database.PlanCategoryAllocationEntity
import com.sourendu.arthly.model.database.PlanSettingsEntity
import com.sourendu.arthly.model.database.PlanSubAllocationEntity
import com.sourendu.arthly.model.database.PlannedItemEntity
import com.sourendu.arthly.model.database.SpendAggregate
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.AllocationMode
import com.sourendu.arthly.model.domain.AllocationValidator
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.BudgetEngine
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.SubcategorySummary
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

private const val OTHER_NAME = "Other"
private const val BANK_ACCOUNT_ID = "acc_bank"

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class ArthlyRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val time: TimeProvider
) : ArthlyRepository {

    private val dao = db.dao()

    /** Every multi-row write goes through here: all of it lands, or none of it. */
    private suspend fun <T> write(block: suspend () -> T): T = db.withTransaction { block() }

    override fun isSetupCompleted(): Flow<Boolean> {
        return dao.getPlanSettings().map { it?.isSetupCompleted == true }.distinctUntilChanged()
    }

    override fun isAppLockEnabled(): Flow<Boolean> {
        return dao.getPlanSettings().map { it?.isAppLockEnabled == true }.distinctUntilChanged()
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) = write {
        val current = dao.getPlanSettingsDirect()
        if (current != null) dao.insertPlanSettings(current.copy(isAppLockEnabled = enabled))
    }

    override suspend fun ensureSeeded() = write {
        if (dao.getAllCategoriesDirect().isEmpty()) {
            // 1. Seed the 5 categories
            dao.insertCategories(
                CategoryKey.entries.mapIndexed { index, cat ->
                    CategoryEntity(
                        key = cat.name,
                        name = cat.displayName,
                        behaviour = cat.behaviour.name,
                        sortOrder = index + 1
                    )
                }
            )
        }

        // 2. Ensure each category has a visible default 'Other' subcategory and internal General holder
        val allSubs = dao.getAllSubcategoriesDirect()
        val missingSubs = mutableListOf<SubcategoryEntity>()
        CategoryKey.entries.forEach { cat ->
            if (allSubs.none { it.categoryKey == cat.name && it.isGeneral }) {
                missingSubs.add(SubcategoryEntity(UUID.randomUUID().toString(), cat.name, "General", isGeneral = true, sortOrder = 99))
            }
            if (allSubs.none { it.categoryKey == cat.name && it.name.equals(OTHER_NAME, ignoreCase = true) }) {
                missingSubs.add(SubcategoryEntity("sub_other_${cat.name.lowercase()}", cat.name, OTHER_NAME, isGeneral = false, isRecurring = true, sortOrder = 90))
            }
        }
        if (missingSubs.isNotEmpty()) {
            dao.insertSubcategories(missingSubs)
        }

        // 3. Seed starter accounts: Cash, UPI, Bank
        val allAccounts = dao.getAllAccountsDirect()
        listOf(
            AccountEntity("acc_cash", "Cash", AccountType.CASH.name),
            AccountEntity("acc_upi", "UPI", AccountType.UPI.name),
            AccountEntity(BANK_ACCOUNT_ID, "Bank Account", AccountType.BANK_ACCOUNT.name)
        ).forEach { acc ->
            if (allAccounts.none { it.name.equals(acc.name, ignoreCase = true) }) {
                dao.insertAccount(acc)
            }
        }
    }

    override suspend fun completeOnboarding(
        monthlySalaryPaise: Long,
        salaryDay: Int,
        customCategorySplitsBps: Map<CategoryKey, Int>?
    ) = write {
        ensureSeeded()

        // Save plan settings
        dao.insertPlanSettings(
            PlanSettingsEntity(
                id = 1,
                monthlySalaryPaise = monthlySalaryPaise,
                salaryDay = salaryDay,
                isSetupCompleted = true,
                isAppLockEnabled = false
            )
        )

        // Save category allocations (default 45/15/5/15/20 or custom)
        val splits = customCategorySplitsBps ?: CategoryKey.entries.associateWith { it.defaultSplitBps }
        dao.insertPlanCategoryAllocations(
            splits.map { (cat, bps) ->
                PlanCategoryAllocationEntity(cat.name, AllocationMode.PERCENT.name, bps.toLong())
            }
        )

        // Save subcategory allocations
        val subAllocations = dao.getAllSubcategoriesDirect().filter { !it.isArchived }.map { sub ->
            val rollover = when (sub.categoryKey) {
                CategoryKey.COMMITMENTS.name -> RolloverPolicy.CARRY_FORWARD.name
                CategoryKey.SAFETY_NET.name, CategoryKey.WEALTH_BUILDING.name -> RolloverPolicy.SWEEP_TO_FUND.name
                else -> RolloverPolicy.RESET.name
            }
            PlanSubAllocationEntity(
                subcategoryId = sub.id,
                categoryKey = sub.categoryKey,
                mode = AllocationMode.FIXED.name,
                value = 0L, // General gets remainder
                rolloverPolicy = rollover
            )
        }
        dao.insertPlanSubAllocations(subAllocations)

        // Automatically start first cycle
        creditSalary(monthlySalaryPaise)
        Unit
    }

    override suspend fun creditSalary(amountPaise: Long, dateMillis: Long?): String = write {
        if (amountPaise <= 0) throw BudgetRuleException("Salary must be greater than zero.")
        val creditDateMillis = dateMillis ?: time.nowMillis()
        ensureSeeded()

        // Close any active cycle and apply rollover
        closeCurrentCycle()

        // Ad-hoc subcategories live for one cycle only, unless a bill or goal depends on them.
        dao.getAllSubcategoriesDirect()
            .filter { !it.isArchived && !it.isGeneral && !it.isRecurring && !isUsedByBillOrFund(it.id) }
            .forEach { dao.updateSubcategory(it.copy(isArchived = true)) }

        // Calculate cycle window
        val cycleStart = creditDateMillis
        val cycleEnd = Calendar.getInstance().apply {
            timeInMillis = creditDateMillis
            add(Calendar.MONTH, 1)
        }.timeInMillis

        val cycleMonthFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())
        val cycleName = "${cycleMonthFormat.format(Date(cycleStart))} - ${cycleMonthFormat.format(Date(cycleEnd))}"

        val cycleId = UUID.randomUUID().toString()

        // 1. Calculate category allocations
        val planCatAllocations = dao.getPlanCategoryAllocationsDirect()
        val bpsList = CategoryKey.entries.map { cat ->
            planCatAllocations.firstOrNull { it.categoryKey == cat.name }?.value?.toInt() ?: cat.defaultSplitBps
        }
        val distributedPaise = BudgetEngine.distributeBasisPoints(amountPaise, bpsList)

        // The cycle row goes first: budgets and transactions reference it.
        dao.insertCycle(
            BudgetCycleEntity(
                id = cycleId,
                name = cycleName,
                startDateMillis = cycleStart,
                endDateMillis = cycleEnd,
                salaryIncomePaise = amountPaise,
                unallocatedPaise = amountPaise - distributedPaise.sum(),
                isClosed = false
            )
        )
        dao.insertCategoryBudgets(
            CategoryKey.entries.mapIndexed { index, cat ->
                CycleCategoryBudgetEntity(UUID.randomUUID().toString(), cycleId, cat.name, distributedPaise[index])
            }
        )

        // 2. Calculate subcategory allocations
        val allSubs = dao.getAllSubcategoriesDirect()
        val planSubAllocations = dao.getPlanSubAllocationsDirect().associateBy { it.subcategoryId }

        val subBudgets = mutableListOf<CycleSubBudgetEntity>()
        CategoryKey.entries.forEachIndexed { catIdx, cat ->
            val catSubs = allSubs.filter { it.categoryKey == cat.name && !it.isArchived }
            var assignedFixedSum = 0L
            catSubs.filter { !it.isGeneral }.forEach { sub ->
                val planSub = planSubAllocations[sub.id]
                val allocated = planSub?.value ?: 0L
                assignedFixedSum += allocated
                subBudgets.add(
                    CycleSubBudgetEntity(
                        id = UUID.randomUUID().toString(),
                        cycleId = cycleId,
                        subcategoryId = sub.id,
                        allocatedPaise = allocated,
                        rolloverPolicy = planSub?.rolloverPolicy ?: RolloverPolicy.RESET.name
                    )
                )
            }

            // General takes the remainder (Invariants 1 & 2)
            val generalAllocation = AllocationValidator.generalRemainder(cat, distributedPaise[catIdx], assignedFixedSum)
            catSubs.firstOrNull { it.isGeneral }?.let { general ->
                subBudgets.add(
                    CycleSubBudgetEntity(
                        id = UUID.randomUUID().toString(),
                        cycleId = cycleId,
                        subcategoryId = general.id,
                        allocatedPaise = generalAllocation,
                        rolloverPolicy = RolloverPolicy.RESET.name
                    )
                )
            }
        }
        dao.insertSubBudgets(subBudgets)

        // 3. Generate planned items for this cycle as UNPAID transactions
        val accountId = defaultAccountId()
        dao.getAllPlannedItemsDirect().forEach { item ->
            val dueMillis = dueDateIn(cycleStart, item.dueDayOfMonth)
            val existing = dao.getPlannedInstance(item.id, dueMillis)
            if (existing == null) {
                val sub = allSubs.firstOrNull { it.id == item.subcategoryId }
                dao.insertTransaction(
                    plannedInstance(item, cycleId, sub?.categoryKey ?: CategoryKey.COMMITMENTS.name, accountId, dueMillis)
                )
            } else if (existing.status == TransactionStatus.UNPAID.name) {
                // Still unpaid for this very due date: it moves into the new cycle instead of duplicating.
                dao.updateTransaction(existing.copy(cycleId = cycleId, isDeleted = false))
            }
        }

        // 4. Record salary income transaction (income belongs to no spending category)
        dao.insertTransaction(
            TransactionEntity(
                id = UUID.randomUUID().toString(),
                cycleId = cycleId,
                type = TransactionType.INCOME.name,
                status = TransactionStatus.PAID.name,
                amountPaise = amountPaise,
                dateMillis = creditDateMillis,
                subcategoryId = null,
                categoryKeySnapshot = null,
                accountId = if (dao.getAllAccountsDirect().any { it.id == BANK_ACCOUNT_ID }) BANK_ACCOUNT_ID else accountId,
                note = "Monthly Salary Credit",
                createdAtMillis = time.nowMillis(),
                kind = TransactionKind.SALARY.name
            )
        )

        cycleId
    }

    override suspend fun closeCurrentCycle() = write {
        val activeCycle = dao.getActiveCycleDirect()
        if (activeCycle != null) {
            dao.updateCycle(activeCycle.copy(isClosed = true, closedAtMillis = time.nowMillis()))
        }
    }

    // region Reading

    private data class CycleBudgets(
        val categories: List<CycleCategoryBudgetEntity>,
        val subs: List<CycleSubBudgetEntity>,
        val spend: List<SpendAggregate>
    )

    private data class Reference(
        val subcategories: List<SubcategoryEntity>,
        val funds: List<Pair<FundProfileEntity, Long>>,
        val accounts: List<AccountEntity>
    )

    private fun fundsWithBalances(): Flow<List<Pair<FundProfileEntity, Long>>> =
        combine(dao.getActiveFunds(), dao.getFundBalances()) { funds, balances ->
            val byId = balances.associate { it.id to it.balancePaise }
            funds.map { it to (byId[it.id] ?: it.openingBalancePaise) }
        }

    override fun getActiveCycleDashboard(): Flow<CycleDashboardState?> =
        dao.getActiveCycle().flatMapLatest { cycle ->
            if (cycle == null) {
                flowOf(null)
            } else {
                val budgets = combine(
                    dao.getCategoryBudgetsForCycle(cycle.id),
                    dao.getSubBudgetsForCycle(cycle.id),
                    dao.getSpendAggregates(cycle.id),
                    ::CycleBudgets
                )
                val reference = combine(
                    dao.getAllSubcategories(),
                    fundsWithBalances(),
                    dao.getAllAccounts(),
                    ::Reference
                )
                combine(budgets, reference, dao.getTransactionsForCycle(cycle.id)) { b, r, txs ->
                    buildDashboard(cycle, b, r, txs)
                }
            }
        }

    private fun buildDashboard(
        cycle: BudgetCycleEntity,
        budgets: CycleBudgets,
        reference: Reference,
        transactions: List<TransactionEntity>
    ): CycleDashboardState {
        val subsById = reference.subcategories.associateBy { it.id }
        val accountsById = reference.accounts.associateBy { it.id }
        val subBudgetsBySubId = budgets.subs.associateBy { it.subcategoryId }
        val spendByCategory = budgets.spend.groupBy { it.categoryKey }

        val categorySummaries = CategoryKey.entries.map { cat ->
            val catSpend = spendByCategory[cat.name].orEmpty()
            val spendBySub = catSpend.associateBy { it.subcategoryId }
            // Archived subcategories are hidden as rows but still count towards the category.
            val catBudgets = budgets.subs.filter { subsById[it.subcategoryId]?.categoryKey == cat.name }

            val subSummaries = reference.subcategories
                .filter { it.categoryKey == cat.name && !it.isArchived }
                .map { sub ->
                    val sBudget = subBudgetsBySubId[sub.id]
                    SubcategorySummary(
                        id = sub.id,
                        categoryKey = cat,
                        name = sub.name,
                        isGeneral = sub.isGeneral,
                        isRecurring = sub.isRecurring,
                        allocatedPaise = sBudget?.allocatedPaise ?: 0L,
                        carriedInPaise = sBudget?.carriedInPaise ?: 0L,
                        movedInPaise = sBudget?.movedInPaise ?: 0L,
                        movedOutPaise = sBudget?.movedOutPaise ?: 0L,
                        paidPaise = spendBySub[sub.id]?.paidPaise ?: 0L,
                        pendingPaise = spendBySub[sub.id]?.pendingPaise ?: 0L,
                        rolloverPolicy = RolloverPolicy.valueOf(sBudget?.rolloverPolicy ?: RolloverPolicy.RESET.name)
                    )
                }

            CategorySummary(
                key = cat,
                allocatedPaise = budgets.categories.firstOrNull { it.categoryKey == cat.name }?.allocatedPaise ?: 0L,
                carriedInPaise = catBudgets.sumOf { it.carriedInPaise },
                movedInPaise = catBudgets.sumOf { it.movedInPaise },
                movedOutPaise = catBudgets.sumOf { it.movedOutPaise },
                paidPaise = catSpend.sumOf { it.paidPaise },
                pendingPaise = catSpend.sumOf { it.pendingPaise },
                subcategories = subSummaries
            )
        }

        // Spend categories: Essentials, Lifestyle, Commitments
        val spendCategories = categorySummaries.filter { it.key.behaviour == CategoryBehaviour.SPEND }
        val totalSpendLeft = spendCategories.sumOf { it.leftPaise }
        val totalSpendPending = spendCategories.sumOf { it.pendingPaise }
        val totalSpendAvailable = spendCategories.sumOf { it.totalAvailablePaise }
        val totalSpendPaid = spendCategories.sumOf { it.paidPaise }

        val now = time.nowMillis()
        val totalDurationMs = max(1L, cycle.endDateMillis - cycle.startDateMillis)
        val totalDays = (totalDurationMs / DAY_MILLIS).toInt().coerceAtLeast(1)
        val remainingMs = max(0L, cycle.endDateMillis - now)
        val daysRemaining = (remainingMs / DAY_MILLIS).toInt().coerceAtLeast(1)

        val safePerDay = BudgetEngine.calculateSafePerDay(totalSpendLeft, daysRemaining)
        val pace = BudgetEngine.calculatePaceStatus(totalDays, daysRemaining, totalSpendAvailable, totalSpendPaid)

        // Upcoming bills (planned items / unpaid transactions)
        val upcomingBills = transactions
            .filter { it.subcategoryId != null && (it.plannedItemId != null || it.status == TransactionStatus.UNPAID.name) }
            .take(5)
            .map { tx ->
                val sub = subsById[tx.subcategoryId]
                val dueMillis = tx.dueDateMillis ?: tx.dateMillis
                BillItem(
                    id = tx.plannedItemId ?: tx.id,
                    name = tx.note.ifBlank { sub?.name ?: "Bill" },
                    amountPaise = tx.amountPaise,
                    subcategoryId = tx.subcategoryId.orEmpty(),
                    subcategoryName = sub?.name ?: "General",
                    categoryKey = tx.categoryKeySnapshot?.let(CategoryKey::fromKey) ?: CategoryKey.COMMITMENTS,
                    dueDateMillis = dueMillis,
                    dueDayOfMonth = Calendar.getInstance().apply { timeInMillis = dueMillis }.get(Calendar.DAY_OF_MONTH),
                    isPaid = tx.status == TransactionStatus.PAID.name,
                    isOverdue = tx.status == TransactionStatus.UNPAID.name && dueMillis < now,
                    transactionId = tx.id
                )
            }

        // Alerts
        val alerts = mutableListOf<String>()
        if (cycle.unallocatedPaise > 0) {
            alerts.add("Unallocated salary: ${Money.format(cycle.unallocatedPaise)} ready to be assigned.")
        }
        categorySummaries.forEach { cat ->
            if (cat.isOverspent) {
                alerts.add("${cat.key.displayName} is over budget by ${Money.format(cat.overspentPaise)}.")
            }
        }
        val overdueCount = upcomingBills.count { it.isOverdue }
        if (overdueCount > 0) {
            alerts.add("$overdueCount bill${if (overdueCount > 1) "s are" else " is"} overdue.")
        }

        return CycleDashboardState(
            cycleId = cycle.id,
            cycleName = cycle.name,
            startDateMillis = cycle.startDateMillis,
            endDateMillis = cycle.endDateMillis,
            daysRemaining = daysRemaining,
            totalDays = totalDays,
            salaryIncomePaise = cycle.salaryIncomePaise,
            unallocatedPaise = cycle.unallocatedPaise,
            totalSpendLeftPaise = totalSpendLeft,
            totalSpendPendingPaise = totalSpendPending,
            safePerDayPaise = safePerDay,
            paceStatus = pace,
            categories = categorySummaries,
            upcomingBills = upcomingBills,
            fundProfiles = fundSummaries(reference.funds, subsById, transactions),
            recentTransactions = transactions
                .filter { it.kind != TransactionKind.SALARY.name }
                .take(5)
                .map { it.toItem(subsById, accountsById) },
            alerts = alerts
        )
    }

    private fun fundSummaries(
        funds: List<Pair<FundProfileEntity, Long>>,
        subsById: Map<String, SubcategoryEntity>,
        cycleTransactions: List<TransactionEntity>
    ): List<FundSummary> = funds.map { (fund, balance) ->
        val contribution = cycleTransactions.firstOrNull {
            it.type == TransactionType.CONTRIBUTION.name && it.fundId == fund.id
        }
        FundSummary(
            id = fund.id,
            subcategoryId = fund.subcategoryId,
            name = fund.name,
            categoryKey = subsById[fund.subcategoryId]?.let { CategoryKey.fromKey(it.categoryKey) }
                ?: CategoryKey.SAFETY_NET,
            monthlyContributionPaise = fund.monthlyContributionPaise,
            currentBalancePaise = balance,
            targetAmountPaise = fund.targetAmountPaise,
            isPaidThisCycle = contribution?.status == TransactionStatus.PAID.name,
            transactionId = contribution?.id
        )
    }

    private fun TransactionEntity.toItem(
        subsById: Map<String, SubcategoryEntity>,
        accountsById: Map<String, AccountEntity>
    ) = TransactionItem(
        id = id,
        cycleId = cycleId,
        type = TransactionType.valueOf(type),
        status = TransactionStatus.valueOf(status),
        amountPaise = amountPaise,
        dateMillis = dateMillis,
        subcategoryId = subcategoryId,
        subcategoryName = subsById[subcategoryId]?.name
            ?: if (kind == TransactionKind.SALARY.name) "Salary" else "General",
        // The category recorded at the time, so later edits never rewrite history.
        categoryKey = categoryKeySnapshot?.let(CategoryKey::fromKey),
        accountId = accountId,
        accountName = accountsById[accountId]?.name ?: "Account",
        fundingSourceId = fundingSourceId,
        note = note,
        isFundFunded = fundingSourceId != null
    )

    override fun getAllTransactions(): Flow<List<TransactionItem>> =
        combine(dao.getAllTransactions(), dao.getAllSubcategories(), dao.getAllAccounts()) { txs, subs, accounts ->
            val subsById = subs.associateBy { it.id }
            val accountsById = accounts.associateBy { it.id }
            txs.map { it.toItem(subsById, accountsById) }
        }

    override fun getPlannedItems(): Flow<List<BillItem>> =
        combine(dao.getAllPlannedItems(), dao.getAllSubcategories(), dao.getAllTransactions()) { items, subs, txs ->
            val subsById = subs.associateBy { it.id }
            val instances = txs.filter { it.plannedItemId != null }.groupBy { it.plannedItemId }
            val now = time.nowMillis()
            items.map { item ->
                val sub = subsById[item.subcategoryId]
                val linkedTx = instances[item.id]?.firstOrNull()
                val isPaid = linkedTx?.status == TransactionStatus.PAID.name
                BillItem(
                    id = item.id,
                    name = item.name,
                    amountPaise = item.amountPaise,
                    subcategoryId = item.subcategoryId,
                    subcategoryName = sub?.name ?: "General",
                    categoryKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.COMMITMENTS,
                    dueDateMillis = linkedTx?.dueDateMillis ?: now,
                    dueDayOfMonth = item.dueDayOfMonth,
                    isPaid = isPaid,
                    isOverdue = !isPaid && (linkedTx?.dueDateMillis ?: now) < now,
                    transactionId = linkedTx?.id
                )
            }
        }

    override fun getFunds(): Flow<List<FundSummary>> =
        dao.getActiveCycle().flatMapLatest { cycle ->
            val cycleTransactions = if (cycle == null) flowOf(emptyList()) else dao.getTransactionsForCycle(cycle.id)
            combine(fundsWithBalances(), dao.getAllSubcategories(), cycleTransactions) { funds, subs, txs ->
                fundSummaries(funds, subs.associateBy { it.id }, txs)
            }
        }

    override fun getAccounts(): Flow<List<AccountEntity>> = dao.getAllAccounts()

    // endregion

    // region Ledger

    override suspend fun addTransaction(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String,
        accountId: String,
        status: TransactionStatus,
        dateMillis: Long?,
        note: String,
        fundingSourceId: String?,
        plannedItemId: String?
    ): String = write {
        if (amountPaise <= 0) throw BudgetRuleException("Amount must be greater than zero.")
        // A late salary never blocks logging: fall back to the latest cycle. Income is never invented.
        val cycle = dao.getActiveCycleDirect() ?: dao.getLatestCycleDirect()
            ?: throw BudgetRuleException("Credit your salary before recording transactions.")
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
            ?: throw BudgetRuleException("Pick a subcategory.")

        val movesFund = type == TransactionType.CONTRIBUTION || type == TransactionType.WITHDRAWAL
        val txId = UUID.randomUUID().toString()
        dao.insertTransaction(
            TransactionEntity(
                id = txId,
                cycleId = cycle.id,
                type = type.name,
                status = status.name,
                amountPaise = amountPaise,
                dateMillis = dateMillis ?: time.nowMillis(),
                subcategoryId = subcategoryId,
                categoryKeySnapshot = sub.categoryKey,
                accountId = accountId,
                fundingSourceId = fundingSourceId,
                plannedItemId = plannedItemId,
                note = note,
                createdAtMillis = time.nowMillis(),
                fundId = if (movesFund) dao.getFundBySubcategory(subcategoryId)?.id else null,
                kind = (if (plannedItemId != null) TransactionKind.PLANNED else TransactionKind.USER).name
            )
        )
        txId
    }

    override suspend fun deleteTransaction(id: String) {
        deleteTransactions(setOf(id))
    }

    override suspend fun deleteTransactions(ids: Set<String>): Set<String> = write {
        val deletable = ids.filter { id ->
            val tx = dao.getTransactionById(id)
            tx != null && !tx.isDeleted && tx.kind == TransactionKind.USER.name
        }
        // Chunked to stay under SQLite's bound-parameter limit.
        deletable.chunked(500).forEach { dao.setTransactionsDeleted(it, true) }
        deletable.toSet()
    }

    override suspend fun restoreTransactions(ids: Set<String>) = write {
        ids.chunked(500).forEach { dao.setTransactionsDeleted(it, false) }
    }

    override suspend fun moveMoney(
        fromSubcategoryId: String,
        toSubcategoryId: String,
        amountPaise: Long,
        reason: String
    ) = write {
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

    // endregion

    // region Bills

    private suspend fun defaultAccountId(): String =
        dao.getAllAccountsDirect().firstOrNull()?.id ?: BANK_ACCOUNT_ID

    /** The due day inside the cycle's start month, at the end of that day. */
    private fun dueDateIn(cycleStartMillis: Long, dueDayOfMonth: Int): Long =
        Calendar.getInstance().apply {
            timeInMillis = cycleStartMillis
            set(Calendar.DAY_OF_MONTH, dueDayOfMonth.coerceIn(1, getActualMaximum(Calendar.DAY_OF_MONTH)))
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis

    private fun plannedInstance(
        item: PlannedItemEntity,
        cycleId: String,
        categoryKey: String,
        accountId: String,
        dueMillis: Long
    ) = TransactionEntity(
        id = UUID.randomUUID().toString(),
        cycleId = cycleId,
        type = TransactionType.EXPENSE.name,
        status = TransactionStatus.UNPAID.name,
        amountPaise = item.amountPaise,
        dateMillis = dueMillis,
        subcategoryId = item.subcategoryId,
        categoryKeySnapshot = categoryKey,
        accountId = accountId,
        plannedItemId = item.id,
        dueDateMillis = dueMillis,
        note = item.name,
        createdAtMillis = time.nowMillis(),
        kind = TransactionKind.PLANNED.name
    )

    override suspend fun addPlannedItem(
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ): String = write {
        val item = PlannedItemEntity(
            id = UUID.randomUUID().toString(),
            name = name,
            amountPaise = amountPaise,
            subcategoryId = subcategoryId,
            dueDayOfMonth = dueDayOfMonth,
            isAutoDebit = isAutoDebit
        )
        dao.insertPlannedItem(item)

        // Also create the initial unpaid transaction in the active cycle
        val cycle = dao.getActiveCycleDirect()
        if (cycle != null) {
            val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
            dao.insertTransaction(
                plannedInstance(
                    item = item,
                    cycleId = cycle.id,
                    categoryKey = sub?.categoryKey ?: CategoryKey.COMMITMENTS.name,
                    accountId = defaultAccountId(),
                    dueMillis = dueDateIn(cycle.startDateMillis, dueDayOfMonth)
                )
            )
        }
        item.id
    }

    override suspend fun updatePlannedItem(
        id: String,
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ) = write {
        val existing = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id }
        if (existing != null) {
            dao.updatePlannedItem(
                existing.copy(
                    name = name,
                    amountPaise = amountPaise,
                    subcategoryId = subcategoryId,
                    dueDayOfMonth = dueDayOfMonth,
                    isAutoDebit = isAutoDebit
                )
            )

            // Only the unpaid instance follows the edit; a paid one records what really happened.
            val cycle = dao.getActiveCycleDirect()
            val unpaid = cycle?.let { c ->
                dao.getTransactionsForCycleDirect(c.id)
                    .firstOrNull { it.plannedItemId == id && it.status == TransactionStatus.UNPAID.name }
            }
            if (cycle != null && unpaid != null) {
                val dueMillis = dueDateIn(cycle.startDateMillis, dueDayOfMonth)
                val taken = dao.getPlannedInstance(id, dueMillis)?.let { it.id != unpaid.id } == true
                val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
                dao.updateTransaction(
                    unpaid.copy(
                        note = name,
                        amountPaise = amountPaise,
                        subcategoryId = subcategoryId,
                        categoryKeySnapshot = sub?.categoryKey ?: unpaid.categoryKeySnapshot,
                        dateMillis = if (taken) unpaid.dateMillis else dueMillis,
                        dueDateMillis = if (taken) unpaid.dueDateMillis else dueMillis
                    )
                )
            }
        }
    }

    private suspend fun findBillInstance(billId: String): TransactionEntity? {
        val cycle = dao.getActiveCycleDirect() ?: return null
        return dao.getTransactionsForCycleDirect(cycle.id)
            .firstOrNull { it.plannedItemId == billId || it.id == billId }
    }

    override suspend fun markBillPaid(billId: String, paidAmountPaise: Long?, accountId: String?) = write {
        val billTx = findBillInstance(billId)
        if (billTx != null && billTx.status != TransactionStatus.PAID.name) {
            dao.updateTransaction(
                billTx.copy(
                    status = TransactionStatus.PAID.name,
                    amountPaise = paidAmountPaise ?: billTx.amountPaise,
                    accountId = accountId ?: billTx.accountId,
                    dateMillis = time.nowMillis()
                )
            )
        }
    }

    override suspend fun markBillUnpaid(billId: String) = write {
        findBillInstance(billId)?.let {
            dao.updateTransaction(it.copy(status = TransactionStatus.UNPAID.name))
        }
        Unit
    }

    override suspend fun skipBill(billId: String) = write {
        findBillInstance(billId)?.let {
            dao.updateTransaction(it.copy(status = TransactionStatus.SKIPPED.name))
        }
        Unit
    }

    override suspend fun deletePlannedItem(id: String) = write {
        val item = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id }
        if (item != null) {
            dao.deactivatePlannedItem(id)
            findBillInstance(id)
                ?.takeIf { it.status == TransactionStatus.UNPAID.name }
                ?.let { dao.setTransactionsDeleted(listOf(it.id), true) }
            releaseAllocation(item.subcategoryId, item.amountPaise)
        }
    }

    override suspend fun addPlannedBillDirect(
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ): String = write {
        if (name.isBlank()) throw BudgetRuleException("Bill name cannot be blank.")
        if (amountPaise <= 0) throw BudgetRuleException("Amount must be greater than zero.")

        val existing = findActiveSubcategory(categoryKey, name)
        val subId = if (existing != null) {
            adoptSubcategory(existing, amountPaise, RolloverPolicy.CARRY_FORWARD)
        } else {
            addSubcategory(
                categoryKey = categoryKey,
                name = name,
                allocatedPaise = amountPaise,
                rolloverPolicy = RolloverPolicy.CARRY_FORWARD,
                isRecurring = true
            )
        }
        addPlannedItem(name = name.trim(), amountPaise = amountPaise, subcategoryId = subId, dueDayOfMonth = dueDayOfMonth)
    }

    override suspend fun updatePlannedBillDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ) = write {
        if (name.isBlank()) throw BudgetRuleException("Bill name cannot be blank.")
        if (amountPaise <= 0) throw BudgetRuleException("Amount must be greater than zero.")

        val item = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id }
        if (item != null) {
            reshapeSubcategory(item.subcategoryId, categoryKey, name, item.amountPaise, amountPaise)
            updatePlannedItem(id, name.trim(), amountPaise, item.subcategoryId, dueDayOfMonth, item.isAutoDebit)
        }
    }

    // endregion

    // region Subcategories and plan

    private suspend fun findActiveSubcategory(categoryKey: CategoryKey, name: String): SubcategoryEntity? =
        dao.getAllSubcategoriesDirect().firstOrNull {
            it.categoryKey == categoryKey.name && !it.isArchived && !it.isGeneral &&
                it.name.equals(name.trim(), ignoreCase = true)
        }

    private suspend fun activeSiblings(categoryKey: CategoryKey): List<SubcategoryEntity> =
        dao.getAllSubcategoriesDirect()
            .filter { it.categoryKey == categoryKey.name && !it.isArchived && !it.isGeneral }

    /** Category allocation minus everything the non-General subcategories claim. */
    private suspend fun generalRoom(cycleId: String, category: CategoryKey): Long? {
        val categoryPaise = dao.getCategoryBudgetsForCycleDirect(cycleId)
            .firstOrNull { it.categoryKey == category.name }?.allocatedPaise ?: return null
        val otherIds = dao.getAllSubcategoriesDirect()
            .filter { it.categoryKey == category.name && !it.isGeneral }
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
                    .first { it.categoryKey == category.name }.allocatedPaise
                AllocationValidator.generalRemainder(category, categoryPaise, categoryPaise - after)
            }
            val general = dao.getAllSubcategoriesDirect()
                .firstOrNull { it.categoryKey == category.name && it.isGeneral } ?: return@forEach
            val allocation = max(0L, after)
            val budget = dao.getSubBudget(cycle.id, general.id)
            if (budget != null) {
                dao.updateSubBudget(budget.copy(allocatedPaise = allocation))
            } else {
                dao.insertSubBudgets(
                    listOf(
                        CycleSubBudgetEntity(
                            id = UUID.randomUUID().toString(),
                            cycleId = cycle.id,
                            subcategoryId = general.id,
                            allocatedPaise = allocation,
                            rolloverPolicy = RolloverPolicy.RESET.name
                        )
                    )
                )
            }
        }
        return result
    }

    override suspend fun addSubcategory(
        categoryKey: CategoryKey,
        name: String,
        allocatedPaise: Long,
        rolloverPolicy: RolloverPolicy,
        isRecurring: Boolean
    ): String = write {
        if (allocatedPaise < 0) throw BudgetRuleException("Budget cannot be negative.")
        val siblings = activeSiblings(categoryKey)
        val validName = AllocationValidator.validSubcategoryName(name, siblings.map { it.name })
        AllocationValidator.requireRoomForSubcategory(siblings.size)

        val id = UUID.randomUUID().toString()
        keepingGeneralBalanced(listOf(categoryKey)) {
            dao.insertSubcategory(
                SubcategoryEntity(
                    id = id,
                    categoryKey = categoryKey.name,
                    name = validName,
                    isGeneral = false,
                    isRecurring = isRecurring,
                    sortOrder = (siblings.maxOfOrNull { it.sortOrder } ?: 0) + 1
                )
            )

            // Save plan allocation if recurring
            if (isRecurring) {
                dao.insertPlanSubAllocations(
                    listOf(
                        PlanSubAllocationEntity(
                            subcategoryId = id,
                            categoryKey = categoryKey.name,
                            mode = AllocationMode.FIXED.name,
                            value = allocatedPaise,
                            rolloverPolicy = rolloverPolicy.name
                        )
                    )
                )
            }

            dao.getActiveCycleDirect()?.let { cycle ->
                dao.insertSubBudgets(
                    listOf(
                        CycleSubBudgetEntity(
                            id = UUID.randomUUID().toString(),
                            cycleId = cycle.id,
                            subcategoryId = id,
                            allocatedPaise = allocatedPaise,
                            rolloverPolicy = rolloverPolicy.name
                        )
                    )
                )
            }
        }
        id
    }

    /**
     * A bill or goal joining an existing subcategory makes it permanent and adds its amount to
     * the budget, mirroring what [releaseAllocation] takes back. "Other" is shared and unchanged.
     */
    private suspend fun adoptSubcategory(
        sub: SubcategoryEntity,
        amountPaise: Long,
        rolloverPolicy: RolloverPolicy
    ): String {
        if (sub.name.equals(OTHER_NAME, ignoreCase = true)) return sub.id
        val category = CategoryKey.fromKey(sub.categoryKey)
        keepingGeneralBalanced(listOf(category)) {
            dao.updateSubcategory(sub.copy(isRecurring = true))
            if (dao.getPlanSubAllocationsDirect().none { it.subcategoryId == sub.id }) {
                dao.insertPlanSubAllocations(
                    listOf(
                        PlanSubAllocationEntity(
                            subcategoryId = sub.id,
                            categoryKey = category.name,
                            mode = AllocationMode.FIXED.name,
                            value = 0L,
                            rolloverPolicy = rolloverPolicy.name
                        )
                    )
                )
            }
            shiftAllocation(sub.id, amountPaise)
        }
        return sub.id
    }

    /**
     * Renames or moves the subcategory behind a bill or goal and shifts its budget by the change
     * in monthly amount. Past transactions keep the category they were recorded under.
     */
    private suspend fun reshapeSubcategory(
        subcategoryId: String,
        categoryKey: CategoryKey,
        name: String,
        oldAmountPaise: Long,
        newAmountPaise: Long
    ) {
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId } ?: return
        val oldCategory = CategoryKey.fromKey(sub.categoryKey)
        // The shared "Other" and General rows are never renamed or moved.
        val isShared = sub.isGeneral || sub.name.equals(OTHER_NAME, ignoreCase = true)

        keepingGeneralBalanced(setOf(oldCategory, categoryKey)) {
            if (!isShared) {
                val siblings = activeSiblings(categoryKey).filter { it.id != sub.id }
                val validName = AllocationValidator.validSubcategoryName(name, siblings.map { it.name })
                dao.updateSubcategory(sub.copy(name = validName, categoryKey = categoryKey.name))
                shiftAllocation(sub.id, newAmountPaise - oldAmountPaise)
                dao.getPlanSubAllocationsDirect().firstOrNull { it.subcategoryId == sub.id }?.let {
                    dao.insertPlanSubAllocations(listOf(it.copy(categoryKey = categoryKey.name)))
                }
            }
        }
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

    /** After a bill or goal goes away: retire its subcategory, or give back just its share. */
    private suspend fun releaseAllocation(subcategoryId: String, amountPaise: Long) {
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId } ?: return
        if (sub.isArchived || sub.isGeneral || sub.name.equals(OTHER_NAME, ignoreCase = true)) return
        if (isUsedByBillOrFund(sub.id)) {
            keepingGeneralBalanced(listOf(CategoryKey.fromKey(sub.categoryKey))) {
                shiftAllocation(sub.id, -amountPaise)
            }
        } else {
            removeSubcategory(sub.id)
        }
    }

    private suspend fun isUsedByBillOrFund(subcategoryId: String): Boolean =
        dao.getAllPlannedItemsDirect().any { it.subcategoryId == subcategoryId } ||
            dao.getFundBySubcategory(subcategoryId) != null

    /** Deletes an unused subcategory; archives one with history. Unspent money returns to General. */
    override suspend fun removeSubcategory(subcategoryId: String) = write {
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
        // General can never be deleted
        if (sub != null && !sub.isGeneral) {
            if (sub.name.equals(OTHER_NAME, ignoreCase = true)) {
                throw BudgetRuleException("\"$OTHER_NAME\" cannot be removed.")
            }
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
                keepingGeneralBalanced(listOf(CategoryKey.fromKey(sub.categoryKey))) {
                    cycle?.let { dao.deleteCycleSubBudget(it.id, sub.id) }
                    dao.deleteSubcategory(sub.id)
                }
            } else {
                dao.updateSubcategory(sub.copy(isArchived = true))
                if (cycle != null && budget != null) returnUnspentToGeneral(cycle.id, sub, budget)
            }
        }
    }

    private suspend fun returnUnspentToGeneral(cycleId: String, sub: SubcategoryEntity, budget: CycleSubBudgetEntity) {
        val general = dao.getAllSubcategoriesDirect()
            .firstOrNull { it.categoryKey == sub.categoryKey && it.isGeneral } ?: return
        val generalBudget = dao.getSubBudget(cycleId, general.id) ?: return
        val spent = dao.getTransactionsForCycleDirect(cycleId)
            .filter {
                it.subcategoryId == sub.id && it.categoryKeySnapshot == sub.categoryKey && it.fundingSourceId == null
            }
        val paid = spent.filter { it.status == TransactionStatus.PAID.name }.sumOf {
            when (it.type) {
                TransactionType.EXPENSE.name, TransactionType.CONTRIBUTION.name -> it.amountPaise
                TransactionType.REFUND.name -> -it.amountPaise
                else -> 0L
            }
        }
        val pending = spent.filter { it.status == TransactionStatus.UNPAID.name }.sumOf { it.amountPaise }
        val left = BudgetEngine.calculateLeft(
            budget.allocatedPaise, budget.carriedInPaise, budget.movedInPaise, budget.movedOutPaise, paid, pending
        )
        if (left > 0) {
            dao.updateSubBudget(budget.copy(movedOutPaise = budget.movedOutPaise + left))
            dao.updateSubBudget(generalBudget.copy(movedInPaise = generalBudget.movedInPaise + left))
            recordAdjustment(cycleId, sub.id, general.id, left, "Removed ${sub.name}")
        }
    }

    override suspend fun updatePlanCategorySplits(splitsBps: Map<CategoryKey, Int>) = write {
        if (splitsBps.values.sum() != BudgetEngine.TOTAL_BPS) {
            throw BudgetRuleException("Category allocations must sum to exactly 100%.")
        }
        dao.insertPlanCategoryAllocations(
            splitsBps.map { (cat, bps) ->
                PlanCategoryAllocationEntity(cat.name, AllocationMode.PERCENT.name, bps.toLong())
            }
        )

        // If an active cycle exists, redistribute cycle category allocations immediately
        val cycle = dao.getActiveCycleDirect()
        if (cycle != null) {
            val bpsList = CategoryKey.entries.map { splitsBps[it] ?: it.defaultSplitBps }
            val distributed = BudgetEngine.distributeBasisPoints(cycle.salaryIncomePaise, bpsList)
            keepingGeneralBalanced(CategoryKey.entries) {
                dao.insertCategoryBudgets(
                    CategoryKey.entries.mapIndexed { index, cat ->
                        CycleCategoryBudgetEntity(UUID.randomUUID().toString(), cycle.id, cat.name, distributed[index])
                    }
                )
            }
        }
    }

    // endregion

    // region Funds

    override suspend fun addGoalDirect(
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ): String = write {
        if (name.isBlank()) throw BudgetRuleException("Goal name cannot be blank.")
        if (monthlyAmountPaise <= 0) throw BudgetRuleException("Monthly amount must be greater than zero.")

        val existing = findActiveSubcategory(categoryKey, name)
        // One active fund per subcategory, so each contribution belongs to exactly one balance.
        if (existing != null && dao.getFundBySubcategory(existing.id) != null) {
            throw BudgetRuleException("A goal named \"${name.trim()}\" already exists.")
        }
        val subId = if (existing != null) {
            adoptSubcategory(existing, monthlyAmountPaise, RolloverPolicy.SWEEP_TO_FUND)
        } else {
            addSubcategory(
                categoryKey = categoryKey,
                name = name,
                allocatedPaise = monthlyAmountPaise,
                rolloverPolicy = RolloverPolicy.SWEEP_TO_FUND,
                isRecurring = true
            )
        }
        addGoalOrReserve(name.trim(), monthlyAmountPaise, targetAmountPaise, subId)
    }

    override suspend fun updateGoalDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ) = write {
        if (name.isBlank()) throw BudgetRuleException("Goal name cannot be blank.")
        if (monthlyAmountPaise <= 0) throw BudgetRuleException("Monthly amount must be greater than zero.")

        val fund = dao.getFundById(id)
        if (fund != null) {
            reshapeSubcategory(
                fund.subcategoryId, categoryKey, name, fund.monthlyContributionPaise, monthlyAmountPaise
            )
            dao.updateFund(
                fund.copy(
                    name = name.trim(),
                    categoryKey = categoryKey.name,
                    monthlyContributionPaise = monthlyAmountPaise,
                    targetAmountPaise = targetAmountPaise
                )
            )
        }
    }

    override suspend fun addGoalOrReserve(
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?,
        subcategoryId: String
    ): String = write {
        val id = UUID.randomUUID().toString()
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId }
            ?: throw BudgetRuleException("Pick a subcategory.")
        dao.insertFund(
            FundProfileEntity(
                id = id,
                subcategoryId = subcategoryId,
                name = name,
                categoryKey = sub.categoryKey,
                monthlyContributionPaise = monthlyAmountPaise,
                targetAmountPaise = targetAmountPaise
            )
        )
        id
    }

    override suspend fun removeGoalOrReserve(fundId: String) = write {
        val fund = dao.getFundById(fundId)
        if (fund != null) {
            if (dao.countFundReferences(fundId) > 0) {
                dao.updateFund(fund.copy(isArchived = true))
            } else {
                dao.deleteFund(fundId)
            }
            releaseAllocation(fund.subcategoryId, fund.monthlyContributionPaise)
        }
    }

    private suspend fun findContribution(fundId: String): TransactionEntity? {
        val cycle = dao.getActiveCycleDirect() ?: return null
        return dao.getTransactionsForCycleDirect(cycle.id)
            .firstOrNull { it.type == TransactionType.CONTRIBUTION.name && it.fundId == fundId }
    }

    override suspend fun markGoalPaid(fundId: String, accountId: String?) = write {
        val fund = dao.getFundById(fundId)
        if (fund != null && findContribution(fundId) == null) {
            recordContribution(fundId, fund.monthlyContributionPaise, accountId ?: defaultAccountId())
        }
    }

    override suspend fun markGoalUnpaid(fundId: String) = write {
        findContribution(fundId)?.let { deleteTransaction(it.id) }
        Unit
    }

    override suspend fun recordContribution(fundId: String, amountPaise: Long, accountId: String) = write {
        val fund = dao.getFundById(fundId)
        if (fund != null) {
            addTransaction(
                type = TransactionType.CONTRIBUTION,
                amountPaise = amountPaise,
                subcategoryId = fund.subcategoryId,
                accountId = accountId,
                note = "Contribution to ${fund.name}"
            )
        }
    }

    override suspend fun recordWithdrawal(
        fundId: String,
        amountPaise: Long,
        accountId: String,
        reason: String
    ) = write {
        val fund = dao.getFundById(fundId)
        if (fund != null) {
            addTransaction(
                type = TransactionType.WITHDRAWAL,
                amountPaise = amountPaise,
                subcategoryId = fund.subcategoryId,
                accountId = accountId,
                note = "Withdrawal: $reason"
            )
        }
    }

    // endregion

    override suspend fun addAccount(name: String, type: AccountType, initialBalancePaise: Long): String {
        val id = UUID.randomUUID().toString()
        dao.insertAccount(AccountEntity(id, name, type.name, initialBalancePaise))
        return id
    }

    override suspend fun exportTransactionsCsv(): String {
        val txs = dao.getAllTransactionsDirect()
        val subs = dao.getAllSubcategoriesDirect().associateBy { it.id }
        val accs = dao.getAllAccountsDirect().associateBy { it.id }

        val sb = StringBuilder()
        sb.append("Date,Type,Category,Subcategory,Amount (INR),Account,Status,Note\n")
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        txs.forEach { tx ->
            val rupees = tx.amountPaise.toDouble() / 100.0
            sb.append("${sdf.format(Date(tx.dateMillis))},")
            sb.append("${tx.type},")
            sb.append("${tx.categoryKeySnapshot.orEmpty()},")
            sb.append("\"${subs[tx.subcategoryId]?.name.orEmpty()}\",")
            sb.append("%.2f,".format(Locale.US, rupees))
            sb.append("\"${accs[tx.accountId]?.name ?: ""}\",")
            sb.append("${tx.status},")
            sb.append("\"${tx.note.replace("\"", "\"\"")}\"\n")
        }
        return sb.toString()
    }

    private companion object {
        const val DAY_MILLIS = 1000L * 60 * 60 * 24
    }
}
