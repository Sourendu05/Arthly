package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.RolloverPolicy
import com.sourendu.arthly.model.domain.TransactionKind
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant

/** Salary cycles: windows, credit, rollover, bills and entry dates. */
class CycleEngineTest : LedgerTestBase() {

    private fun iso(millis: Long) = Instant.ofEpochMilli(millis).toString()

    private suspend fun utilities(allocated: Long = 180_000L, policy: RolloverPolicy = RolloverPolicy.CARRY_FORWARD) =
        repo.addSubcategory(CategoryKey.ESSENTIALS, "Utilities", allocated, policy)

    private suspend fun essentialsSub(name: String) = essentials().subcategories.first { it.name == name }

    // region Cycle window and days left

    @Test
    fun firstCycle_followsTheSalaryDay() = runTest {
        onboard()

        val state = dashboard()
        assertThat(state.cycleName).isEqualTo("5 Dec – 4 Jan")
        assertThat(iso(state.startDateMillis)).isEqualTo("2026-12-05T00:00:00Z")
        assertThat(iso(state.endDateMillis)).isEqualTo("2027-01-05T00:00:00Z")
        assertThat(state.daysRemaining).isEqualTo(31)
        assertThat(state.totalDays).isEqualTo(31)
        assertThat(state.salaryOverdueDays).isNull()
    }

    @Test
    fun firstCycleStartedMidMonth_endsAtTheNextSalaryDay() = runTest {
        now = at("2026-12-20")
        repo.completeOnboarding(SALARY, salaryDay = 1)

        assertThat(dashboard().cycleName).isEqualTo("20 Dec – 31 Dec")
        assertThat(dashboard().daysRemaining).isEqualTo(12)
    }

    @Test
    fun firstCycle_canStartInThePast() = runTest {
        now = at("2026-12-20")
        repo.completeOnboarding(SALARY, salaryDay = 1, startDateMillis = at("2026-12-01"))

        assertThat(dashboard().cycleName).isEqualTo("1 Dec – 31 Dec")
        assertThat(dashboard().daysRemaining).isEqualTo(12)
    }

    @Test
    fun daysRemaining_andTheOverdueSalaryAlert() = runTest {
        onboard()

        now = at("2027-01-04")
        assertThat(dashboard().daysRemaining).isEqualTo(1)
        assertThat(dashboard().salaryOverdueDays).isNull()
        assertThat(dashboard().alerts).isEmpty()

        now = at("2027-01-05")
        assertThat(dashboard().salaryOverdueDays).isEqualTo(0)
        assertThat(dashboard().alerts.first()).contains("due today")

        now = at("2027-01-09")
        assertThat(dashboard().daysRemaining).isEqualTo(0)
        assertThat(dashboard().salaryOverdueDays).isEqualTo(4)
        assertThat(dashboard().alerts.first()).isEqualTo("Your salary is 4 days late.")
    }

    @Test
    fun onboarding_rejectsBadInputAndWritesNothing() = runTest {
        assertRejected { repo.completeOnboarding(0L, salaryDay = 5) }
        assertRejected { repo.completeOnboarding(SALARY, salaryDay = 0) }
        assertRejected { repo.completeOnboarding(SALARY, salaryDay = 32) }

        assertThat(dao.getPlanSettingsDirect()).isNull()
        assertThat(dao.getAllCycles().first()).isEmpty()
    }

    // endregion

    // region Preview and credit

    @Test
    fun credit_usesThePlanSplits_fromTheNextCycle() = runTest {
        onboard()
        repo.updatePlanCategorySplits(
            mapOf(
                CategoryKey.ESSENTIALS to 5000, CategoryKey.LIFESTYLE to 1000, CategoryKey.COMMITMENTS to 500,
                CategoryKey.SAFETY_NET to 1500, CategoryKey.WEALTH_BUILDING to 2000,
            )
        )
        // The open cycle is untouched by a plan edit.
        assertThat(essentials().allocatedPaise).isEqualTo(2_430_000L)
        assertThat(repo.getPlan().first()!!.splitsBps.getValue(CategoryKey.ESSENTIALS)).isEqualTo(5000)

        now = at("2027-01-04")
        val preview = repo.previewSalaryCredit(SALARY)
        assertThat(preview.allocations.first().allocatedPaise).isEqualTo(2_700_000L)

        repo.creditSalary(SALARY)
        assertThat(essentials().allocatedPaise).isEqualTo(2_700_000L)
        assertAllocationsAddUp()
    }

    @Test
    fun preview_reportsErrorsAndWarnings_withoutWritingAnything() = runTest {
        onboard()
        val cycles = dao.getAllCycles().first().size

        assertThat(repo.previewSalaryCredit(0L).errors).isNotEmpty()
        assertThat(repo.previewSalaryCredit(SALARY, now + 3 * 86_400_000L).errors.single()).contains("future")
        assertThat(repo.previewSalaryCredit(SALARY, at("2026-12-01")).errors.single()).contains("before the current cycle")

        val sameDay = repo.previewSalaryCredit(SALARY)
        assertThat(sameDay.canCredit).isTrue()
        assertThat(sameDay.warnings.single()).contains("already credited today")

        now = at("2027-01-04")
        val hike = repo.previewSalaryCredit(SALARY + 1_000_000L)
        assertThat(hike.canCredit).isTrue()
        assertThat(hike.warnings.single()).contains("differs from your planned salary")
        assertThat(hike.cycleName).isEqualTo("4 Jan – 4 Feb")

        assertThat(dao.getAllCycles().first()).hasSize(cycles)
    }

    @Test
    fun checklistContributions_useEachFundsOwnMonthlyAmount_inTheNewCycle() = runTest {
        onboard()
        val emergency = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Emergency", 100_000L, null)
        val sip = repo.addGoalDirect(CategoryKey.WEALTH_BUILDING, "Index SIP", 250_000L, null)
        val skipped = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Travel", 70_000L, null)

        now = at("2027-01-04")
        val newCycle = repo.creditSalary(SALARY, contributionFundIds = setOf(emergency, sip))

        val contributions = dao.getTransactionsForCycleDirect(newCycle)
            .filter { it.type == TransactionType.CONTRIBUTION.name }
        assertThat(contributions.associate { it.fundId to it.amountPaise })
            .containsExactly(emergency, 100_000L, sip, 250_000L)
        assertThat(fundBalance(emergency)).isEqualTo(100_000L)
        assertThat(fundBalance(skipped)).isEqualTo(0L)
        assertThat(repo.getFunds().first().first { it.id == emergency }.isPaidThisCycle).isTrue()
    }

    @Test
    fun aChecklistContribution_canBeTurnedBackToPending() = runTest {
        onboard()
        val emergency = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Emergency", 100_000L, null)
        now = at("2027-01-04")
        repo.creditSalary(SALARY, contributionFundIds = setOf(emergency))

        repo.markGoalUnpaid(emergency)

        assertThat(fundBalance(emergency)).isEqualTo(0L)
        assertThat(repo.getFunds().first().first { it.id == emergency }.isPaidThisCycle).isFalse()
    }

    // endregion

    // region Bills

    @Test
    fun billDueDates_fallInsideTheCycle() = runTest {
        onboard()
        val early = addBill(10_000L, "Early", dueDay = 3)
        val late = addBill(10_000L, "Late", dueDay = 28)

        suspend fun dueOf(billId: String) =
            dao.getTransactionsForCycle(dashboardCycleId()).first().first { it.plannedItemId == billId }.dueDateMillis
        // Cycle is 5 Dec - 4 Jan: the 3rd can only be 3 Jan, and a bill is overdue only once its day has passed.
        assertThat(iso(dueOf(early)!!)).isEqualTo("2027-01-03T23:59:59.999Z")
        assertThat(iso(dueOf(late)!!)).isEqualTo("2026-12-28T23:59:59.999Z")
        assertThat(dashboard().alerts.none { it.contains("overdue") }).isTrue()
    }

    private suspend fun dashboardCycleId() = dashboard().cycleId

    @Test
    fun upcomingBills_areTheNextThreeUnpaid_mostUrgentFirst() = runTest {
        onboard()
        addBill(10_000L, "B20", dueDay = 20)
        val b10 = addBill(10_000L, "B10", dueDay = 10)
        addBill(10_000L, "B25", dueDay = 25)
        addBill(10_000L, "B15", dueDay = 15)

        assertThat(dashboard().upcomingBills.map { it.name }).containsExactly("B10", "B15", "B20").inOrder()

        repo.markBillPaid(b10)

        assertThat(dashboard().upcomingBills.map { it.name }).containsExactly("B15", "B20", "B25").inOrder()
    }

    @Test
    fun billStatus_belongsToTheOpenCycle() = runTest {
        onboard()
        val billId = addBill()
        repo.markBillPaid(billId)
        assertThat(repo.getPlannedItems().first().single().isPaid).isTrue()

        now = at("2027-01-04")
        repo.creditSalary(SALARY)

        val bill = repo.getPlannedItems().first().single()
        assertThat(bill.isPaid).isFalse()
        assertThat(iso(bill.dueDateMillis)).isEqualTo("2027-01-10T23:59:59.999Z")
    }

    // endregion

    // region Rollover

    @Test
    fun carryForward_addsLeftoversToTheNextCycle_andUnpaidBillsFollowAsOverdue() = runTest {
        onboard()
        val utilitiesId = utilities()
        add(TransactionType.EXPENSE, 65_000L, utilitiesId)
        val rentId = addBill(1_400_000L, "Rent")
        val firstCycle = dashboard().cycleId

        now = at("2027-01-04")
        val secondCycle = repo.creditSalary(SALARY)

        // Utilities: 1,800 allocated, 650 spent, so 1,150 carries into a new 1,800.
        assertThat(essentialsSub("Utilities").carriedInPaise).isEqualTo(115_000L)
        assertThat(essentialsSub("Utilities").leftPaise).isEqualTo(180_000L + 115_000L)
        // One-off budgets reset instead.
        assertThat(essentialsSub("Other").carriedInPaise).isEqualTo(0L)

        // Rent is unpaid: last cycle's bill moves over as overdue, next to the new month's one.
        val instances = dao.getTransactionsForCycleDirect(secondCycle).filter { it.plannedItemId == rentId }
        assertThat(instances).hasSize(2)
        assertThat(instances.count { it.movedFromCycleId == firstCycle }).isEqualTo(1)
        assertThat(instances.all { it.status == TransactionStatus.UNPAID.name }).isTrue()
        assertThat(dashboard().alerts).contains("1 bill is overdue.")
        // The unpaid month is still owed, so its budget carries too and nothing is overspent.
        assertThat(essentialsSub("Rent").leftPaise).isEqualTo(0L)
        assertAllocationsAddUp()
    }

    @Test
    fun generalAndOther_neverCarryADeficit_evenIfOldDataSaysCarryForward() = runTest {
        onboard()
        // Reproduce data written by the first version, where Commitments' "Other" carried forward.
        val otherId = "sub_other_commitments"
        val cycle = dashboard().cycleId
        dao.insertPlanSubAllocations(
            listOf(dao.getPlanSubAllocationsDirect().first { it.subcategoryId == otherId }
                .copy(rolloverPolicy = RolloverPolicy.CARRY_FORWARD.name))
        )
        dao.updateSubBudget(
            dao.getSubBudget(cycle, otherId)!!.copy(rolloverPolicy = RolloverPolicy.CARRY_FORWARD.name)
        )
        add(TransactionType.EXPENSE, 50_000L, otherId)

        now = at("2027-01-04")
        repo.creditSalary(SALARY)

        val commitments = category(CategoryKey.COMMITMENTS)
        assertThat(commitments.subcategories.first { it.id == otherId }.carriedInPaise).isEqualTo(0L)
        assertThat(commitments.carriedInPaise).isEqualTo(0L)
        assertThat(commitments.totalAvailablePaise).isEqualTo(commitments.allocatedPaise)
    }

    @Test
    fun freshOnboarding_givesSharedBucketsNoCarryPolicy() = runTest {
        onboard()

        val plan = dao.getPlanSubAllocationsDirect()
        val shared = dao.getAllSubcategoriesDirect().filter { it.isGeneral || it.name == "Other" }
        assertThat(shared).isNotEmpty()
        shared.forEach { sub ->
            assertThat(plan.first { it.subcategoryId == sub.id }.rolloverPolicy).isEqualTo(RolloverPolicy.RESET.name)
        }
    }

    @Test
    fun overspending_carriesForwardAsANegative() = runTest {
        onboard()
        val subId = utilities()
        add(TransactionType.EXPENSE, 200_000L, subId)

        now = at("2027-01-04")
        repo.creditSalary(SALARY)

        assertThat(essentialsSub("Utilities").carriedInPaise).isEqualTo(-20_000L)
        assertThat(essentialsSub("Utilities").leftPaise).isEqualTo(160_000L)
    }

    @Test
    fun sweep_topsUpOnlyAnExplicitlyLinkedFund() = runTest {
        onboard()
        val fundId = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Emergency", 100_000L, null)
        val groceries = repo.addSubcategory(CategoryKey.ESSENTIALS, "Groceries", 500_000L, RolloverPolicy.SWEEP_TO_FUND)
        add(TransactionType.EXPENSE, 200_000L, groceries)
        val firstCycle = dashboard().cycleId

        now = at("2027-01-04")
        repo.creditSalary(SALARY)
        // Nothing is linked, so nothing is swept and nothing is invented.
        assertThat(fundBalance(fundId)).isEqualTo(0L)
        assertThat(dao.getEveryTransactionInCycle(firstCycle).none { it.kind == TransactionKind.ROLLOVER.name }).isTrue()

        // Link the fund, then close another cycle.
        val plan = dao.getPlanSubAllocationsDirect().first { it.subcategoryId == groceries }
        dao.insertPlanSubAllocations(listOf(plan.copy(linkedFundId = fundId)))
        add(TransactionType.EXPENSE, 100_000L, groceries)
        val secondCycle = dashboard().cycleId
        now = at("2027-02-04")
        repo.creditSalary(SALARY)

        // 5,000 allocated, 1,000 spent: 4,000 goes into the fund, recorded in the cycle it came from.
        assertThat(fundBalance(fundId)).isEqualTo(400_000L)
        val sweep = dao.getEveryTransactionInCycle(secondCycle).single { it.kind == TransactionKind.ROLLOVER.name }
        assertThat(sweep.amountPaise).isEqualTo(400_000L)
        assertThat(repo.deleteTransactions(setOf(sweep.id))).isEmpty()
        assertThat(essentialsSub("Groceries").carriedInPaise).isEqualTo(0L)
    }

    @Test
    fun creditOnTheSameDay_replacesTheCycleWithoutDoublingCarryForward() = runTest {
        onboard()
        addBill(1_400_000L, "Rent")

        repo.creditSalary(SALARY)

        assertThat(essentialsSub("Rent").carriedInPaise).isEqualTo(0L)
        assertThat(essentialsSub("Rent").allocatedPaise).isEqualTo(1_400_000L)
        assertAllocationsAddUp()
    }

    @Test
    fun backdatedCredit_movesEntriesLoggedSinceTheSalaryDate_beforeLeftoversAreWorkedOut() = runTest {
        now = at("2026-11-05")
        onboard()
        val subId = utilities()
        now = at("2026-12-03")
        add(TransactionType.EXPENSE, 40_000L, subId)
        // Salary was expected on the 5th but arrives on the 7th, so the user keeps logging meanwhile.
        now = at("2026-12-07")
        add(TransactionType.EXPENSE, 60_000L, subId, dateMillis = at("2026-12-06"))
        add(TransactionType.EXPENSE, 10_000L, subId)
        val oldCycle = dashboard().cycleId

        val newCycle = repo.creditSalary(SALARY, dateMillis = at("2026-12-05"))

        assertThat(dao.getTransactionsForCycleDirect(oldCycle).map { it.amountPaise }.filter { it != SALARY })
            .containsExactly(40_000L)
        val moved = dao.getTransactionsForCycleDirect(newCycle).filter { it.movedFromCycleId == oldCycle }
        assertThat(moved.map { it.amountPaise }).containsExactly(60_000L, 10_000L)
        // Only the entry that stayed counts against the old cycle: 1,800 - 400 carries over.
        assertThat(essentialsSub("Utilities").carriedInPaise).isEqualTo(140_000L)
        assertThat(essentialsSub("Utilities").paidPaise).isEqualTo(70_000L)
        assertThat(dashboard().cycleName).isEqualTo("5 Dec – 4 Jan")
    }

    // endregion

    // region Entry dates

    @Test
    fun futureDatedEntry_staysUnpaid() = runTest {
        onboard()

        val id = addExpense(30_000L, dateMillis = at("2026-12-09"))

        assertThat(dao.getTransactionById(id)!!.status).isEqualTo(TransactionStatus.UNPAID.name)
        assertThat(essentials().pendingPaise).isEqualTo(30_000L)
        assertThat(essentials().paidPaise).isEqualTo(0L)
    }

    @Test
    fun firstDayOfACycleStartedMidDay_acceptsEntriesForThatDay() = runTest {
        onboard()
        // Cycles written by the first version began at the credit's time of day, not at midnight.
        val cycle = dao.getCycleById(dashboard().cycleId)!!
        dao.updateCycle(cycle.copy(startDateMillis = at("2026-12-05") + 3 * 60 * 60 * 1000))

        // The date picker places an earlier day at noon.
        val id = addExpense(30_000L, dateMillis = at("2026-12-05"))

        assertThat(dao.getTransactionById(id)).isNotNull()
        assertRejected { addExpense(30_000L, dateMillis = at("2026-12-04")) }
    }

    @Test
    fun entryBeforeTheOpenCycle_isRejected() = runTest {
        onboard()

        assertRejected { addExpense(30_000L, dateMillis = at("2026-12-04")) }

        val today = addExpense(30_000L)
        assertThat(dao.getTransactionById(today)!!.status).isEqualTo(TransactionStatus.PAID.name)
    }

    // endregion
}
