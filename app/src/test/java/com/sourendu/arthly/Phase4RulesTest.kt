package com.sourendu.arthly

import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.domain.AmountInput
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.CsvExporter
import com.sourendu.arthly.model.domain.CsvRow
import com.sourendu.arthly.model.domain.TransactionDraft
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.ZoneOffset

class Phase4RulesTest : LedgerTestBase() {

    private suspend fun fundSubId(fundId: String) = dao.getFundById(fundId)!!.subcategoryId

    private fun draft(
        amountPaise: Long,
        dateMillis: Long = now,
        note: String = ""
    ) = TransactionDraft(
        TransactionType.EXPENSE, amountPaise, OTHER_SUB, UPI, TransactionStatus.PAID, dateMillis, note
    )

    @Test
    fun typeRules_keepSpendingAndSavingApart() = runTest {
        onboard()
        val fund = repo.addGoalDirect(CategoryKey.SAFETY_NET, "Emergency", 100_000L, null)
        val fundSub = fundSubId(fund)

        assertRejected { add(TransactionType.EXPENSE, 1_000L, fundSub) }
        assertRejected { add(TransactionType.CONTRIBUTION, 1_000L, OTHER_SUB) }
        assertRejected { add(TransactionType.WITHDRAWAL, 1_000L, fundSub) }

        add(TransactionType.CONTRIBUTION, 50_000L, fundSub)
        assertRejected { add(TransactionType.EXPENSE, 60_000L, fundingSourceId = fund) }
        add(TransactionType.EXPENSE, 20_000L, fundingSourceId = fund)
        assertThat(fundBalance(fund)).isEqualTo(30_000L)
    }

    @Test
    fun income_raisesUnallocated_andGoesWhenDeleted() = runTest {
        onboard()
        val before = dashboard()
        val id = add(TransactionType.INCOME, 250_000L)

        val after = dashboard()
        assertThat(after.extraIncomePaise).isEqualTo(250_000L)
        assertThat(after.unallocatedPaise).isEqualTo(before.unallocatedPaise + 250_000L)
        assertThat(after.totalSpendLeftPaise).isEqualTo(before.totalSpendLeftPaise)

        repo.deleteTransaction(id)
        assertThat(dashboard().unallocatedPaise).isEqualTo(before.unallocatedPaise)
    }

    @Test
    fun aFutureExpense_isNotListedAsABill() = runTest {
        onboard()
        addExpense(1_000L, dateMillis = at("2026-12-20"))

        assertThat(dashboard().upcomingBills).isEmpty()
        assertThat(essentials().pendingPaise).isEqualTo(1_000L)
    }

    @Test
    fun editing_changesTheFigures_andOnlyClosedCyclesAreLogged() = runTest {
        onboard()
        val id = addExpense(10_000L)
        repo.editTransaction(id, draft(15_000L, note = "fixed"))
        assertThat(essentials().paidPaise).isEqualTo(15_000L)
        assertThat(repo.getTransactionEdits(id).first()).isEmpty()

        now = at("2027-01-05")
        repo.creditSalary(SALARY)
        repo.editTransaction(id, draft(12_000L, dateMillis = at("2026-12-05"), note = "fixed"))

        val edits = repo.getTransactionEdits(id).first()
        assertThat(edits.single().summary).contains("Amount: ₹150 → ₹120")
        assertThat(essentials().paidPaise).isEqualTo(0L)
        assertRejected { repo.editTransaction(id, draft(12_000L, dateMillis = at("2027-01-20"))) }
    }

    @Test
    fun subcategoryBudget_comesOutOfGeneral() = runTest {
        onboard()
        val bill = addBill(amountPaise = 180_000L)
        val subId = dao.getAllPlannedItemsDirect().first { it.id == bill }.subcategoryId

        repo.setSubcategoryBudget(subId, 200_000L)
        assertAllocationsAddUp()
        assertThat(essentials().subcategories.first { it.id == subId }.allocatedPaise).isEqualTo(200_000L)

        assertRejected { repo.setSubcategoryBudget(subId, 100_000_000L) }
        assertRejected { repo.setSubcategoryBudget(OTHER_SUB, 100L) }
    }

    @Test
    fun billsAndGoals_neverTakeOverAnExistingName() = runTest {
        onboard()
        addBill(name = "Rent")

        assertRejected { addBill(name = "rent") }
        assertRejected { addBill(name = "Other") }
        assertRejected { repo.addPlannedBillDirect(CategoryKey.SAFETY_NET, "X", 100L, 5) }
        assertRejected { repo.addGoalDirect(CategoryKey.ESSENTIALS, "Y", 100L, null) }
    }

    @Test
    fun aSkippedBill_canBeBroughtBack() = runTest {
        onboard()
        val bill = addBill()

        repo.skipBill(bill)
        val skipped = repo.getPlannedItems().first().single()
        assertThat(skipped.isSkipped).isTrue()
        assertThat(skipped.isOverdue).isFalse()

        repo.markBillUnpaid(bill)
        assertThat(repo.getPlannedItems().first().single().isSkipped).isFalse()
    }

    @Test
    fun identicalEntriesWithinAMinute_areNoticed() = runTest {
        onboard()
        assertThat(repo.isRecentDuplicate(draft(500L))).isFalse()
        addExpense(500L)
        assertThat(repo.isRecentDuplicate(draft(500L))).isTrue()
        now += 61_000L
        assertThat(repo.isRecentDuplicate(draft(500L))).isFalse()
    }

    @Test
    fun csv_quotesText_andDefusesFormulas() {
        val csv = CsvExporter.export(
            listOf(
                CsvRow(
                    at("2026-12-05"), TransactionType.EXPENSE, "Essentials", "=HYPERLINK(1)",
                    125_050L, "UPI", TransactionStatus.PAID, "a \"quoted\", note"
                )
            ),
            ZoneOffset.UTC
        )

        assertThat(csv.lines()[1]).isEqualTo(
            "2026-12-05 12:00,EXPENSE,\"Essentials\",\"'=HYPERLINK(1)\",1250.50," +
                "\"UPI\",PAID,\"a \"\"quoted\"\", note\""
        )
    }

    @Test
    fun amountInput_acceptsOnlyTwoDecimals() {
        assertThat(AmountInput.accept("12", "12.")).isEqualTo("12.")
        assertThat(AmountInput.accept("12.5", "12.50")).isEqualTo("12.50")
        assertThat(AmountInput.accept("12.50", "12.505")).isEqualTo("12.50")
        assertThat(AmountInput.accept("1", "1..")).isEqualTo("1")
        assertThat(AmountInput.accept("1", "-1")).isEqualTo("1")
        assertThat(AmountInput.accept("123456789", "1234567890")).isEqualTo("123456789")
        assertThat(AmountInput.toPaise("1250.5")).isEqualTo(125_050L)
        assertThat(AmountInput.add("12.50", 100)).isEqualTo("112.50")
    }
}
