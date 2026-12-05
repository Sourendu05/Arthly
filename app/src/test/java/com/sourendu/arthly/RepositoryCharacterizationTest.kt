package com.sourendu.arthly

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.database.ArthlyDao
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.repository.ArthlyRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

/**
 * Pins how the repository behaves today, as a regression net for the refactor.
 *
 * Tests named `knownBug_*` assert behaviour that is WRONG (IDs refer to the audit roadmap).
 * Whoever fixes one must flip its assertions to the correct expectation.
 */
@RunWith(AndroidJUnit4::class)
class RepositoryCharacterizationTest {

    private var now = Instant.parse("2026-12-05T12:00:00Z").toEpochMilli()

    private lateinit var db: ArthlyDatabase
    private lateinit var dao: ArthlyDao
    private lateinit var repo: ArthlyRepositoryImpl

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ArthlyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.dao()
        repo = ArthlyRepositoryImpl(dao, TimeProvider { now })
    }

    @After
    fun tearDown() = db.close()

    private suspend fun onboard() = repo.completeOnboarding(SALARY, salaryDay = 5)

    private suspend fun dashboard() = checkNotNull(repo.getActiveCycleDashboard().first())

    private suspend fun essentials() = dashboard().categories.first { it.key == CategoryKey.ESSENTIALS }

    private suspend fun balance(accountId: String) = checkNotNull(dao.getAccountById(accountId)).balancePaise

    private suspend fun addExpense(amountPaise: Long) = repo.addTransaction(
        type = TransactionType.EXPENSE,
        amountPaise = amountPaise,
        subcategoryId = OTHER_SUB,
        accountId = UPI,
    )

    private suspend fun addBill(): String = repo.addPlannedBillDirect(
        categoryKey = CategoryKey.ESSENTIALS,
        name = "Utilities",
        amountPaise = 180_000L,
        dueDayOfMonth = 10,
    )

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
        assertThat(income.type).isEqualTo(TransactionType.INCOME.name)
        assertThat(income.amountPaise).isEqualTo(SALARY)
        assertThat(income.createdAtMillis).isEqualTo(now)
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
    fun addExpense_lowersCategoryLeftAndAccountBalance() = runTest {
        onboard()

        addExpense(65_000L)

        assertThat(essentials().paidPaise).isEqualTo(65_000L)
        assertThat(essentials().leftPaise).isEqualTo(2_365_000L)
        assertThat(balance(UPI)).isEqualTo(-65_000L)
    }

    @Test
    fun deleteExpense_softDeletesAndReversesBalance() = runTest {
        onboard()
        val id = addExpense(65_000L)

        repo.deleteTransaction(id)

        assertThat(checkNotNull(dao.getTransactionById(id)).isDeleted).isTrue()
        assertThat(essentials().paidPaise).isEqualTo(0L)
        assertThat(balance(UPI)).isEqualTo(0L)
    }

    @Test
    fun addBill_reservesBudgetAsPending() = runTest {
        onboard()

        addBill()

        assertThat(essentials().pendingPaise).isEqualTo(180_000L)
        assertThat(essentials().paidPaise).isEqualTo(0L)
        // The bill's allocation is carved out of General, so the category total is unchanged.
        assertThat(essentials().allocatedPaise).isEqualTo(2_430_000L)
        assertThat(essentials().subcategories.sumOf { it.allocatedPaise }).isEqualTo(2_430_000L)
    }

    @Test
    fun markBillPaidThenUnpaid_movesPendingToPaidAndBack() = runTest {
        onboard()
        val billId = addBill()
        val accountId = dao.getAllTransactionsDirect().single { it.plannedItemId == billId }.accountId

        repo.markBillPaid(billId, paidAmountPaise = 82_000L)

        assertThat(essentials().paidPaise).isEqualTo(82_000L)
        assertThat(essentials().pendingPaise).isEqualTo(0L)
        assertThat(balance(accountId)).isEqualTo(-82_000L)

        repo.markBillUnpaid(billId)

        assertThat(essentials().paidPaise).isEqualTo(0L)
        assertThat(essentials().pendingPaise).isEqualTo(82_000L)
        assertThat(balance(accountId)).isEqualTo(0L)
        val tx = dao.getAllTransactionsDirect().single { it.plannedItemId == billId }
        assertThat(tx.status).isEqualTo(TransactionStatus.UNPAID.name)
    }

    @Test
    fun knownBug_C2_expenseWithoutCycleInventsSalary() = runTest {
        repo.ensureSeeded()

        addExpense(10_000L)

        assertThat(dashboard().salaryIncomePaise).isEqualTo(5_400_000L)
    }

    @Test
    fun knownBug_C3_refundDebitsAccount() = runTest {
        onboard()

        repo.addTransaction(TransactionType.REFUND, 10_000L, OTHER_SUB, UPI)

        // Should be +10_000: a refund returns money.
        assertThat(balance(UPI)).isEqualTo(-10_000L)
    }

    @Test
    fun knownBug_C3_markingPaidTwiceDebitsTwice() = runTest {
        onboard()
        val billId = addBill()
        val accountId = dao.getAllTransactionsDirect().single { it.plannedItemId == billId }.accountId

        repo.markBillPaid(billId)
        repo.markBillPaid(billId)

        // Should be -180_000.
        assertThat(balance(accountId)).isEqualTo(-360_000L)
    }

    private companion object {
        const val SALARY = 5_400_000L
        const val UPI = "acc_upi"
        const val OTHER_SUB = "sub_other_essentials"
        const val THIRTY_DAYS = 30L * 24 * 60 * 60 * 1000
    }
}
