package com.sourendu.arthly

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.database.ArthlyDao
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.domain.BudgetRuleException
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.domain.TransactionStatus
import com.sourendu.arthly.model.domain.TransactionType
import com.sourendu.arthly.model.repository.ArthlyRepositoryImpl
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A real in-memory database with a fixed clock in UTC, so dates and cycle windows are exact.
 * The default clock is 5 Dec 2026, noon.
 */
@RunWith(AndroidJUnit4::class)
abstract class LedgerTestBase {

    protected var now: Long = at("2026-12-05")

    private val time = object : TimeProvider {
        override fun nowMillis(): Long = now
        override fun zone(): ZoneId = ZoneOffset.UTC
    }

    protected lateinit var db: ArthlyDatabase
    protected lateinit var dao: ArthlyDao
    protected lateinit var repo: ArthlyRepositoryImpl

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ArthlyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.dao()
        repo = ArthlyRepositoryImpl(db, time)
    }

    @After
    fun tearDown() = db.close()

    /** Noon UTC on [date] ("2026-12-05"). */
    protected fun at(date: String): Long = LocalDate.parse(date).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    protected fun today(): String = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate().toString()

    /** PRD invariants 1 and 2 for the open cycle, archived subcategories included. */
    protected suspend fun assertAllocationsAddUp() {
        val cycle = dao.getActiveCycleDirect() ?: return
        val categories = dao.getCategoryBudgetsForCycleDirect(cycle.id)
        assertThat(categories.sumOf { it.allocatedPaise } + cycle.unallocatedPaise).isEqualTo(cycle.salaryIncomePaise)
        val categoryOf = dao.getAllSubcategoriesDirect().associate { it.id to it.categoryKey }
        val subs = dao.getSubBudgetsForCycleDirect(cycle.id)
        categories.forEach { category ->
            val inCategory = subs.filter { categoryOf[it.subcategoryId] == category.categoryKey }
            assertThat(inCategory.sumOf { it.allocatedPaise + it.movedInPaise - it.movedOutPaise })
                .isEqualTo(category.allocatedPaise)
        }
    }

    protected suspend fun onboard(startDateMillis: Long? = null) =
        repo.completeOnboarding(SALARY, salaryDay = 5, startDateMillis = startDateMillis)

    protected suspend fun dashboard() = checkNotNull(repo.getActiveCycleDashboard().first())

    protected suspend fun category(key: CategoryKey) = dashboard().categories.first { it.key == key }

    protected suspend fun essentials() = category(CategoryKey.ESSENTIALS)

    protected suspend fun balance(accountId: String) =
        dao.getAccountBalances().first().first { it.id == accountId }.balancePaise

    protected suspend fun fundBalance(fundId: String) =
        dao.getFundBalances().first().first { it.id == fundId }.balancePaise

    protected suspend fun add(
        type: TransactionType,
        amountPaise: Long,
        subcategoryId: String = OTHER_SUB,
        fundingSourceId: String? = null,
        status: TransactionStatus = TransactionStatus.PAID,
        dateMillis: Long? = null,
    ) = repo.addTransaction(
        type, amountPaise, subcategoryId, UPI,
        status = status, dateMillis = dateMillis, fundingSourceId = fundingSourceId
    )

    protected suspend fun addExpense(amountPaise: Long, dateMillis: Long? = null) =
        add(TransactionType.EXPENSE, amountPaise, dateMillis = dateMillis)

    protected suspend fun addBill(amountPaise: Long = 180_000L, name: String = "Utilities", dueDay: Int = 10): String =
        repo.addPlannedBillDirect(CategoryKey.ESSENTIALS, name, amountPaise, dueDayOfMonth = dueDay)

    protected suspend fun billAccount(billId: String) =
        dao.getAllTransactionsDirect().first { it.plannedItemId == billId }.accountId

    protected suspend inline fun assertRejected(block: () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertThat(error).isInstanceOf(BudgetRuleException::class.java)
    }

    protected companion object {
        const val SALARY = 5_400_000L
        const val UPI = "acc_upi"
        const val BANK = "acc_bank"
        const val OTHER_SUB = "sub_other_essentials"
        const val THIRTY_DAYS = 30L * 24 * 60 * 60 * 1000
    }
}
