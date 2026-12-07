package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CycleInfo
import com.sourendu.arthly.model.domain.DashboardCalculator
import com.sourendu.arthly.model.domain.DashboardInput
import com.sourendu.arthly.model.domain.LedgerEntry
import com.sourendu.arthly.model.domain.PlannedBill
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.Spend
import com.sourendu.arthly.model.domain.SubBudget
import com.sourendu.arthly.model.domain.SubcategoryInfo
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** The dashboard arithmetic on its own, with no database. */
class DashboardCalculatorTest {

    private fun day(date: String) = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private val cycle = CycleInfo(
        id = "c", name = "Dec", startDateMillis = day("2026-12-05"), endDateMillis = day("2027-01-05"),
        salaryIncomePaise = 1_000_000L, unallocatedPaise = 0L, isClosed = false
    )

    private fun sub(id: String, archived: Boolean = false, general: Boolean = false) =
        SubcategoryInfo(id, CategoryKey.ESSENTIALS, id, general, archived, isRecurring = true)

    private fun budget(subId: String, allocated: Long, carried: Long = 0L) =
        SubBudget(subId, allocated, carried, 0L, 0L, RolloverPolicy.RESET)

    private fun bill(id: String, due: String, status: TransactionStatus = TransactionStatus.UNPAID, billId: String? = id) =
        LedgerEntry(
            id = id, cycleId = "c", type = TransactionType.EXPENSE, status = status, amountPaise = 100L,
            dateMillis = day(due), subcategoryId = "rent", categoryKey = CategoryKey.ESSENTIALS,
            accountId = "a", fundingSourceId = null, plannedItemId = billId, dueDateMillis = day(due), note = id,
            kind = TransactionKind.PLANNED, createdAtMillis = 0L, fundId = null, movedFromCycleId = null,
            createdByCreditOf = null
        )

    private fun input(
        subs: List<SubcategoryInfo> = listOf(sub("rent")),
        budgets: List<SubBudget> = emptyList(),
        spend: List<Spend> = emptyList(),
        allocation: Long = 500_000L,
        entries: List<LedgerEntry> = emptyList()
    ) = DashboardInput(
        cycle = cycle,
        categoryAllocations = mapOf(CategoryKey.ESSENTIALS to allocation),
        subBudgets = budgets,
        spend = spend,
        subcategories = subs,
        funds = emptyList(),
        accounts = emptyList(),
        entries = entries
    )

    private fun calculate(input: DashboardInput, today: String = "2026-12-10") =
        DashboardCalculator.calculate(input, day(today), ZoneOffset.UTC)

    @Test
    fun archivedSubcategories_leaveTheRowsButStillCount() {
        val state = calculate(
            input(
                subs = listOf(sub("rent"), sub("old", archived = true)),
                budgets = listOf(budget("rent", 100_000L), budget("old", 0L, carried = 5_000L)),
                spend = listOf(Spend("old", CategoryKey.ESSENTIALS, paidPaise = 20_000L, pendingPaise = 1_000L))
            )
        )

        val essentials = state.categories.first()
        assertThat(essentials.subcategories.map { it.id }).containsExactly("rent")
        assertThat(essentials.paidPaise).isEqualTo(20_000L)
        assertThat(essentials.carriedInPaise).isEqualTo(5_000L)
        assertThat(essentials.leftPaise).isEqualTo(500_000L + 5_000L - 20_000L - 1_000L)
    }

    @Test
    fun overspending_isAlertedAndNeverGivesASafeAmount() {
        val state = calculate(
            input(spend = listOf(Spend("rent", CategoryKey.ESSENTIALS, paidPaise = 600_000L, pendingPaise = 0L)))
        )

        assertThat(state.alerts).containsExactly("Essentials is over budget by ₹1,000.")
        assertThat(state.totalSpendLeftPaise).isEqualTo(-100_000L)
        assertThat(state.safePerDayPaise).isEqualTo(0L)
    }

    @Test
    fun upcomingBills_areUnpaidOnes_soonestFirst_andOverdueOnesAreCounted() {
        val state = calculate(
            input(
                entries = listOf(
                    bill("late", "2026-12-28"),
                    bill("paid", "2026-12-06", status = TransactionStatus.PAID),
                    bill("overdue", "2026-12-07"),
                    bill("soon", "2026-12-12"),
                    bill("later", "2026-12-20")
                )
            )
        )

        assertThat(state.upcomingBills.map { it.name }).containsExactly("overdue", "soon", "later").inOrder()
        assertThat(state.upcomingBills.first().isOverdue).isTrue()
        assertThat(state.alerts).contains("1 bill is overdue.")
    }

    @Test
    fun aBillShowsItsOldestUnpaidInstance_elseTheLatestPaidOne() {
        val planned = listOf(PlannedBill("rent-bill", "Rent", 100L, "rent", dueDayOfMonth = 7))
        fun status(vararg rows: LedgerEntry) =
            DashboardCalculator.billStatuses(planned, listOf(sub("rent")), rows.toList(), day("2026-12-10")).single()

        val withUnpaid = status(
            bill("new", "2027-01-01", billId = "rent-bill"),
            bill("old", "2026-12-07", billId = "rent-bill")
        )
        assertThat(withUnpaid.transactionId).isEqualTo("old")
        assertThat(withUnpaid.isOverdue).isTrue()

        val allPaid = status(
            bill("first", "2026-12-07", TransactionStatus.PAID, "rent-bill"),
            bill("second", "2026-12-08", TransactionStatus.PAID, "rent-bill")
        )
        assertThat(allPaid.transactionId).isEqualTo("second")
        assertThat(allPaid.isPaid).isTrue()
        assertThat(allPaid.isOverdue).isFalse()
    }
}
