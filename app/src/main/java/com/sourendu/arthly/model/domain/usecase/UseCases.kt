package com.sourendu.arthly.model.domain.usecase

import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.repository.BillRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.repository.PlanRepository
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/*
 * One class per thing the user can change. ViewModels write only through these, so a later widget
 * or import gets the same behaviour. The budget rules themselves are enforced inside the
 * repositories' database transactions, where the data they depend on is.
 */

/** How a write ended. A broken budget rule is an expected answer, not a crash. */
sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Rejected(val reason: String) : Outcome<Nothing>

    /** Something unexpected. The write's transaction rolled back, so nothing was saved. */
    data class Failed(val cause: Exception) : Outcome<Nothing>
}

/**
 * Turns a [BudgetRuleException] into [Outcome.Rejected] and any other exception into
 * [Outcome.Failed], so a database error is reported rather than crashing the app. Cancellation
 * and errors (such as running out of memory) still propagate.
 */
private suspend fun <T> outcomeOf(write: suspend () -> T): Outcome<T> =
    try {
        Outcome.Success(write())
    } catch (rejected: BudgetRuleException) {
        Outcome.Rejected(rejected.message.orEmpty())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Outcome.Failed(failure)
    }

// region Cycles

class SeedDefaults @Inject constructor(private val cycles: CycleRepository) {
    suspend operator fun invoke(): Outcome<Unit> = outcomeOf { cycles.ensureSeeded() }
}

class CompleteOnboarding @Inject constructor(private val cycles: CycleRepository) {
    suspend operator fun invoke(salaryPaise: Long, salaryDay: Int, startDateMillis: Long?): Outcome<Unit> =
        outcomeOf { cycles.completeOnboarding(salaryPaise, salaryDay, startDateMillis = startDateMillis) }
}

class CreditSalary @Inject constructor(private val cycles: CycleRepository) {
    suspend operator fun invoke(amountPaise: Long, dateMillis: Long?, contributionFundIds: Set<String>): Outcome<String> =
        outcomeOf { cycles.creditSalary(amountPaise, dateMillis, contributionFundIds) }
}

class UndoSalaryCredit @Inject constructor(private val cycles: CycleRepository) {
    suspend operator fun invoke(): Outcome<Unit> = outcomeOf { cycles.undoSalaryCredit() }
}

// endregion

// region Ledger

class AddTransaction @Inject constructor(private val ledger: LedgerRepository) {
    suspend operator fun invoke(draft: TransactionDraft): Outcome<String> = outcomeOf {
        ledger.addTransaction(
            draft.type, draft.amountPaise, draft.subcategoryId, draft.accountId, draft.status,
            draft.dateMillis, draft.note, draft.fundingSourceId
        )
    }
}

class EditTransaction @Inject constructor(private val ledger: LedgerRepository) {
    suspend operator fun invoke(id: String, draft: TransactionDraft): Outcome<Unit> =
        outcomeOf { ledger.editTransaction(id, draft) }
}

class ExportTransactionsCsv @Inject constructor(private val ledger: LedgerRepository) {
    suspend operator fun invoke(): Outcome<String> = outcomeOf { ledger.exportTransactionsCsv() }
}

class DeleteTransactions @Inject constructor(private val ledger: LedgerRepository) {
    /** The ids actually deleted; salary and bill rows are kept. */
    suspend operator fun invoke(ids: Set<String>): Outcome<Set<String>> =
        outcomeOf { ledger.deleteTransactions(ids) }
}

class RestoreTransactions @Inject constructor(private val ledger: LedgerRepository) {
    suspend operator fun invoke(ids: Set<String>): Outcome<Unit> = outcomeOf { ledger.restoreTransactions(ids) }
}

// endregion

// region Plan and subcategories

class UpdatePlan @Inject constructor(private val plan: PlanRepository) {
    suspend operator fun invoke(splitsBps: Map<CategoryKey, Int>, applyNow: Boolean): Outcome<Unit> =
        outcomeOf { plan.updatePlanCategorySplits(splitsBps, applyNow) }
}

class SetSubcategoryBudget @Inject constructor(private val plan: PlanRepository) {
    suspend operator fun invoke(subcategoryId: String, allocatedPaise: Long): Outcome<Unit> =
        outcomeOf { plan.setSubcategoryBudget(subcategoryId, allocatedPaise) }
}

class UpdateSalarySettings @Inject constructor(private val plan: PlanRepository) {
    suspend operator fun invoke(salaryPaise: Long, salaryDay: Int): Outcome<Unit> =
        outcomeOf { plan.updateSalarySettings(salaryPaise, salaryDay) }
}

class AddSubcategory @Inject constructor(private val plan: PlanRepository) {
    /** A one-off subcategory, which lasts until the next salary. Returns its id. */
    suspend operator fun invoke(categoryKey: CategoryKey, name: String, allocatedPaise: Long): Outcome<String> =
        outcomeOf {
            plan.addSubcategory(categoryKey, name, allocatedPaise, RolloverPolicy.RESET, isRecurring = false)
        }
}

class ArchiveSubcategory @Inject constructor(private val plan: PlanRepository) {
    suspend operator fun invoke(subcategoryId: String): Outcome<Unit> =
        outcomeOf { plan.removeSubcategory(subcategoryId) }
}

// endregion

// region Bills

class UpsertBill @Inject constructor(private val bills: BillRepository) {
    /** Creates a bill, or updates the one with [id]. */
    suspend operator fun invoke(
        id: String?,
        categoryKey: CategoryKey,
        name: String,
        amountPaise: Long,
        dueDayOfMonth: Int
    ): Outcome<Unit> = outcomeOf {
        if (id == null) {
            bills.addPlannedBillDirect(categoryKey, name, amountPaise, dueDayOfMonth)
        } else {
            bills.updatePlannedBillDirect(id, categoryKey, name, amountPaise, dueDayOfMonth)
        }
    }
}

class SetBillPaid @Inject constructor(private val bills: BillRepository) {
    /** [billId] is a bill or one of its instances. */
    suspend operator fun invoke(
        billId: String,
        isPaid: Boolean,
        paidAmountPaise: Long? = null,
        accountId: String? = null
    ): Outcome<Unit> = outcomeOf {
        if (isPaid) bills.markBillPaid(billId, paidAmountPaise, accountId) else bills.markBillUnpaid(billId)
    }
}

class SkipBill @Inject constructor(private val bills: BillRepository) {
    suspend operator fun invoke(billId: String): Outcome<Unit> = outcomeOf { bills.skipBill(billId) }
}

class DeleteBill @Inject constructor(private val bills: BillRepository) {
    suspend operator fun invoke(billId: String): Outcome<Unit> = outcomeOf { bills.deletePlannedItem(billId) }
}

// endregion

// region Goals

class UpsertGoal @Inject constructor(private val funds: FundRepository) {
    /** Creates a goal, or updates the one with [id]. */
    suspend operator fun invoke(
        id: String?,
        categoryKey: CategoryKey,
        name: String,
        monthlyPaise: Long,
        targetPaise: Long?
    ): Outcome<Unit> = outcomeOf {
        if (id == null) {
            funds.addGoalDirect(categoryKey, name, monthlyPaise, targetPaise)
        } else {
            funds.updateGoalDirect(id, categoryKey, name, monthlyPaise, targetPaise)
        }
    }
}

class SetGoalContributed @Inject constructor(private val funds: FundRepository) {
    suspend operator fun invoke(fundId: String, isContributed: Boolean): Outcome<Unit> =
        outcomeOf { if (isContributed) funds.markGoalPaid(fundId) else funds.markGoalUnpaid(fundId) }
}

class DeleteGoal @Inject constructor(private val funds: FundRepository) {
    suspend operator fun invoke(fundId: String): Outcome<Unit> = outcomeOf { funds.removeGoalOrReserve(fundId) }
}

// endregion
