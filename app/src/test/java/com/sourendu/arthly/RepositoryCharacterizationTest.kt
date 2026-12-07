package com.sourendu.arthly

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.AccountType
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.repository.AccountRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Core ledger behaviour and invariants: transactions, balances, bills and subcategories. */
class RepositoryCharacterizationTest : LedgerTestBase() {

    @Test
    fun onboarding_createsCycleWithStarterSplitAndIncomeRow() = runTest {
        onboard()

        val state = dashboard()
        assertThat(state.salaryIncomePaise).isEqualTo(SALARY)
        assertThat(state.unallocatedPaise).isEqualTo(0L)
        assertThat(state.categories.map { it.allocatedPaise })
            .containsExactly(2_430_000L, 810_000L, 270_000L, 810_000L, 1_080_000L)
            .inOrder()

        val income = dao.getAllTransactionsDirect().single()
        assertThat(income.type).isEqualTo(TransactionType.INCOME)
        assertThat(income.amountPaise).isEqualTo(SALARY)
        assertThat(income.categoryKeySnapshot).isNull()
        assertThat(balance(BANK)).isEqualTo(SALARY)
    }

    @Test
    fun leftoverRowsWithUnknownEnumNames_doNotStopTheAppOpening() = runTest {
        onboard()
        // The first version offered a credit-card account; its row may still be on a device.
        db.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO accounts (id, name, type, openingBalancePaise) VALUES ('acc_cc', 'Credit Card', 'CREDIT_CARD', 0)")
            execSQL("UPDATE categories SET behaviour = 'SOMETHING_OLD' WHERE `key` = 'ESSENTIALS'")
        }

        val accounts = AccountRepositoryImpl(db).getAccounts().first()
        assertThat(accounts.single { it.id == "acc_cc" }.type).isEqualTo(AccountType.BANK_ACCOUNT)
        assertThat(dashboard().salaryIncomePaise).isEqualTo(SALARY)
        repo.ensureSeeded()
        assertThat(dao.getAllCategoriesDirect()).hasSize(5)
    }

    @Test
    fun creditSalary_closesPreviousCycle() = runTest {
        onboard()
        val firstCycleId = dashboard().cycleId
        now += THIRTY_DAYS

        val secondCycleId = repo.creditSalary(SALARY)

        val cycles = dao.getAllCycles().first()
        assertThat(cycles).hasSize(2)
        assertThat(cycles.single { !it.isClosed }.id).isEqualTo(secondCycleId)
        assertThat(cycles.single { it.id == firstCycleId }.closedAtMillis).isEqualTo(now)
    }

    @Test
    fun creditSalary_isAllOrNothing() = runTest {
        onboard()
        addBill(amountPaise = 2_000_000L)
        val cycleId = dashboard().cycleId
        val rows = dao.getAllTransactionsDirect().size

        // The bill no longer fits a tiny salary, so nothing at all may change.
        assertRejected { repo.creditSalary(100_000L) }

        assertThat(dashboard().cycleId).isEqualTo(cycleId)
        assertThat(dao.getAllCycles().first()).hasSize(1)
        assertThat(dao.getAllTransactionsDirect()).hasSize(rows)
    }

    @Test
    fun secondCreditForTheSameDueDate_movesTheUnpaidBillInsteadOfDuplicating() = runTest {
        onboard()
        val billId = addBill()

        val secondCycleId = repo.creditSalary(SALARY)

        val instance = dao.getAllTransactionsDirect().single { it.plannedItemId == billId }
        assertThat(instance.cycleId).isEqualTo(secondCycleId)
    }

    @Test
    fun expenseWithoutAnySalary_isRejectedAndInventsNothing() = runTest {
        repo.ensureSeeded()

        assertRejected { addExpense(10_000L) }

        assertThat(dao.getAllCycles().first()).isEmpty()
        assertThat(dao.getAllTransactionsDirect()).isEmpty()
    }

    @Test
    fun accountAndFundBalances_followTheSignTable() = runTest {
        onboard()
        val fundId = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Emergency", 100_000L, null)
        val fundSub = checkNotNull(dao.getFundById(fundId)).subcategoryId
        var account = 0L
        suspend fun check(accountDelta: Long, fund: Long) {
            account += accountDelta
            assertThat(balance(UPI)).isEqualTo(account)
            assertThat(fundBalance(fundId)).isEqualTo(fund)
        }

        add(TransactionType.EXPENSE, 1_000L); check(-1_000L, 0L)
        add(TransactionType.REFUND, 400L); check(400L, 0L)
        add(TransactionType.INCOME, 5_000L); check(5_000L, 0L)
        add(TransactionType.CONTRIBUTION, 10_000L, fundSub); check(-10_000L, 10_000L)
        add(TransactionType.WITHDRAWAL, 2_000L, fundSub); check(2_000L, 8_000L)
        add(TransactionType.EXPENSE, 3_000L, fundingSourceId = fundId); check(0L, 5_000L)
        add(TransactionType.REFUND, 500L, fundingSourceId = fundId); check(0L, 5_500L)
        add(TransactionType.TRANSFER, 700L); check(0L, 5_500L)
        add(TransactionType.EXPENSE, 900L, status = TransactionStatus.UNPAID); check(0L, 5_500L)
    }

    @Test
    fun deleteAndRestore_isLossless() = runTest {
        onboard()
        val id = addExpense(65_000L)
        val before = checkNotNull(dao.getTransactionById(id))

        val deleted = repo.deleteTransactions(setOf(id))

        assertThat(deleted).containsExactly(id)
        assertThat(essentials().paidPaise).isEqualTo(0L)
        assertThat(balance(UPI)).isEqualTo(0L)

        repo.restoreTransactions(deleted)

        assertThat(dao.getTransactionById(id)).isEqualTo(before)
        assertThat(essentials().leftPaise).isEqualTo(2_365_000L)
        assertThat(balance(UPI)).isEqualTo(-65_000L)
    }

    @Test
    fun salaryAndBillRows_cannotBeDeletedByHand() = runTest {
        onboard()
        addBill()
        val ids = dao.getAllTransactionsDirect().map { it.id }.toSet()

        val deleted = repo.deleteTransactions(ids)

        assertThat(deleted).isEmpty()
        assertThat(dao.getAllTransactionsDirect()).hasSize(2)
    }

    @Test
    fun bill_reservesBudgetThenPaysOnce() = runTest {
        onboard()
        val billId = addBill()
        assertThat(essentials().pendingPaise).isEqualTo(180_000L)
        assertThat(essentials().subcategories.sumOf { it.allocatedPaise }).isEqualTo(2_430_000L)
        val account = billAccount(billId)

        repo.markBillPaid(billId, paidAmountPaise = 82_000L)
        repo.markBillPaid(billId)

        assertThat(essentials().paidPaise).isEqualTo(82_000L)
        assertThat(essentials().pendingPaise).isEqualTo(0L)
        assertThat(balance(account)).isEqualTo(-82_000L)

        repo.markBillUnpaid(billId)

        assertThat(essentials().pendingPaise).isEqualTo(82_000L)
        assertThat(balance(account)).isEqualTo(0L)
    }

    @Test
    fun billLargerThanTheCategory_isRejectedAndLeavesNothingBehind() = runTest {
        onboard()
        val subs = dao.getAllSubcategoriesDirect().size

        assertRejected { addBill(amountPaise = 3_000_000L) }

        assertThat(dao.getAllSubcategoriesDirect()).hasSize(subs)
        assertThat(dao.getAllPlannedItemsDirect()).isEmpty()
    }

    @Test
    fun deletingABill_returnsItsAllocationToGeneral() = runTest {
        onboard()
        val billId = addBill()

        repo.deletePlannedItem(billId)

        assertThat(essentials().pendingPaise).isEqualTo(0L)
        assertThat(essentials().leftPaise).isEqualTo(2_430_000L)
        assertThat(essentials().subcategories.single { it.isGeneral }.leftPaise).isEqualTo(2_430_000L)
        assertThat(essentials().subcategories.map { it.name }).doesNotContain("Utilities")
    }

    @Test
    fun removingASubcategoryWithSpending_archivesItAndKeepsTheHistory() = runTest {
        onboard()
        val subId = repo.addSubcategory(CategoryKey.ESSENTIALS, "Coffee", 50_000L, isRecurring = false)
        add(TransactionType.EXPENSE, 20_000L, subId)

        repo.removeSubcategory(subId)

        assertThat(essentials().paidPaise).isEqualTo(20_000L)
        assertThat(essentials().leftPaise).isEqualTo(2_410_000L)
        assertThat(essentials().subcategories.map { it.id }).doesNotContain(subId)
        val general = essentials().subcategories.single { it.isGeneral }
        assertThat(general.totalAvailablePaise).isEqualTo(2_410_000L)
        val row = repo.getAllTransactions().first().single { it.subcategoryId == subId }
        assertThat(row.subcategoryName).isEqualTo("Coffee")
    }

    @Test
    fun removingAnUnusedSubcategory_deletesIt() = runTest {
        onboard()
        val subId = repo.addSubcategory(CategoryKey.ESSENTIALS, "Coffee", 50_000L, isRecurring = false)

        repo.removeSubcategory(subId)

        assertThat(dao.getAllSubcategoriesDirect().map { it.id }).doesNotContain(subId)
        assertThat(essentials().subcategories.single { it.isGeneral }.allocatedPaise).isEqualTo(2_430_000L)
    }

    @Test
    fun billReusingAnAdHocSubcategory_survivesTheNextSalary() = runTest {
        onboard()
        val subId = repo.addSubcategory(CategoryKey.ESSENTIALS, "Coffee", isRecurring = false)
        addBill(amountPaise = 50_000L, name = "Coffee")
        assertAllocationsAddUp()

        now += THIRTY_DAYS
        repo.creditSalary(SALARY)

        val sub = essentials().subcategories.single { it.id == subId }
        assertThat(sub.allocatedPaise).isEqualTo(50_000L)
        assertAllocationsAddUp()
    }

    @Test
    fun allocationsStayBalanced_throughBillAndSubcategoryChanges() = runTest {
        onboard()
        val billId = addBill()
        val extra = repo.addSubcategory(CategoryKey.ESSENTIALS, "Coffee", 50_000L, isRecurring = false)
        add(TransactionType.EXPENSE, 20_000L, extra)
        repo.removeSubcategory(extra)
        assertAllocationsAddUp()

        repo.updatePlannedBillDirect(billId, CategoryKey.COMMITMENTS, "Utilities", 100_000L, 12)
        assertAllocationsAddUp()

        repo.deletePlannedItem(billId)
        assertAllocationsAddUp()
    }

    @Test
    fun subcategoryNames_areValidated() = runTest {
        onboard()
        repo.addSubcategory(CategoryKey.ESSENTIALS, "Coffee")

        assertRejected { repo.addSubcategory(CategoryKey.ESSENTIALS, " coffee ") }
        assertRejected { repo.addSubcategory(CategoryKey.ESSENTIALS, "x".repeat(31)) }
    }

    @Test
    fun movingABill_doesNotRewritePaidHistory() = runTest {
        onboard()
        val billId = addBill()
        repo.markBillPaid(billId)

        repo.updatePlannedBillDirect(billId, CategoryKey.COMMITMENTS, "Utilities", 180_000L, 10)

        assertThat(essentials().paidPaise).isEqualTo(180_000L)
        assertThat(category(CategoryKey.COMMITMENTS).paidPaise).isEqualTo(0L)
        val row = repo.getAllTransactions().first().single { it.categoryKey != null }
        assertThat(row.categoryKey).isEqualTo(CategoryKey.ESSENTIALS)
    }

    @Test
    fun dashboard_updatesWhenOnlyBudgetsChange() = runTest {
        onboard()
        repo.getActiveCycleDashboard().test {
            assertThat(checkNotNull(awaitItem()).categories.first().allocatedPaise).isEqualTo(2_430_000L)

            repo.updatePlanCategorySplits(
                mapOf(
                    CategoryKey.ESSENTIALS to 5000,
                    CategoryKey.LIFESTYLE to 1000,
                    CategoryKey.COMMITMENTS to 500,
                    CategoryKey.SAFETY_NET to 1500,
                    CategoryKey.WEALTH_BUILDING to 2000,
                ),
                applyNow = true
            )

            var latest = checkNotNull(awaitItem())
            while (latest.categories.first().allocatedPaise != 2_700_000L) latest = checkNotNull(awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }
}
