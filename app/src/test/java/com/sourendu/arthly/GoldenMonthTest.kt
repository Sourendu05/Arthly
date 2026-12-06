package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * One whole month of the reference user (PRD sections 7 and 8): a Rs 54,000 salary on the 5th,
 * the starter split, rent, the Rs 1,800 utilities example, then the next salary closing the month.
 * Amounts are paise, so Rs 1,800 is 180_000.
 */
class GoldenMonthTest : LedgerTestBase() {

    private suspend fun sub(category: CategoryKey, name: String) =
        category(category).subcategories.first { it.name == name }

    @Test
    fun aFullMonth_fromSalaryToTheNextSalary() = runTest {
        // Salary credited: the starter 45/15/5/15/20 split of 54,000.
        onboard()
        assertThat(dashboard().categories.map { it.allocatedPaise })
            .containsExactly(2_430_000L, 810_000L, 270_000L, 810_000L, 1_080_000L).inOrder()
        assertThat(dashboard().unallocatedPaise).isEqualTo(0L)

        // Essentials: Rent 14,000 and Utilities 1,800 are carved out; General keeps the rest.
        val rent = addBill(1_400_000L, "Rent", dueDay = 7)
        val utilities = repo.addSubcategory(CategoryKey.ESSENTIALS, "Utilities", 180_000L, RolloverPolicy.CARRY_FORWARD)
        val internet = repo.addPlannedItem("Internet", 79_900L, utilities, dueDayOfMonth = 12)
        assertThat(sub(CategoryKey.ESSENTIALS, "Rent").allocatedPaise).isEqualTo(1_400_000L)
        assertThat(essentials().subcategories.single { it.isGeneral }.allocatedPaise).isEqualTo(850_000L)
        assertAllocationsAddUp()

        // Electricity 650 is paid and internet 799 is unpaid: 351 left, with 799 pending.
        add(TransactionType.EXPENSE, 65_000L, utilities)
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").leftPaise).isEqualTo(35_100L)
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").pendingPaise).isEqualTo(79_900L)

        // Paying the internet bill as 820 leaves 330, and nothing is pending any more.
        repo.markBillPaid(internet, paidAmountPaise = 82_000L)
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").leftPaise).isEqualTo(33_000L)
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").pendingPaise).isEqualTo(0L)

        // The rest of the month: rent on time, groceries, dinner out.
        repo.markBillPaid(rent)
        add(TransactionType.EXPENSE, 300_000L)
        add(TransactionType.EXPENSE, 100_000L, "sub_other_lifestyle")
        assertThat(essentials().leftPaise).isEqualTo(2_430_000L - 65_000L - 82_000L - 1_400_000L - 300_000L)
        assertThat(category(CategoryKey.LIFESTYLE).leftPaise).isEqualTo(710_000L)

        // Halfway through: what is left to spend, and the safe amount per remaining day.
        now = at("2026-12-20")
        val midMonth = dashboard()
        assertThat(midMonth.totalSpendLeftPaise).isEqualTo(583_000L + 710_000L + 270_000L)
        assertThat(midMonth.daysRemaining).isEqualTo(16)
        assertThat(midMonth.safePerDayPaise).isEqualTo(1_563_000L / 16)
        assertThat(midMonth.alerts).isEmpty()

        // Every rupee of salary is accounted for, and balances come straight from the ledger.
        val spent = 65_000L + 82_000L + 1_400_000L + 300_000L + 100_000L
        assertThat(dao.getAccountBalances().first().sumOf { it.balancePaise }).isEqualTo(SALARY - spent)
        assertAllocationsAddUp()

        // The next salary closes the month and rolls it over.
        now = at("2027-01-04")
        val firstCycle = dashboard().cycleId
        val secondCycle = repo.creditSalary(SALARY)

        // The old cycle is closed and keeps its numbers.
        assertThat(dao.getCycleById(firstCycle)!!.isClosed).isTrue()
        assertThat(dashboard().cycleId).isEqualTo(secondCycle)

        // Utilities carries its 330 into a fresh 1,800; other budgets simply reset.
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").carriedInPaise).isEqualTo(33_000L)
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").totalAvailablePaise).isEqualTo(213_000L)
        assertThat(sub(CategoryKey.ESSENTIALS, "Other").carriedInPaise).isEqualTo(0L)
        assertThat(category(CategoryKey.LIFESTYLE).allocatedPaise).isEqualTo(810_000L)
        assertThat(category(CategoryKey.LIFESTYLE).carriedInPaise).isEqualTo(0L)
        assertThat(category(CategoryKey.LIFESTYLE).leftPaise).isEqualTo(810_000L)

        // Rent and internet are due again, unpaid, at their planned amounts. Nothing is overdue yet.
        val instances = dao.getTransactionsForCycleDirect(secondCycle)
            .filter { it.status == TransactionStatus.UNPAID.name }
        assertThat(instances.map { it.amountPaise }).containsExactly(1_400_000L, 79_900L)
        assertThat(instances.all { it.movedFromCycleId == null }).isTrue()
        assertThat(sub(CategoryKey.ESSENTIALS, "Rent").leftPaise).isEqualTo(0L)
        assertThat(sub(CategoryKey.ESSENTIALS, "Utilities").leftPaise).isEqualTo(213_000L - 79_900L)
        assertThat(dashboard().upcomingBills.map { it.name }).containsExactly("Rent", "Internet").inOrder()
        assertAllocationsAddUp()
    }
}
