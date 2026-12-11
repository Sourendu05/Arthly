package com.sourendu.arthly.model.repository

import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.BudgetCycleEntity
import com.sourendu.arthly.model.database.PlannedItemEntity
import com.sourendu.arthly.model.database.TransactionEntity
import com.sourendu.arthly.model.domain.BillItem
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryBehaviour
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CyclePlanner
import com.sourendu.arthly.model.domain.DashboardCalculator
import com.sourendu.arthly.model.domain.LedgerDates
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.domain.repository.BillRepository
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
class BillRepositoryImpl @Inject constructor(
    private val db: ArthlyDatabase,
    private val time: TimeProvider,
    private val plan: PlanRepositoryImpl
) : BillRepository {

    private val dao = db.dao()

    override fun getPlannedItems(): Flow<List<BillItem>> =
        dao.getActiveCycle().flatMapLatest { cycle ->
            val cycleRows = if (cycle == null) flowOf(emptyList()) else dao.getTransactionsForCycle(cycle.id)
            combine(dao.getAllPlannedItems(), dao.getAllSubcategories(), cycleRows) { items, subs, rows ->
                DashboardCalculator.billStatuses(
                    bills = items.map { it.toDomain() },
                    subcategories = subs.map { it.toInfo() },
                    cycleEntries = rows.map { it.toEntry() },
                    nowMillis = time.nowMillis()
                )
            }
        }

    override suspend fun addPlannedBillDirect(
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ): String = db.write {
        requireNameAndAmount(name, amountPaise)
        requireSpendCategory(categoryKey)

        // Always a new subcategory: a name already in use is rejected rather than taken over.
        val subId = plan.addSubcategory(
            categoryKey = categoryKey,
            name = name,
            allocatedPaise = amountPaise,
            rolloverPolicy = RolloverPolicy.CARRY_FORWARD,
            isRecurring = true
        )
        addPlannedItem(name = name.trim(), amountPaise = amountPaise, subcategoryId = subId, dueDayOfMonth = dueDayOfMonth)
    }

    override suspend fun updatePlannedBillDirect(
        id: String,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ) = db.write {
        requireNameAndAmount(name, amountPaise)

        val item = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id }
        if (item != null) {
            if (plan.findById(item.subcategoryId)?.categoryKey != categoryKey) requireSpendCategory(categoryKey)
            plan.reshapeSubcategory(item.subcategoryId, categoryKey, name, item.amountPaise, amountPaise)
            updateItem(item.copy(name = name.trim(), amountPaise = amountPaise, dueDayOfMonth = dueDayOfMonth))
        }
    }

    override suspend fun addPlannedItem(
        name: String,
        amountPaise: Long,
        subcategoryId: String,
        dueDayOfMonth: Int,
        isAutoDebit: Boolean
    ): String = db.write {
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
            val dueMillis = dueMillisIn(cycle, dueDayOfMonth)
            dao.insertTransaction(
                TransactionEntity(
                    id = UUID.randomUUID().toString(),
                    cycleId = cycle.id,
                    type = TransactionType.EXPENSE,
                    status = TransactionStatus.UNPAID,
                    amountPaise = amountPaise,
                    dateMillis = dueMillis,
                    subcategoryId = subcategoryId,
                    categoryKeySnapshot = plan.findById(subcategoryId)?.categoryKey ?: CategoryKey.COMMITMENTS,
                    accountId = dao.defaultAccountId(),
                    plannedItemId = item.id,
                    dueDateMillis = dueMillis,
                    note = name,
                    createdAtMillis = time.nowMillis(),
                    kind = TransactionKind.PLANNED
                )
            )
        }
        item.id
    }

    override suspend fun markBillPaid(billId: String, paidAmountPaise: Long?, accountId: String?) = db.write {
        if (paidAmountPaise != null && paidAmountPaise <= 0) {
            throw BudgetRuleException("Amount must be greater than zero.")
        }
        val instance = instanceToPay(billId)
        if (instance != null) {
            dao.updateTransaction(
                instance.copy(
                    status = TransactionStatus.PAID,
                    amountPaise = paidAmountPaise ?: instance.amountPaise,
                    accountId = accountId ?: instance.accountId,
                    dateMillis = time.nowMillis()
                )
            )
        }
    }

    override suspend fun markBillUnpaid(billId: String) = db.write {
        // Also brings back a skipped instance.
        billInstances(billId).lastOrNull { it.status != TransactionStatus.UNPAID }?.let {
            dao.updateTransaction(it.copy(status = TransactionStatus.UNPAID))
        }
        Unit
    }

    override suspend fun skipBill(billId: String) = db.write {
        instanceToPay(billId)?.let { dao.updateTransaction(it.copy(status = TransactionStatus.SKIPPED)) }
        Unit
    }

    override suspend fun deletePlannedItem(id: String) = db.write {
        val item = dao.getAllPlannedItemsDirect().firstOrNull { it.id == id }
        if (item != null) {
            dao.deactivatePlannedItem(id)
            billInstances(id)
                .filter { it.status == TransactionStatus.UNPAID }
                .forEach { dao.setTransactionsDeleted(listOf(it.id), true) }
            plan.releaseAllocation(item.subcategoryId, item.amountPaise)
        }
    }

    private fun requireSpendCategory(categoryKey: CategoryKey) {
        if (categoryKey.behaviour != CategoryBehaviour.SPEND) {
            throw BudgetRuleException("Bills go in Essentials, Lifestyle or Commitments. Add savings as a goal.")
        }
    }

    private fun requireNameAndAmount(name: String, amountPaise: Long) {
        if (name.isBlank()) throw BudgetRuleException("Bill name cannot be blank.")
        if (amountPaise <= 0) throw BudgetRuleException("Amount must be greater than zero.")
    }

    /** Only the unpaid instance follows an edit; a paid one records what really happened. */
    private suspend fun updateItem(item: PlannedItemEntity) {
        dao.updatePlannedItem(item)
        val cycle = dao.getActiveCycleDirect() ?: return
        // The newest unpaid instance; an older overdue one still records what was owed.
        val unpaid = dao.getTransactionsForCycleDirect(cycle.id)
            .filter { it.plannedItemId == item.id && it.status == TransactionStatus.UNPAID }
            .maxByOrNull { it.dueDateMillis ?: it.dateMillis } ?: return

        val dueMillis = dueMillisIn(cycle, item.dueDayOfMonth)
        val taken = dao.getPlannedInstance(item.id, dueMillis)?.let { it.id != unpaid.id } == true
        dao.updateTransaction(
            unpaid.copy(
                note = item.name,
                amountPaise = item.amountPaise,
                subcategoryId = item.subcategoryId,
                categoryKeySnapshot = plan.findById(item.subcategoryId)?.categoryKey ?: unpaid.categoryKeySnapshot,
                dateMillis = if (taken) unpaid.dateMillis else dueMillis,
                dueDateMillis = if (taken) unpaid.dueDateMillis else dueMillis
            )
        )
    }

    /** The first matching day inside the cycle, at the end of that day, so it is overdue only once passed. */
    private fun dueMillisIn(cycle: BudgetCycleEntity, dueDayOfMonth: Int): Long =
        LedgerDates.endOfDayMillis(CyclePlanner.dueDateWithin(cycle.window(time), dueDayOfMonth), time.zone())

    /** A bill's instances in the open cycle, oldest due date first. [billId] is a bill or an instance id. */
    private suspend fun billInstances(billId: String): List<TransactionEntity> {
        val cycle = dao.getActiveCycleDirect() ?: return emptyList()
        return dao.getTransactionsForCycleDirect(cycle.id)
            .filter { it.plannedItemId == billId || it.id == billId }
            .sortedBy { it.dueDateMillis ?: it.dateMillis }
    }

    private suspend fun instanceToPay(billId: String): TransactionEntity? =
        billInstances(billId).firstOrNull { it.status == TransactionStatus.UNPAID }
}
