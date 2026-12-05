package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.AccountEntity
import com.sourendu.arthly.model.database.AdjustmentEntity
import com.sourendu.arthly.model.database.ArthlyDao
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.CategoryEntity
import com.sourendu.arthly.model.database.CycleCategoryBudgetEntity
import com.sourendu.arthly.model.database.CycleSubBudgetEntity
import com.sourendu.arthly.model.database.FundProfileEntity
import com.sourendu.arthly.model.database.PlanCategoryAllocationEntity
import com.sourendu.arthly.model.database.PlanSettingsEntity
import com.sourendu.arthly.model.database.PlanSubAllocationEntity
import com.sourendu.arthly.model.database.PlannedItemEntity
import com.sourendu.arthly.model.database.SubcategoryEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.AllocationMode
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.BudgetEngine
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CategorySummary
import com.sourendu.arthly.model.domain.CycleDashboardState
import com.sourendu.arthly.model.domain.FundSummary
import com.sourendu.arthly.model.domain.Money
import com.sourendu.arthly.model.domain.PaceStatus
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.SubcategorySummary
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionItem
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

@Singleton
class ArthlyRepositoryImpl @Inject constructor(
    private val dao: ArthlyDao,
    private val time: TimeProvider
) : ArthlyRepository {

    override fun isSetupCompleted(): Flow<Boolean> {
        return dao.getPlanSettings().map { it?.isSetupCompleted == true }.distinctUntilChanged()
    }

    override fun isAppLockEnabled(): Flow<Boolean> {
        return dao.getPlanSettings().map { it?.isAppLockEnabled == true }.distinctUntilChanged()
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) {
        val current = dao.getPlanSettingsDirect() ?: return
        dao.insertPlanSettings(current.copy(isAppLockEnabled = enabled))
    }

    override suspend fun ensureSeeded() {
        val categories = dao.getAllCategoriesDirect()
        if (categories.isEmpty()) {
            // 1. Seed the 5 categories
            val seededCategories = CategoryKey.entries.mapIndexed { index, cat ->
                CategoryEntity(
                    key = cat.name,
                    name = cat.displayName,
                    behaviour = cat.behaviour.name,
                    sortOrder = index + 1
                )
            }
            dao.insertCategories(seededCategories)
        }

        // 2. Ensure each category has a visible default 'Other' subcategory and internal General holder
        val allSubs = dao.getAllSubcategoriesDirect()
        val missingSubs = mutableListOf<SubcategoryEntity>()
        CategoryKey.entries.forEach { cat ->
            if (allSubs.none { it.categoryKey == cat.name && it.isGeneral }) {
                missingSubs.add(SubcategoryEntity(UUID.randomUUID().toString(), cat.name, "General", isGeneral = true, sortOrder = 99))
            }
            if (allSubs.none { it.categoryKey == cat.name && it.name.equals("Other", ignoreCase = true) }) {
                missingSubs.add(SubcategoryEntity("sub_other_${cat.name.lowercase()}", cat.name, "Other", isGeneral = false, isRecurring = true, sortOrder = 90))
            }
        }
        if (missingSubs.isNotEmpty()) {
            dao.insertSubcategories(missingSubs)
        }

        // 3. Seed starter accounts: Cash, UPI, Bank
        val allAccounts = dao.getAllAccountsDirect()
        val requiredAccounts = listOf(
            AccountEntity("acc_cash", "Cash", AccountType.CASH.name, balancePaise = 0L),
            AccountEntity("acc_upi", "UPI", AccountType.UPI.name, balancePaise = 0L),
            AccountEntity("acc_bank", "Bank Account", AccountType.BANK_ACCOUNT.name, balancePaise = 0L)
        )
        requiredAccounts.forEach { acc ->
            if (allAccounts.none { it.name.equals(acc.name, ignoreCase = true) }) {
                dao.insertAccount(acc)
            }
        }
    }

    override suspend fun completeOnboarding(
        monthlySalaryPaise: Long,
        salaryDay: Int,
        customCategorySplitsBps: Map<CategoryKey, Int>?
    ) {
        ensureSeeded()

        // Save plan settings
        val settings = PlanSettingsEntity(
            id = 1,
            monthlySalaryPaise = monthlySalaryPaise,
            salaryDay = salaryDay,
            isSetupCompleted = true,
            isAppLockEnabled = false
        )
        dao.insertPlanSettings(settings)

        // Save category allocations (default 45/15/5/15/20 or custom)
        val splits = customCategorySplitsBps ?: CategoryKey.entries.associateWith { it.defaultSplitBps }
        val planAllocations = splits.map { (cat, bps) ->
            PlanCategoryAllocationEntity(
                categoryKey = cat.name,
                mode = AllocationMode.PERCENT.name,
                value = bps.toLong()
            )
        }
        dao.insertPlanCategoryAllocations(planAllocations)

        // Save subcategory allocations
        val allSubs = dao.getAllSubcategoriesDirect()
        val subAllocations = allSubs.map { sub ->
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
    }

    override suspend fun creditSalary(amountPaise: Long, dateMillis: Long?): String {
        val creditDateMillis = dateMillis ?: time.nowMillis()
        ensureSeeded()
        val planSettings = dao.getPlanSettingsDirect() ?: PlanSettingsEntity(
            monthlySalaryPaise = amountPaise,
            salaryDay = 1,
            isSetupCompleted = true
        )

        // Close any active cycle and apply rollover
        closeCurrentCycle()

        // Calculate cycle window
        val cal = Calendar.getInstance().apply { timeInMillis = creditDateMillis }
        val cycleStart = cal.timeInMillis
        val cycleCal = Calendar.getInstance().apply {
            timeInMillis = creditDateMillis
            add(Calendar.MONTH, 1)
        }
        val cycleEnd = cycleCal.timeInMillis

        val cycleMonthFormat = SimpleDateFormat("MMM yyyy", Locale.getDefault())
        val cycleName = "${cycleMonthFormat.format(Date(cycleStart))} - ${cycleMonthFormat.format(Date(cycleEnd))}"

        val cycleId = UUID.randomUUID().toString()

        // 1. Calculate category allocations
        val planCatAllocations = dao.getPlanCategoryAllocationsDirect().ifEmpty {
            CategoryKey.entries.map {
                PlanCategoryAllocationEntity(it.name, AllocationMode.PERCENT.name, it.defaultSplitBps.toLong())
            }
        }

        val bpsList = CategoryKey.entries.map { cat ->
            planCatAllocations.firstOrNull { it.categoryKey == cat.name }?.value?.toInt() ?: cat.defaultSplitBps
        }
        val distributedPaise = BudgetEngine.distributeBasisPoints(amountPaise, bpsList)

        val categoryBudgets = CategoryKey.entries.mapIndexed { index, cat ->
            CycleCategoryBudgetEntity(
                id = UUID.randomUUID().toString(),
                cycleId = cycleId,
                categoryKey = cat.name,
                allocatedPaise = distributedPaise[index]
            )
        }
        dao.insertCategoryBudgets(categoryBudgets)

        val unallocatedPaise = amountPaise - categoryBudgets.sumOf { it.allocatedPaise }

        // Insert cycle entity
        val cycle = BudgetCycleEntity(
            id = cycleId,
            name = cycleName,
            startDateMillis = cycleStart,
            endDateMillis = cycleEnd,
            salaryIncomePaise = amountPaise,
            unallocatedPaise = unallocatedPaise,
            isClosed = false
        )
        dao.insertCycle(cycle)

        // 2. Calculate subcategory allocations
        val allSubs = dao.getAllSubcategoriesDirect()
        val planSubAllocations = dao.getPlanSubAllocationsDirect()

        val subBudgets = mutableListOf<CycleSubBudgetEntity>()
        CategoryKey.entries.forEachIndexed { catIdx, cat ->
            val catAllocation = distributedPaise[catIdx]
            val catSubs = allSubs.filter { it.categoryKey == cat.name }
            // Only recurring subcategories persist across monthly cycles (Requirement 11)
            val specificSubs = catSubs.filter { !it.isGeneral && it.isRecurring }
            val generalSub = catSubs.firstOrNull { it.isGeneral }

            var assignedFixedSum = 0L
            specificSubs.forEach { sub ->
                val planSub = planSubAllocations.firstOrNull { it.subcategoryId == sub.id }
                val allocated = planSub?.value ?: 0L
                assignedFixedSum += allocated
                val rollover = planSub?.rolloverPolicy ?: RolloverPolicy.RESET.name
                subBudgets.add(
                    CycleSubBudgetEntity(
                        id = UUID.randomUUID().toString(),
                        cycleId = cycleId,
                        subcategoryId = sub.id,
                        allocatedPaise = allocated,
                        rolloverPolicy = rollover
                    )
                )
            }

            // General takes the remainder (Invariants 1 & 2)
            if (generalSub != null) {
                val generalAllocation = max(0L, catAllocation - assignedFixedSum)
                subBudgets.add(
                    CycleSubBudgetEntity(
                        id = UUID.randomUUID().toString(),
                        cycleId = cycleId,
                        subcategoryId = generalSub.id,
                        allocatedPaise = generalAllocation,
                        rolloverPolicy = RolloverPolicy.RESET.name
                    )
                )
            }
        }
        dao.insertSubBudgets(subBudgets)

        // 3. Generate planned items for this cycle as UNPAID transactions
        val plannedItems = dao.getAllPlannedItemsDirect()
        val primaryAccount = dao.getAllAccountsDirect().firstOrNull()
        plannedItems.forEach { item ->
            val dueCal = Calendar.getInstance().apply {
                timeInMillis = cycleStart
                set(Calendar.DAY_OF_MONTH, item.dueDayOfMonth.coerceIn(1, getActualMaximum(Calendar.DAY_OF_MONTH)))
            }
            val sub = allSubs.firstOrNull { it.id == item.subcategoryId }
            val tx = TransactionEntity(
                id = UUID.randomUUID().toString(),
                cycleId = cycleId,
                type = TransactionType.EXPENSE.name,
                status = TransactionStatus.UNPAID.name,
                amountPaise = item.amountPaise,
                dateMillis = dueCal.timeInMillis,
                subcategoryId = item.subcategoryId,
                categoryKeySnapshot = sub?.categoryKey ?: CategoryKey.COMMITMENTS.name,
                accountId = primaryAccount?.id ?: "acc_bank",
                plannedItemId = item.id,
                dueDateMillis = dueCal.timeInMillis,
                note = item.name,
                createdAtMillis = time.nowMillis()
            )
            dao.insertTransaction(tx)
        }

        // 4. Record salary income transaction
        val incomeTx = TransactionEntity(
            id = UUID.randomUUID().toString(),
            cycleId = cycleId,
            type = TransactionType.INCOME.name,
            status = TransactionStatus.PAID.name,
            amountPaise = amountPaise,
            dateMillis = creditDateMillis,
            subcategoryId = allSubs.firstOrNull { it.isGeneral && it.categoryKey == CategoryKey.ESSENTIALS.name }?.id ?: allSubs.first().id,
            categoryKeySnapshot = CategoryKey.ESSENTIALS.name,
            accountId = primaryAccount?.id ?: "acc_bank",
            note = "Monthly Salary Credit",
            createdAtMillis = time.nowMillis()
        )
        dao.insertTransaction(incomeTx)

        return cycleId
    }

    override suspend fun closeCurrentCycle() {
        val activeCycle = dao.getActiveCycleDirect() ?: return
        dao.updateCycle(
            activeCycle.copy(
                isClosed = true,
                closedAtMillis = time.nowMillis()
            )
        )
    }

    private data class DashboardContext(
        val activeCycle: BudgetCycleEntity?,
        val subcategories: List<SubcategoryEntity>,
        val funds: List<FundProfileEntity>,
        val accounts: List<AccountEntity>
    )

    override fun getActiveCycleDashboard(): Flow<CycleDashboardState?> {
        val baseStateFlow = combine(
            dao.getActiveCycle(),
            dao.getAllActiveSubcategories(),
            dao.getAllFunds(),
            dao.getAllAccounts()
        ) { activeCycle, subcategories, funds, accounts ->
            DashboardContext(activeCycle, subcategories, funds, accounts)
        }

        return combine(
            baseStateFlow,
            dao.getAllTransactionsFlow()
        ) { base, allTxs ->
            val activeCycle = base.activeCycle ?: return@combine null
            val subcategories = base.subcategories
            val funds = base.funds
            val accounts = base.accounts

            val cycleId = activeCycle.id
            val categoryBudgets = dao.getCategoryBudgetsForCycleDirect(cycleId)
            val subBudgets = dao.getSubBudgetsForCycleDirect(cycleId)
            val transactions = allTxs.filter { it.cycleId == cycleId }

            // Calculate category & subcategory summaries
            val categorySummaries = CategoryKey.entries.map { cat ->
                val catBudget = categoryBudgets.firstOrNull { it.categoryKey == cat.name }
                val catSubs = subcategories.filter { it.categoryKey == cat.name }

                val subSummaries = catSubs.map { sub ->
                    val sBudget = subBudgets.firstOrNull { it.subcategoryId == sub.id }
                    val subTxs = transactions.filter { it.subcategoryId == sub.id && it.fundingSourceId == null }

                    val paid = subTxs.filter { it.status == TransactionStatus.PAID.name }
                        .sumOf {
                            when (it.type) {
                                TransactionType.EXPENSE.name, TransactionType.CONTRIBUTION.name -> it.amountPaise
                                TransactionType.REFUND.name -> -it.amountPaise
                                else -> 0L
                            }
                        }
                    val pending = subTxs.filter { it.status == TransactionStatus.UNPAID.name }
                        .sumOf { it.amountPaise }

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
                        paidPaise = paid,
                        pendingPaise = pending,
                        rolloverPolicy = RolloverPolicy.valueOf(sBudget?.rolloverPolicy ?: RolloverPolicy.RESET.name)
                    )
                }

                CategorySummary(
                    key = cat,
                    allocatedPaise = catBudget?.allocatedPaise ?: 0L,
                    carriedInPaise = subSummaries.sumOf { it.carriedInPaise },
                    movedInPaise = subSummaries.sumOf { it.movedInPaise },
                    movedOutPaise = subSummaries.sumOf { it.movedOutPaise },
                    paidPaise = subSummaries.sumOf { it.paidPaise },
                    pendingPaise = subSummaries.sumOf { it.pendingPaise },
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
            val totalDurationMs = max(1L, activeCycle.endDateMillis - activeCycle.startDateMillis)
            val totalDays = (totalDurationMs / (1000 * 60 * 60 * 24)).toInt().coerceAtLeast(1)
            val remainingMs = max(0L, activeCycle.endDateMillis - now)
            val daysRemaining = (remainingMs / (1000 * 60 * 60 * 24)).toInt().coerceAtLeast(1)

            val safePerDay = BudgetEngine.calculateSafePerDay(totalSpendLeft, daysRemaining)
            val pace = BudgetEngine.calculatePaceStatus(totalDays, daysRemaining, totalSpendAvailable, totalSpendPaid)

            // Upcoming bills (planned items / unpaid transactions)
            val upcomingBills = transactions
                .filter { it.plannedItemId != null || it.status == TransactionStatus.UNPAID.name }
                .take(5)
                .map { tx ->
                    val sub = subcategories.firstOrNull { it.id == tx.subcategoryId }
                    val catKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.COMMITMENTS
                    val isOverdue = tx.status == TransactionStatus.UNPAID.name && (tx.dueDateMillis ?: tx.dateMillis) < now
                    val dueDay = Calendar.getInstance().apply { timeInMillis = tx.dueDateMillis ?: tx.dateMillis }.get(Calendar.DAY_OF_MONTH)
                    BillItem(
                        id = tx.plannedItemId ?: tx.id,
                        name = tx.note.ifBlank { sub?.name ?: "Bill" },
                        amountPaise = tx.amountPaise,
                        subcategoryId = tx.subcategoryId,
                        subcategoryName = sub?.name ?: "General",
                        categoryKey = catKey,
                        dueDateMillis = tx.dueDateMillis ?: tx.dateMillis,
                        dueDayOfMonth = dueDay,
                        isPaid = tx.status == TransactionStatus.PAID.name,
                        isOverdue = isOverdue,
                        transactionId = tx.id
                    )
                }

            // Fund summaries
            val fundSummaries = funds.map { fund ->
                val sub = subcategories.firstOrNull { it.id == fund.subcategoryId }
                val catKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.SAFETY_NET
                val fundTx = transactions.firstOrNull {
                    it.type == TransactionType.CONTRIBUTION.name && it.subcategoryId == fund.subcategoryId
                }
                FundSummary(
                    id = fund.id,
                    subcategoryId = fund.subcategoryId,
                    name = fund.name,
                    categoryKey = catKey,
                    monthlyContributionPaise = fund.monthlyContributionPaise,
                    currentBalancePaise = fund.currentBalancePaise,
                    targetAmountPaise = fund.targetAmountPaise,
                    isPaidThisCycle = fundTx != null && fundTx.status == TransactionStatus.PAID.name,
                    transactionId = fundTx?.id
                )
            }

            // Recent 5 transactions
            val recentTxs = transactions
                .filter { it.type != TransactionType.INCOME.name || it.note != "Monthly Salary Credit" }
                .take(5)
                .map { tx ->
                    val sub = subcategories.firstOrNull { it.id == tx.subcategoryId }
                    val catKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.ESSENTIALS
                    val acc = accounts.firstOrNull { it.id == tx.accountId }
                    TransactionItem(
                        id = tx.id,
                        cycleId = tx.cycleId,
                        type = TransactionType.valueOf(tx.type),
                        status = TransactionStatus.valueOf(tx.status),
                        amountPaise = tx.amountPaise,
                        dateMillis = tx.dateMillis,
                        subcategoryId = tx.subcategoryId,
                        subcategoryName = sub?.name ?: "General",
                        categoryKey = catKey,
                        accountId = tx.accountId,
                        accountName = acc?.name ?: "Primary Account",
                        fundingSourceId = tx.fundingSourceId,
                        note = tx.note,
                        isFundFunded = tx.fundingSourceId != null
                    )
                }

            // Alerts
            val alerts = mutableListOf<String>()
            if (activeCycle.unallocatedPaise > 0) {
                alerts.add("Unallocated salary: ${Money.format(activeCycle.unallocatedPaise)} ready to be assigned.")
            }
            categorySummaries.forEach { cat ->
                if (cat.isOverspent) {
                    alerts.add("${cat.key.displayName} is over budget by ${Money.format(cat.overspentPaise)}.")
                }
            }
            if (upcomingBills.any { it.isOverdue }) {
                val overdueCount = upcomingBills.count { it.isOverdue }
                alerts.add("$overdueCount bill${if (overdueCount > 1) "s are" else " is"} overdue.")
            }

            CycleDashboardState(
                cycleId = activeCycle.id,
                cycleName = activeCycle.name,
                startDateMillis = activeCycle.startDateMillis,
                endDateMillis = activeCycle.endDateMillis,
                daysRemaining = daysRemaining,
                totalDays = totalDays,
                salaryIncomePaise = activeCycle.salaryIncomePaise,
                unallocatedPaise = activeCycle.unallocatedPaise,
                totalSpendLeftPaise = totalSpendLeft,
                totalSpendPendingPaise = totalSpendPending,
                safePerDayPaise = safePerDay,
                paceStatus = pace,
                categories = categorySummaries,
                upcomingBills = upcomingBills,
                fundProfiles = fundSummaries,
                recentTransactions = recentTxs,
                alerts = alerts
            )
        }
    }

    override fun getAllTransactions(): Flow<List<TransactionItem>> {
        return combine(
            dao.getAllTransactions(),
            dao.getAllSubcategoriesDirectFlow(),
            dao.getAllAccounts()
        ) { txs, subs, accs ->
            txs.map { tx ->
                val sub = subs.firstOrNull { it.id == tx.subcategoryId }
                val catKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.ESSENTIALS
                val acc = accs.firstOrNull { it.id == tx.accountId }
                TransactionItem(
                    id = tx.id,
                    cycleId = tx.cycleId,
                    type = TransactionType.valueOf(tx.type),
                    status = TransactionStatus.valueOf(tx.status),
                    amountPaise = tx.amountPaise,
                    dateMillis = tx.dateMillis,
                    subcategoryId = tx.subcategoryId,
                    subcategoryName = sub?.name ?: "General",
                    categoryKey = catKey,
                    accountId = tx.accountId,
                    accountName = acc?.name ?: "Account",
                    fundingSourceId = tx.fundingSourceId,
                    note = tx.note,
                    isFundFunded = tx.fundingSourceId != null
                )
            }
        }
    }

    private fun ArthlyDao.getAllSubcategoriesDirectFlow(): Flow<List<SubcategoryEntity>> {
        return getAllActiveSubcategories()
    }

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
    ): String {
        require(amountPaise > 0) { "Amount must be greater than zero" }
        val activeCycle = dao.getActiveCycleDirect() ?: run {
            val id = creditSalary(5400000L)
            dao.getActiveCycleDirect()!!
        }

        val allSubs = dao.getAllSubcategoriesDirect()
        val sub = allSubs.firstOrNull { it.id == subcategoryId }
        val catKey = sub?.categoryKey ?: CategoryKey.ESSENTIALS.name

        val txId = UUID.randomUUID().toString()
        val tx = TransactionEntity(
            id = txId,
            cycleId = activeCycle.id,
            type = type.name,
            status = status.name,
            amountPaise = amountPaise,
            dateMillis = dateMillis ?: time.nowMillis(),
            subcategoryId = subcategoryId,
            categoryKeySnapshot = catKey,
            accountId = accountId,
            fundingSourceId = fundingSourceId,
            plannedItemId = plannedItemId,
            note = note,
            createdAtMillis = time.nowMillis()
        )
        dao.insertTransaction(tx)

        // Adjust fund or account balance
        if (status == TransactionStatus.PAID) {
            when {
                fundingSourceId != null -> {
                    // Charged to fund (e.g. Emergency Fund)
                    dao.updateFundBalance(fundingSourceId, -amountPaise)
                }
                type == TransactionType.CONTRIBUTION -> {
                    // Contribution to fund
                    val fund = dao.getFundBySubcategory(subcategoryId)
                    if (fund != null) dao.updateFundBalance(fund.id, amountPaise)
                }
                type == TransactionType.WITHDRAWAL -> {
                    val fund = dao.getFundBySubcategory(subcategoryId)
                    if (fund != null) dao.updateFundBalance(fund.id, -amountPaise)
                }
                else -> {
                    // Normal expense from account
                    dao.updateAccountBalance(accountId, if (type == TransactionType.INCOME) amountPaise else -amountPaise)
                }
            }
        }
        return txId
    }

    override suspend fun deleteTransaction(id: String) {
        val tx = dao.getTransactionById(id) ?: return
        dao.softDeleteTransaction(id)

        // Reverse balance effects if was paid
        if (tx.status == TransactionStatus.PAID.name) {
            if (tx.fundingSourceId != null) {
                dao.updateFundBalance(tx.fundingSourceId, tx.amountPaise)
            } else if (tx.type == TransactionType.CONTRIBUTION.name) {
                val fund = dao.getFundBySubcategory(tx.subcategoryId)
                if (fund != null) dao.updateFundBalance(fund.id, -tx.amountPaise)
            } else {
                val delta = if (tx.type == TransactionType.INCOME.name) -tx.amountPaise else tx.amountPaise
                dao.updateAccountBalance(tx.accountId, delta)
            }
        }
    }

    override suspend fun deleteMultipleTransactions(ids: Set<String>) {
        ids.forEach { deleteTransaction(it) }
    }

    override suspend fun moveMoney(
        fromSubcategoryId: String,
        toSubcategoryId: String,
        amountPaise: Long,
        reason: String
    ) {
        require(amountPaise > 0) { "Move amount must be greater than zero" }
        val activeCycle = dao.getActiveCycleDirect() ?: return

        val fromBudget = dao.getSubBudget(activeCycle.id, fromSubcategoryId)
        val toBudget = dao.getSubBudget(activeCycle.id, toSubcategoryId)

        if (fromBudget != null) {
            dao.updateSubBudget(fromBudget.copy(movedOutPaise = fromBudget.movedOutPaise + amountPaise))
        }
        if (toBudget != null) {
            dao.updateSubBudget(toBudget.copy(movedInPaise = toBudget.movedInPaise + amountPaise))
        }

        val adjustment = AdjustmentEntity(
            id = UUID.randomUUID().toString(),
            cycleId = activeCycle.id,
            fromSubcategoryId = fromSubcategoryId,
            toSubcategoryId = toSubcategoryId,
            amountPaise = amountPaise,
            reason = reason,
            timestampMillis = time.nowMillis()
        )
        dao.insertAdjustment(adjustment)
    }

    override fun getPlannedItems(): Flow<List<BillItem>> {
        return combine(
            dao.getAllPlannedItems(),
            dao.getAllActiveSubcategories(),
            dao.getAllTransactionsFlow()
        ) { items, subs, txs ->
            items.map { item ->
                val sub = subs.firstOrNull { it.id == item.subcategoryId }
                val catKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.COMMITMENTS
                val linkedTx = txs.firstOrNull { it.plannedItemId == item.id }
                val isPaid = linkedTx?.status == TransactionStatus.PAID.name
                val now = time.nowMillis()
                val isOverdue = !isPaid && (linkedTx?.dueDateMillis ?: now) < now

                BillItem(
                    id = item.id,
                    name = item.name,
                    amountPaise = item.amountPaise,
                    subcategoryId = item.subcategoryId,
                    subcategoryName = sub?.name ?: "General",
                    categoryKey = catKey,
                    dueDateMillis = linkedTx?.dueDateMillis ?: now,
                    dueDayOfMonth = item.dueDayOfMonth,
                    isPaid = isPaid,
                    isOverdue = isOverdue,
                    transactionId = linkedTx?.id
                )
            }
        }
    }

    override suspend fun addPlannedItem(
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ): String {
        val id = UUID.randomUUID().toString()
        val item = PlannedItemEntity(
            id = id,
            name = name,
            amountPaise = amountPaise,
            subcategoryId = subcategoryId,
            dueDayOfMonth = dueDayOfMonth,
            isAutoDebit = isAutoDebit
        )
        dao.insertPlannedItem(item)

        // Also create the initial unpaid transaction in the active cycle
        val activeCycle = dao.getActiveCycleDirect()
        if (activeCycle != null) {
            val allSubs = dao.getAllSubcategoriesDirect()
            val sub = allSubs.firstOrNull { it.id == subcategoryId }
            val catKey = sub?.categoryKey ?: CategoryKey.COMMITMENTS.name
            val primaryAccount = dao.getAllAccountsDirect().firstOrNull()

            val dueCal = Calendar.getInstance().apply {
                timeInMillis = activeCycle.startDateMillis
                set(Calendar.DAY_OF_MONTH, dueDayOfMonth.coerceIn(1, getActualMaximum(Calendar.DAY_OF_MONTH)))
            }

            val tx = TransactionEntity(
                id = UUID.randomUUID().toString(),
                cycleId = activeCycle.id,
                type = TransactionType.EXPENSE.name,
                status = TransactionStatus.UNPAID.name,
                amountPaise = amountPaise,
                dateMillis = dueCal.timeInMillis,
                subcategoryId = subcategoryId,
                categoryKeySnapshot = catKey,
                accountId = primaryAccount?.id ?: "acc_bank",
                plannedItemId = id,
                dueDateMillis = dueCal.timeInMillis,
                note = name,
                createdAtMillis = time.nowMillis()
            )
            dao.insertTransaction(tx)
        }
        return id
    }

    override suspend fun updatePlannedItem(
        id: String,
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ) {
        val existing = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id } ?: return
        dao.updatePlannedItem(
            existing.copy(
                name = name,
                amountPaise = amountPaise,
                subcategoryId = subcategoryId,
                dueDayOfMonth = dueDayOfMonth,
                isAutoDebit = isAutoDebit
            )
        )

        // Update active cycle linked transaction
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val txs = dao.getTransactionsForCycleDirect(activeCycle.id)
        val linkedTx = txs.firstOrNull { it.plannedItemId == id }
        if (linkedTx != null) {
            val dueCal = Calendar.getInstance().apply {
                timeInMillis = activeCycle.startDateMillis
                set(Calendar.DAY_OF_MONTH, dueDayOfMonth.coerceIn(1, getActualMaximum(Calendar.DAY_OF_MONTH)))
            }
            dao.updateTransaction(
                linkedTx.copy(
                    note = name,
                    amountPaise = amountPaise,
                    subcategoryId = subcategoryId,
                    dueDateMillis = dueCal.timeInMillis
                )
            )
        }
    }

    override suspend fun markBillPaid(billId: String, paidAmountPaise: Long?, accountId: String?) {
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val txs = dao.getTransactionsForCycleDirect(activeCycle.id)
        val billTx = txs.firstOrNull { it.plannedItemId == billId || it.id == billId } ?: return

        val finalAmount = paidAmountPaise ?: billTx.amountPaise
        val finalAccount = accountId ?: billTx.accountId

        dao.updateTransaction(
            billTx.copy(
                status = TransactionStatus.PAID.name,
                amountPaise = finalAmount,
                accountId = finalAccount,
                dateMillis = time.nowMillis()
            )
        )
        dao.updateAccountBalance(finalAccount, -finalAmount)
    }

    override suspend fun markBillUnpaid(billId: String) {
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val txs = dao.getTransactionsForCycleDirect(activeCycle.id)
        val billTx = txs.firstOrNull { it.plannedItemId == billId || it.id == billId } ?: return

        if (billTx.status == TransactionStatus.PAID.name) {
            // Reverse account balance deduction
            dao.updateAccountBalance(billTx.accountId, billTx.amountPaise)
        }

        dao.updateTransaction(
            billTx.copy(status = TransactionStatus.UNPAID.name)
        )
    }

    override suspend fun skipBill(billId: String) {
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val txs = dao.getTransactionsForCycleDirect(activeCycle.id)
        val billTx = txs.firstOrNull { it.plannedItemId == billId || it.id == billId } ?: return

        dao.updateTransaction(
            billTx.copy(status = TransactionStatus.SKIPPED.name)
        )
    }

    override suspend fun deletePlannedItem(id: String) {
        dao.deletePlannedItem(id)
        // Also remove unpaid transaction linked to it
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val txs = dao.getTransactionsForCycleDirect(activeCycle.id)
        val linkedTx = txs.firstOrNull { it.plannedItemId == id }
        if (linkedTx != null && linkedTx.status == TransactionStatus.UNPAID.name) {
            dao.softDeleteTransaction(linkedTx.id)
        }
    }

    override suspend fun removeSubcategory(subcategoryId: String) {
        val sub = dao.getAllSubcategoriesDirect().firstOrNull { it.id == subcategoryId } ?: return
        if (sub.isGeneral) return // General can never be deleted

        // Return remaining sub-budget allocation to General in active cycle
        val activeCycle = dao.getActiveCycleDirect()
        if (activeCycle != null) {
            val subBudget = dao.getSubBudget(activeCycle.id, subcategoryId)
            val allSubs = dao.getAllSubcategoriesDirect()
            val generalSub = allSubs.firstOrNull { it.categoryKey == sub.categoryKey && it.isGeneral }

            if (subBudget != null && generalSub != null) {
                val genBudget = dao.getSubBudget(activeCycle.id, generalSub.id)
                if (genBudget != null) {
                    dao.updateSubBudget(genBudget.copy(allocatedPaise = genBudget.allocatedPaise + subBudget.allocatedPaise))
                }
            }
            dao.deleteCycleSubBudget(subcategoryId)
        }

        dao.deletePlanSubAllocation(subcategoryId)
        dao.deleteSubcategory(subcategoryId)
    }

    override fun getFunds(): Flow<List<FundSummary>> {
        return combine(
            dao.getAllFunds(),
            dao.getAllActiveSubcategories(),
            dao.getAllTransactionsFlow()
        ) { funds, subs, txs ->
            val activeCycle = dao.getActiveCycleDirect()
            val cycleId = activeCycle?.id ?: ""
            funds.map { fund ->
                val sub = subs.firstOrNull { it.id == fund.subcategoryId }
                val catKey = sub?.let { CategoryKey.fromKey(it.categoryKey) } ?: CategoryKey.SAFETY_NET
                val fundTx = txs.firstOrNull {
                    it.cycleId == cycleId && it.type == TransactionType.CONTRIBUTION.name && it.subcategoryId == fund.subcategoryId
                }
                FundSummary(
                    id = fund.id,
                    subcategoryId = fund.subcategoryId,
                    name = fund.name,
                    categoryKey = catKey,
                    monthlyContributionPaise = fund.monthlyContributionPaise,
                    currentBalancePaise = fund.currentBalancePaise,
                    targetAmountPaise = fund.targetAmountPaise,
                    isPaidThisCycle = fundTx != null && fundTx.status == TransactionStatus.PAID.name,
                    transactionId = fundTx?.id
                )
            }
        }
    }

    override suspend fun addGoalOrReserve(
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?,
        subcategoryId: String
    ): String {
        val id = UUID.randomUUID().toString()
        val allSubs = dao.getAllSubcategoriesDirect()
        val sub = allSubs.firstOrNull { it.id == subcategoryId }
        val catKey = sub?.categoryKey ?: CategoryKey.SAFETY_NET.name

        val fund = FundProfileEntity(
            id = id,
            subcategoryId = subcategoryId,
            name = name,
            categoryKey = catKey,
            monthlyContributionPaise = monthlyAmountPaise,
            currentBalancePaise = 0L,
            targetAmountPaise = targetAmountPaise
        )
        dao.insertFund(fund)
        return id
    }

    override suspend fun removeGoalOrReserve(fundId: String) {
        dao.deleteFund(fundId)
    }

    override suspend fun markGoalPaid(fundId: String, accountId: String?) {
        val fund = dao.getFundById(fundId) ?: return
        val defaultAccount = accountId ?: dao.getAllAccountsDirect().firstOrNull()?.id ?: "acc_bank"

        addTransaction(
            type = TransactionType.CONTRIBUTION,
            amountPaise = fund.monthlyContributionPaise,
            subcategoryId = fund.subcategoryId,
            accountId = defaultAccount,
            status = TransactionStatus.PAID,
            note = "Contribution to ${fund.name}"
        )
    }

    override suspend fun markGoalUnpaid(fundId: String) {
        val fund = dao.getFundById(fundId) ?: return
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val txs = dao.getTransactionsForCycleDirect(activeCycle.id)
        val fundTx = txs.firstOrNull {
            it.type == TransactionType.CONTRIBUTION.name && it.subcategoryId == fund.subcategoryId
        } ?: return

        deleteTransaction(fundTx.id)
    }

    override suspend fun addSubcategory(
        categoryKey: CategoryKey,
        name: String,
        allocatedPaise: Long,
        rolloverPolicy: RolloverPolicy,
        isRecurring: Boolean
    ): String {
        require(name.isNotBlank()) { "Subcategory name cannot be blank" }
        val id = UUID.randomUUID().toString()
        val allSubs = dao.getAllSubcategoriesDirect()
        val catSubs = allSubs.filter { it.categoryKey == categoryKey.name }
        val nextOrder = (catSubs.maxOfOrNull { it.sortOrder } ?: 0) + 1

        val subEntity = SubcategoryEntity(
            id = id,
            categoryKey = categoryKey.name,
            name = name.trim(),
            isGeneral = false,
            isRecurring = isRecurring,
            sortOrder = nextOrder
        )
        dao.insertSubcategory(subEntity)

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

        // If there's an active cycle, also insert into cycle_sub_budgets and recalculate General
        val activeCycle = dao.getActiveCycleDirect()
        if (activeCycle != null) {
            dao.insertSubBudgets(
                listOf(
                    CycleSubBudgetEntity(
                        id = UUID.randomUUID().toString(),
                        cycleId = activeCycle.id,
                        subcategoryId = id,
                        allocatedPaise = allocatedPaise,
                        rolloverPolicy = rolloverPolicy.name
                    )
                )
            )

            // Adjust General subcategory for this category so invariant holds
            val generalSub = catSubs.firstOrNull { it.isGeneral }
            if (generalSub != null) {
                val genBudget = dao.getSubBudget(activeCycle.id, generalSub.id)
                if (genBudget != null) {
                    val newGenAlloc = max(0L, genBudget.allocatedPaise - allocatedPaise)
                    dao.updateSubBudget(genBudget.copy(allocatedPaise = newGenAlloc))
                }
            }
        }
        return id
    }

    override suspend fun addPlannedBillDirect(
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ): String {
        require(name.isNotBlank()) { "Bill name cannot be blank" }
        require(amountPaise > 0) { "Amount must be greater than zero" }

        val allSubs = dao.getAllSubcategoriesDirect()
        val existingSub = allSubs.firstOrNull {
            it.categoryKey == categoryKey.name && it.name.equals(name.trim(), ignoreCase = true)
        }
        val subId = existingSub?.id ?: addSubcategory(
            categoryKey = categoryKey,
            name = name.trim(),
            allocatedPaise = amountPaise,
            rolloverPolicy = RolloverPolicy.CARRY_FORWARD,
            isRecurring = true
        )

        return addPlannedItem(
            name = name.trim(),
            amountPaise = amountPaise,
            subcategoryId = subId,
            dueDayOfMonth = dueDayOfMonth
        )
    }

    override suspend fun addGoalDirect(
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ): String {
        require(name.isNotBlank()) { "Goal name cannot be blank" }
        require(monthlyAmountPaise > 0) { "Monthly amount must be greater than zero" }

        val allSubs = dao.getAllSubcategoriesDirect()
        val existingSub = allSubs.firstOrNull {
            it.categoryKey == categoryKey.name && it.name.equals(name.trim(), ignoreCase = true)
        }
        val subId = existingSub?.id ?: addSubcategory(
            categoryKey = categoryKey,
            name = name.trim(),
            allocatedPaise = monthlyAmountPaise,
            rolloverPolicy = RolloverPolicy.SWEEP_TO_FUND,
            isRecurring = true
        )

        return addGoalOrReserve(
            name = name.trim(),
            monthlyAmountPaise = monthlyAmountPaise,
            targetAmountPaise = targetAmountPaise,
            subcategoryId = subId
        )
    }

    override suspend fun updatePlannedBillDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ) {
        require(name.isNotBlank()) { "Bill name cannot be blank" }
        require(amountPaise > 0) { "Amount must be greater than zero" }

        val existingItem = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id } ?: return
        val allSubs = dao.getAllSubcategoriesDirect()
        val existingSub = allSubs.firstOrNull { it.id == existingItem.subcategoryId }
        if (existingSub != null) {
            dao.updateSubcategory(existingSub.copy(name = name.trim(), categoryKey = categoryKey.name))
        }

        updatePlannedItem(
            id = id,
            name = name.trim(),
            amountPaise = amountPaise,
            subcategoryId = existingItem.subcategoryId,
            dueDayOfMonth = dueDayOfMonth
        )

        val activeCycle = dao.getActiveCycleDirect()
        if (activeCycle != null) {
            val sBudget = dao.getSubBudget(activeCycle.id, existingItem.subcategoryId)
            if (sBudget != null) {
                dao.updateSubBudget(sBudget.copy(allocatedPaise = amountPaise))
            }
        }
    }

    override suspend fun updateGoalDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        monthlyAmountPaise: Long,
        targetAmountPaise: Long?
    ) {
        require(name.isNotBlank()) { "Goal name cannot be blank" }
        require(monthlyAmountPaise > 0) { "Monthly amount must be greater than zero" }

        val existingFund = dao.getFundById(id) ?: return
        val allSubs = dao.getAllSubcategoriesDirect()
        val existingSub = allSubs.firstOrNull { it.id == existingFund.subcategoryId }
        if (existingSub != null) {
            dao.updateSubcategory(existingSub.copy(name = name.trim(), categoryKey = categoryKey.name))
        }

        dao.updateFund(
            existingFund.copy(
                name = name.trim(),
                categoryKey = categoryKey.name,
                monthlyContributionPaise = monthlyAmountPaise,
                targetAmountPaise = targetAmountPaise
            )
        )

        val activeCycle = dao.getActiveCycleDirect()
        if (activeCycle != null) {
            val sBudget = dao.getSubBudget(activeCycle.id, existingFund.subcategoryId)
            if (sBudget != null) {
                dao.updateSubBudget(sBudget.copy(allocatedPaise = monthlyAmountPaise))
            }
        }
    }

    override suspend fun updatePlanCategorySplits(splitsBps: Map<CategoryKey, Int>) {
        val totalBps = splitsBps.values.sum()
        require(totalBps == 10000) { "Category allocations must sum to exactly 100%" }

        val planEntities = splitsBps.map { (cat, bps) ->
            PlanCategoryAllocationEntity(
                categoryKey = cat.name,
                mode = AllocationMode.PERCENT.name,
                value = bps.toLong()
            )
        }
        dao.insertPlanCategoryAllocations(planEntities)

        // If an active cycle exists, redistribute cycle category allocations immediately
        val activeCycle = dao.getActiveCycleDirect() ?: return
        val bpsList = CategoryKey.entries.map { splitsBps[it] ?: it.defaultSplitBps }
        val distributedPaise = BudgetEngine.distributeBasisPoints(activeCycle.salaryIncomePaise, bpsList)

        val updatedCategoryBudgets = CategoryKey.entries.mapIndexed { index, cat ->
            CycleCategoryBudgetEntity(
                id = UUID.randomUUID().toString(),
                cycleId = activeCycle.id,
                categoryKey = cat.name,
                allocatedPaise = distributedPaise[index]
            )
        }
        dao.insertCategoryBudgets(updatedCategoryBudgets)

        // Adjust General for each category in this cycle
        val allSubs = dao.getAllSubcategoriesDirect()
        val cycleSubBudgets = dao.getSubBudgetsForCycleDirect(activeCycle.id)
        CategoryKey.entries.forEachIndexed { index, cat ->
            val catAlloc = distributedPaise[index]
            val catSubs = allSubs.filter { it.categoryKey == cat.name }
            val specificSubs = catSubs.filter { !it.isGeneral }
            val generalSub = catSubs.firstOrNull { it.isGeneral }

            val specificSum = specificSubs.sumOf { s ->
                cycleSubBudgets.firstOrNull { it.subcategoryId == s.id }?.allocatedPaise ?: 0L
            }

            if (generalSub != null) {
                val genBudget = cycleSubBudgets.firstOrNull { it.subcategoryId == generalSub.id }
                if (genBudget != null) {
                    val newGenAlloc = max(0L, catAlloc - specificSum)
                    dao.updateSubBudget(genBudget.copy(allocatedPaise = newGenAlloc))
                }
            }
        }
    }

    override suspend fun recordContribution(fundId: String, amountPaise: Long, accountId: String) {
        val fund = dao.getFundById(fundId) ?: return
        addTransaction(
            type = TransactionType.CONTRIBUTION,
            amountPaise = amountPaise,
            subcategoryId = fund.subcategoryId,
            accountId = accountId,
            note = "Contribution to ${fund.name}"
        )
    }

    override suspend fun recordWithdrawal(
        fundId: String,
        amountPaise: Long,
        accountId: String,
        reason: String
    ) {
        val fund = dao.getFundById(fundId) ?: return
        addTransaction(
            type = TransactionType.WITHDRAWAL,
            amountPaise = amountPaise,
            subcategoryId = fund.subcategoryId,
            accountId = accountId,
            note = "Withdrawal: $reason"
        )
    }

    override fun getAccounts(): Flow<List<AccountEntity>> = dao.getAllAccounts()

    override suspend fun addAccount(name: String, type: AccountType, initialBalancePaise: Long): String {
        val id = UUID.randomUUID().toString()
        dao.insertAccount(
            AccountEntity(
                id = id,
                name = name,
                type = type.name,
                balancePaise = initialBalancePaise
            )
        )
        return id
    }

    override suspend fun exportTransactionsCsv(): String {
        val txs = dao.getAllTransactionsDirect()
        val subs = dao.getAllSubcategoriesDirect()
        val accs = dao.getAllAccountsDirect()

        val sb = java.lang.StringBuilder()
        sb.append("Date,Type,Category,Subcategory,Amount (INR),Account,Status,Note\n")
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        txs.forEach { tx ->
            val sub = subs.firstOrNull { it.id == tx.subcategoryId }
            val acc = accs.firstOrNull { it.id == tx.accountId }
            val rupees = tx.amountPaise.toDouble() / 100.0
            sb.append("${sdf.format(Date(tx.dateMillis))},")
            sb.append("${tx.type},")
            sb.append("${tx.categoryKeySnapshot},")
            sb.append("\"${sub?.name ?: "General"}\",")
            sb.append("%.2f,".format(Locale.US, rupees))
            sb.append("\"${acc?.name ?: ""}\",")
            sb.append("${tx.status},")
            sb.append("\"${tx.note.replace("\"", "\"\"")}\"\n")
        }
        return sb.toString()
    }
}
