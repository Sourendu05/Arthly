package com.sourendu.arthly

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.Migrations
import com.sourendu.arthly.model.domain.CategoryKey
import com.sourendu.arthly.model.domain.TransactionKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Upgrades a version 2 database holding the kind of damage version 2 could produce.
 *
 * The pinned identity hashes fail the test if entities change without a version bump (the build
 * would otherwise silently rewrite the exported schema).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ArthlyDatabase::class.java,
    )

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun dirtyVersion2Data_survivesUpgrade() = runTest {
        // Absolute path: Room 2.8's helper rejects a bare name once it resolves it to a full path.
        val dbPath = context.getDatabasePath(DB_NAME).absolutePath

        helper.createDatabase(dbPath, 2).apply {
            assertThat(identityHash()).isEqualTo(V2_HASH)
            seedDirtyData()
            close()
        }

        val migrated = helper.runMigrationsAndValidate(dbPath, 3, true, *Migrations.ALL)
        assertThat(migrated.identityHash()).isEqualTo(V3_HASH)
        assertThat(migrated.count("SELECT COUNT(*) FROM pragma_foreign_key_check")).isEqualTo(0)
        migrated.close()

        val db = Room.databaseBuilder(context, ArthlyDatabase::class.java, dbPath)
            .addMigrations(*Migrations.ALL)
            .build()
        try {
            assertThat(db.openHelper.writableDatabase.identityHash()).isEqualTo(V5_HASH)
            val dao = db.dao()
            val txs = dao.getAllTransactionsDirect().associateBy { it.id }
            val subs = dao.getAllSubcategoriesDirect().associateBy { it.id }

            // Nothing live was lost; only the unpaid duplicate bill instance is gone.
            assertThat(txs.keys).containsExactly("salary", "orphanSub", "deletedBill", "fromGoneFund", "paidBill", "contrib")

            assertThat(txs.getValue("salary").kind).isEqualTo(TransactionKind.SALARY)
            assertThat(txs.getValue("salary").subcategoryId).isNull()
            assertThat(txs.getValue("salary").categoryKeySnapshot).isNull()

            assertThat(subs.getValue("gone_sub").isArchived).isTrue()
            assertThat(txs.getValue("orphanSub").categoryKeySnapshot).isEqualTo(CategoryKey.LIFESTYLE)

            assertThat(txs.getValue("deletedBill").plannedItemId).isNull()
            assertThat(txs.getValue("deletedBill").kind).isEqualTo(TransactionKind.USER)

            assertThat(txs.getValue("fromGoneFund").fundingSourceId).isEqualTo("gone_fund")
            assertThat(dao.getActiveFundsDirect().map { it.id }).containsExactly("fund1")

            assertThat(txs.getValue("paidBill").kind).isEqualTo(TransactionKind.PLANNED)
            assertThat(txs.getValue("contrib").fundId).isEqualTo("fund1")

            // Balances come from the ledger, not from the drifted stored totals (999 and 777).
            val accounts = dao.getAccountBalances().first().associate { it.id to it.balancePaise }
            assertThat(accounts.getValue("acc_bank")).isEqualTo(5_000_000L - 100L - 200L - 400L - 500L)
            val funds = dao.getFundBalances().first().associate { it.id to it.balancePaise }
            assertThat(funds.getValue("fund1")).isEqualTo(500L)

            // The deleted bill's leftover subcategory gives its money back to General.
            assertThat(subs.getValue("leftover").isArchived).isTrue()
            val budgets = dao.getSubBudgetsForCycleDirect("c1").associate { it.subcategoryId to it.allocatedPaise }
            assertThat(budgets.getValue("leftover")).isEqualTo(0L)
            assertThat(budgets.getValue("gen_ess")).isEqualTo(1_000L + 300L)
        } finally {
            db.close()
        }
    }

    @Test
    fun version3Database_gainsTheCreditLinkColumns() = runTest {
        val dbPath = context.getDatabasePath("migration-v3.db").absolutePath

        helper.createDatabase(dbPath, 3).apply {
            assertThat(identityHash()).isEqualTo(V3_HASH)
            execSQL("INSERT INTO accounts VALUES ('acc_bank', 'Bank Account', 'BANK_ACCOUNT', 0)")
            execSQL("INSERT INTO budget_cycles VALUES ('c1', 'Dec', 1, 2, 5000000, 0, 0, NULL)")
            execSQL("INSERT INTO subcategories VALUES ('s1', 'ESSENTIALS', 'Rent', 0, 1, 1, 0)")
            execSQL(
                "INSERT INTO transactions (id, cycleId, type, status, amountPaise, dateMillis, subcategoryId, " +
                    "categoryKeySnapshot, accountId, note, isDeleted, createdAtMillis, kind) " +
                    "VALUES ('t1', 'c1', 'EXPENSE', 'PAID', 100, 1, 's1', 'ESSENTIALS', 'acc_bank', '', 0, 1, 'USER')"
            )
            close()
        }

        val migrated = helper.runMigrationsAndValidate(dbPath, 4, true, *Migrations.ALL)
        try {
            assertThat(migrated.identityHash()).isEqualTo(V4_HASH)
            assertThat(migrated.count("SELECT COUNT(*) FROM transactions WHERE id = 't1' AND amountPaise = 100")).isEqualTo(1)
            assertThat(migrated.count("SELECT COUNT(*) FROM transactions WHERE movedFromCycleId IS NULL AND createdByCreditOf IS NULL")).isEqualTo(1)
            assertThat(migrated.count("SELECT COUNT(*) FROM budget_cycles WHERE previousCycleId IS NULL")).isEqualTo(1)
            assertThat(migrated.count("SELECT COUNT(*) FROM subcategories WHERE isArchived = 1 AND archivedByCreditOf IS NULL")).isEqualTo(1)
            assertThat(migrated.count("SELECT COUNT(*) FROM pragma_foreign_key_check")).isEqualTo(0)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun version4Database_gainsTheEditLog() = runTest {
        val dbPath = context.getDatabasePath("migration-v4.db").absolutePath
        helper.createDatabase(dbPath, 4).apply {
            assertThat(identityHash()).isEqualTo(V4_HASH)
            close()
        }

        val migrated = helper.runMigrationsAndValidate(dbPath, 5, true, *Migrations.ALL)
        try {
            assertThat(migrated.identityHash()).isEqualTo(V5_HASH)
            assertThat(migrated.count("SELECT COUNT(*) FROM transaction_edits")).isEqualTo(0)
        } finally {
            migrated.close()
        }
    }

    private fun SupportSQLiteDatabase.identityHash(): String =
        query("SELECT identity_hash FROM room_master_table").use {
            it.moveToFirst()
            it.getString(0)
        }

    private fun SupportSQLiteDatabase.count(sql: String): Int =
        query(sql).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun SupportSQLiteDatabase.seedDirtyData() {
        execSQL("INSERT INTO accounts VALUES ('acc_bank', 'Bank Account', 'BANK_ACCOUNT', 999)")
        execSQL("INSERT INTO budget_cycles VALUES ('c1', 'Dec', 1, 2, 5000000, 0, 0, NULL)")
        sub("gen_ess", "ESSENTIALS", "General", general = 1)
        sub("gen_safe", "SAFETY_NET", "General", general = 1)
        sub("rent", "ESSENTIALS", "Rent")
        sub("sip", "SAFETY_NET", "Emergency")
        sub("leftover", "ESSENTIALS", "Old WiFi")
        execSQL("INSERT INTO cycle_sub_budgets VALUES ('b1', 'c1', 'gen_ess', 1000, 0, 0, 0, 'RESET')")
        execSQL("INSERT INTO cycle_sub_budgets VALUES ('b2', 'c1', 'leftover', 300, 0, 0, 0, 'RESET')")
        execSQL("INSERT INTO cycle_sub_budgets VALUES ('b3', 'c1', 'never_existed', 5, 0, 0, 0, 'RESET')")
        execSQL("INSERT INTO plan_sub_allocations VALUES ('leftover', 'ESSENTIALS', 'FIXED', 300, 'RESET', NULL)")
        execSQL("INSERT INTO planned_items VALUES ('bill1', 'Rent', 400, 'rent', 5, 0, 1, 1)")
        execSQL("INSERT INTO fund_profiles VALUES ('fund1', 'sip', 'Emergency', 'SAFETY_NET', 500, 777, NULL, NULL)")

        tx("salary", "INCOME", 5_000_000, "gen_ess", "ESSENTIALS", note = "Monthly Salary Credit")
        tx("orphanSub", "EXPENSE", 100, "gone_sub", "LIFESTYLE")
        tx("deletedBill", "EXPENSE", 200, "rent", "ESSENTIALS", plannedItemId = "gone_bill", due = 50)
        tx("fromGoneFund", "EXPENSE", 300, "rent", "ESSENTIALS", fundingSourceId = "gone_fund")
        tx("paidBill", "EXPENSE", 400, "rent", "ESSENTIALS", plannedItemId = "bill1", due = 100)
        tx("dupeBill", "EXPENSE", 400, "rent", "ESSENTIALS", status = "UNPAID", plannedItemId = "bill1", due = 100)
        tx("contrib", "CONTRIBUTION", 500, "sip", "SAFETY_NET")
        execSQL("UPDATE transactions SET isDeleted = 0")
    }

    private fun SupportSQLiteDatabase.sub(id: String, category: String, name: String, general: Int = 0) {
        execSQL("INSERT INTO subcategories VALUES ('$id', '$category', '$name', $general, 0, 1, 0)")
    }

    private fun SupportSQLiteDatabase.tx(
        id: String,
        type: String,
        amount: Long,
        subcategoryId: String,
        category: String,
        status: String = "PAID",
        note: String = "",
        fundingSourceId: String? = null,
        plannedItemId: String? = null,
        due: Long? = null
    ) {
        execSQL(
            "INSERT INTO transactions (id, cycleId, type, status, amountPaise, dateMillis, subcategoryId, " +
                "categoryKeySnapshot, accountId, fundingSourceId, plannedItemId, dueDateMillis, note, isDeleted, " +
                "createdAtMillis) VALUES (?, 'c1', ?, ?, ?, 1, ?, ?, 'acc_bank', ?, ?, ?, ?, 0, 1)",
            arrayOf<Any?>(id, type, status, amount, subcategoryId, category, fundingSourceId, plannedItemId, due, note)
        )
    }

    private companion object {
        const val DB_NAME = "migration-test.db"

        /** Identity hashes of shipped schemas. Never change one; bump the version instead. */
        const val V2_HASH = "60b2391facca91d3c337a2703310a58b"
        const val V3_HASH = "e56a10a3305e81d0ce5650ab1cb6fd44"
        const val V4_HASH = "f6386d068987655f94551d05ccf637c6"
        const val V5_HASH = "f0beea73859d1cf8fcd49e1c5aa10560"
    }
}
