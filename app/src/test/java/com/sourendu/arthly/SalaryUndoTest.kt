package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Undoing a salary credit. The clock is fixed, so the credit's rows, the user's rows and the old
 * cycle's close time all share one timestamp: only recorded links can tell them apart.
 */
class SalaryUndoTest : LedgerTestBase() {

    private val hour = 60L * 60 * 1000

    @Test
    fun undo_restoresTheOldCycleExactly_andRemovesEverythingTheCreditMade() = runTest {
        now = at("2026-11-05")
        onboard()
        val first = dashboard().cycleId

        // Every kind of thing a credit touches: a carry-forward budget, a one-off subcategory that
        // gets archived, a bill left unpaid, a savings goal and a linked fund that gets a sweep.
        val utilities = repo.addSubcategory(CategoryKey.ESSENTIALS, "Utilities", 180_000L, RolloverPolicy.CARRY_FORWARD)
        val coffee = repo.addSubcategory(CategoryKey.ESSENTIALS, "Coffee", 0L, isRecurring = false)
        val emergency = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Emergency", 100_000L, null)
        val groceries = repo.addSubcategory(CategoryKey.ESSENTIALS, "Groceries", 500_000L, RolloverPolicy.SWEEP_TO_FUND)
        dao.insertPlanSubAllocations(
            listOf(dao.getPlanSubAllocationsDirect().first { it.subcategoryId == groceries }.copy(linkedFundId = emergency))
        )
        addBill(1_400_000L, "Rent")
        now = at("2026-11-20")
        add(TransactionType.EXPENSE, 65_000L, utilities)
        add(TransactionType.EXPENSE, 10_000L, coffee)
        add(TransactionType.EXPENSE, 200_000L, groceries)

        // Salary was expected on the 5th and arrives on the 7th; an entry made meanwhile moves too.
        now = at("2026-12-07")
        add(TransactionType.EXPENSE, 30_000L, utilities, dateMillis = at("2026-12-06"))

        val rowsBefore = dao.getEveryTransactionInCycle(first)
        val subsBefore = dao.getAllSubcategoriesDirect()
        val cycleBefore = dao.getCycleById(first)!!
        val categoriesBefore = dashboard().categories
        val fundBefore = fundBalance(emergency)

        val second = repo.creditSalary(SALARY, dateMillis = at("2026-12-05"), contributionFundIds = setOf(emergency))
        assertThat(dashboard().cycleId).isEqualTo(second)
        assertThat(dashboard().canUndoSalaryCredit).isTrue()
        // The credit did all of it, at the same instant as the user's last entry.
        assertThat(dao.getSubBudgetsForCycleDirect(second)).isNotEmpty()
        assertThat(dao.getEveryTransactionInCycle(first).size).isNotEqualTo(rowsBefore.size)

        repo.undoSalaryCredit()

        assertThat(dashboard().cycleId).isEqualTo(first)
        assertThat(dao.getAllCycles().first().map { it.id }).containsExactly(first)
        assertThat(dao.getCycleById(first)).isEqualTo(cycleBefore)
        assertThat(dao.getEveryTransactionInCycle(first)).containsExactlyElementsIn(rowsBefore)
        assertThat(dao.getAllTransactionsDirect().map { it.id }).containsExactlyElementsIn(rowsBefore.map { it.id })
        assertThat(dao.getAllSubcategoriesDirect()).containsExactlyElementsIn(subsBefore)
        assertThat(dashboard().categories).isEqualTo(categoriesBefore)
        assertThat(fundBalance(emergency)).isEqualTo(fundBefore)
        assertThat(dao.getSubBudgetsForCycleDirect(second)).isEmpty()
        assertAllocationsAddUp()
    }

    @Test
    fun undo_isBlockedOnceTheUserRecordsAnything_evenAtTheSameInstant() = runTest {
        onboard()
        now = at("2027-01-04")
        repo.creditSalary(SALARY)
        assertThat(dashboard().canUndoSalaryCredit).isTrue()

        // Same fixed clock as the credit, so only the recorded links can tell this row apart.
        val id = addExpense(10_000L)

        assertThat(dashboard().canUndoSalaryCredit).isFalse()
        assertRejected { repo.undoSalaryCredit() }
        assertThat(dao.getTransactionById(id)).isNotNull()
        assertThat(dao.getAllCycles().first()).hasSize(2)
    }

    @Test
    fun undo_isBlockedAfterPayingABill() = runTest {
        onboard()
        val billId = addBill()
        now = at("2027-01-04")
        repo.creditSalary(SALARY)
        assertThat(dashboard().canUndoSalaryCredit).isTrue()

        repo.markBillPaid(billId)

        assertThat(dashboard().canUndoSalaryCredit).isFalse()
        assertRejected { repo.undoSalaryCredit() }
    }

    @Test
    fun undo_isOnlyPossibleForTwentyFourHours() = runTest {
        onboard()
        now = at("2027-01-04")
        repo.creditSalary(SALARY)

        now += 23 * hour
        assertThat(dashboard().canUndoSalaryCredit).isTrue()

        now += 2 * hour
        assertThat(dashboard().canUndoSalaryCredit).isFalse()
        assertRejected { repo.undoSalaryCredit() }
    }

    @Test
    fun undoingTheFirstCredit_leavesNoCycle_andACreditWorksAgain() = runTest {
        onboard()
        assertThat(dashboard().canUndoSalaryCredit).isTrue()

        repo.undoSalaryCredit()

        assertThat(repo.getActiveCycleDashboard().first()).isNull()
        assertThat(dao.getAllCycles().first()).isEmpty()
        assertThat(dao.getPlanSettingsDirect()!!.isSetupCompleted).isTrue()

        repo.creditSalary(SALARY)
        assertThat(dashboard().salaryIncomePaise).isEqualTo(SALARY)
        assertAllocationsAddUp()
    }
}
