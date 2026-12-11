package com.sourendu.arthly.model.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Explicit schema migrations. Version 2 is the baseline (app/schemas/.../2.json).
 *
 * Every future bump of [ArthlyDatabase]'s version must add a [Migration] here, commit the newly
 * exported schema JSON and extend `MigrationTest`. User data is never dropped on upgrade.
 *
 * Room runs migrations in a transaction with foreign keys switched off, so tables can be rebuilt.
 * SQL here must stay compatible with SQLite 3.22 (Android 10).
 */
object Migrations {

    /**
     * Ledger integrity:
     * - balances become derived; the stored running totals (which had drifted) are dropped in
     *   favour of an opening balance of zero, which is what every account and fund started with;
     * - ledger rows gain `kind` and `fundId`, and salary income loses its fake category;
     * - foreign keys and the unique (bill, due date) index are added, after repairing the dangling
     *   references version 2 could leave behind.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            repairDanglingReferences(db)
            removeDuplicateBillInstances(db)
            rebuildTables(db)
            releaseLeftoverBillAllocations(db)
        }
    }

    /**
     * Links that let a salary credit be undone exactly: which cycle it closed, which rows it moved
     * or created, and which subcategories it archived. Existing rows predate any such credit.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `budget_cycles` ADD COLUMN `previousCycleId` TEXT")
            db.execSQL("ALTER TABLE `subcategories` ADD COLUMN `archivedByCreditOf` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `movedFromCycleId` TEXT")
            db.execSQL("ALTER TABLE `transactions` ADD COLUMN `createdByCreditOf` TEXT")
        }
    }

    /** The log of changes made to entries of closed cycles. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transaction_edits` (`id` TEXT NOT NULL, `transactionId` TEXT NOT NULL, " +
                    "`editedAtMillis` INTEGER NOT NULL, `summary` TEXT NOT NULL, PRIMARY KEY(`id`))"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_transaction_edits_transactionId` " +
                    "ON `transaction_edits` (`transactionId`)"
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

    private fun repairDanglingReferences(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT OR IGNORE INTO accounts (id, name, type, balancePaise)
            SELECT DISTINCT accountId, 'Removed account', 'CASH', 0 FROM transactions
            WHERE accountId NOT IN (SELECT id FROM accounts)
            """
        )

        // Cycles were never deleted, but a row without one could not be kept under a foreign key.
        db.execSQL(
            """
            UPDATE transactions SET cycleId = (SELECT id FROM budget_cycles ORDER BY startDateMillis DESC LIMIT 1)
            WHERE cycleId NOT IN (SELECT id FROM budget_cycles) AND EXISTS (SELECT 1 FROM budget_cycles)
            """
        )
        db.execSQL("DELETE FROM transactions WHERE cycleId NOT IN (SELECT id FROM budget_cycles)")

        // Deleted subcategories come back as hidden, archived placeholders so history keeps them.
        db.execSQL(
            """
            INSERT OR IGNORE INTO subcategories (id, categoryKey, name, isGeneral, isArchived, isRecurring, sortOrder)
            SELECT subcategoryId, categoryKeySnapshot, 'Removed', 0, 1, 0, 98 FROM transactions
            WHERE subcategoryId NOT IN (SELECT id FROM subcategories)
            """
        )
        db.execSQL(
            """
            INSERT OR IGNORE INTO subcategories (id, categoryKey, name, isGeneral, isArchived, isRecurring, sortOrder)
            SELECT subcategoryId, categoryKey, 'Removed', 0, 1, 0, 98 FROM fund_profiles
            WHERE subcategoryId NOT IN (SELECT id FROM subcategories)
            """
        )
        db.execSQL(
            """
            INSERT OR IGNORE INTO subcategories (id, categoryKey, name, isGeneral, isArchived, isRecurring, sortOrder)
            SELECT subcategoryId, 'COMMITMENTS', 'Removed', 0, 1, 0, 98 FROM planned_items
            WHERE subcategoryId NOT IN (SELECT id FROM subcategories)
            """
        )

        // A fund-funded expense must stay fund-funded, or it would start counting against the budget.
        db.execSQL(
            """
            INSERT OR IGNORE INTO fund_profiles
                (id, subcategoryId, name, categoryKey, monthlyContributionPaise, currentBalancePaise)
            SELECT DISTINCT t.fundingSourceId, g.id, 'Removed fund', 'SAFETY_NET', 0, 0
            FROM transactions t
            JOIN subcategories g ON g.categoryKey = 'SAFETY_NET' AND g.isGeneral = 1
            WHERE t.fundingSourceId IS NOT NULL AND t.fundingSourceId NOT IN (SELECT id FROM fund_profiles)
            """
        )
        db.execSQL("UPDATE transactions SET fundingSourceId = NULL WHERE fundingSourceId NOT IN (SELECT id FROM fund_profiles)")

        // Hard-deleted bills: their rows stay as ordinary transactions.
        db.execSQL("UPDATE transactions SET plannedItemId = NULL WHERE plannedItemId NOT IN (SELECT id FROM planned_items)")

        db.execSQL(
            """
            DELETE FROM cycle_sub_budgets
            WHERE subcategoryId NOT IN (SELECT id FROM subcategories) OR cycleId NOT IN (SELECT id FROM budget_cycles)
            """
        )
        db.execSQL("DELETE FROM plan_sub_allocations WHERE subcategoryId NOT IN (SELECT id FROM subcategories)")
        db.execSQL("DELETE FROM cycle_category_budgets WHERE cycleId NOT IN (SELECT id FROM budget_cycles)")
        db.execSQL("DELETE FROM adjustments WHERE cycleId NOT IN (SELECT id FROM budget_cycles)")
    }

    /** Keeps one row per (bill, due date): live before deleted, paid before unpaid, then newest. */
    private fun removeDuplicateBillInstances(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TEMP TABLE duplicate_instances AS
            SELECT t.id AS id FROM transactions t
            WHERE t.plannedItemId IS NOT NULL AND t.dueDateMillis IS NOT NULL AND t.id != (
                SELECT k.id FROM transactions k
                WHERE k.plannedItemId = t.plannedItemId AND k.dueDateMillis = t.dueDateMillis
                ORDER BY k.isDeleted ASC, (k.status = 'PAID') DESC, k.createdAtMillis DESC, k.id ASC
                LIMIT 1
            )
            """
        )
        // Paid money really left, so paid duplicates survive as ordinary transactions.
        db.execSQL("UPDATE transactions SET isDeleted = 1 WHERE status != 'PAID' AND id IN (SELECT id FROM duplicate_instances)")
        db.execSQL("UPDATE transactions SET plannedItemId = NULL WHERE id IN (SELECT id FROM duplicate_instances)")
        db.execSQL("DROP TABLE duplicate_instances")
    }

    // Table and index SQL is copied from app/schemas/.../3.json.
    private fun rebuildTables(db: SupportSQLiteDatabase) {
        val salary = "(type = 'INCOME' AND note = 'Monthly Salary Credit')"

        db.rebuild(
            table = "transactions",
            createBody = "(`id` TEXT NOT NULL, `cycleId` TEXT NOT NULL, `type` TEXT NOT NULL, `status` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, `dateMillis` INTEGER NOT NULL, `subcategoryId` TEXT, `categoryKeySnapshot` TEXT, `accountId` TEXT NOT NULL, `fundingSourceId` TEXT, `plannedItemId` TEXT, `dueDateMillis` INTEGER, `note` TEXT NOT NULL, `isDeleted` INTEGER NOT NULL, `createdAtMillis` INTEGER NOT NULL, `fundId` TEXT, `kind` TEXT NOT NULL DEFAULT 'USER', PRIMARY KEY(`id`), FOREIGN KEY(`cycleId`) REFERENCES `budget_cycles`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`subcategoryId`) REFERENCES `subcategories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`accountId`) REFERENCES `accounts`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`plannedItemId`) REFERENCES `planned_items`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`fundId`) REFERENCES `fund_profiles`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`fundingSourceId`) REFERENCES `fund_profiles`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = """
                SELECT id, cycleId, type, status, amountPaise, dateMillis,
                    CASE WHEN $salary THEN NULL ELSE subcategoryId END,
                    CASE WHEN $salary THEN NULL ELSE categoryKeySnapshot END,
                    accountId, fundingSourceId, plannedItemId, dueDateMillis, note, isDeleted, createdAtMillis,
                    CASE WHEN type IN ('CONTRIBUTION', 'WITHDRAWAL') THEN (
                        SELECT f.id FROM fund_profiles f
                        WHERE f.subcategoryId = transactions.subcategoryId AND f.name != 'Removed fund' LIMIT 1
                    ) END,
                    CASE WHEN $salary THEN 'SALARY' WHEN plannedItemId IS NOT NULL THEN 'PLANNED' ELSE 'USER' END
                FROM transactions
            """,
            indices = listOf(
                "CREATE INDEX IF NOT EXISTS `index_transactions_cycleId` ON `transactions` (`cycleId`)",
                "CREATE INDEX IF NOT EXISTS `index_transactions_subcategoryId` ON `transactions` (`subcategoryId`)",
                "CREATE INDEX IF NOT EXISTS `index_transactions_dateMillis` ON `transactions` (`dateMillis`)",
                "CREATE INDEX IF NOT EXISTS `index_transactions_accountId` ON `transactions` (`accountId`)",
                "CREATE INDEX IF NOT EXISTS `index_transactions_fundId` ON `transactions` (`fundId`)",
                "CREATE INDEX IF NOT EXISTS `index_transactions_fundingSourceId` ON `transactions` (`fundingSourceId`)",
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_transactions_plannedItemId_dueDateMillis` ON `transactions` (`plannedItemId`, `dueDateMillis`)"
            )
        )

        db.rebuild(
            table = "accounts",
            createBody = "(`id` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `openingBalancePaise` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            copySql = "SELECT id, name, type, 0 FROM accounts"
        )

        db.rebuild(
            table = "fund_profiles",
            createBody = "(`id` TEXT NOT NULL, `subcategoryId` TEXT NOT NULL, `name` TEXT NOT NULL, `categoryKey` TEXT NOT NULL, `monthlyContributionPaise` INTEGER NOT NULL, `openingBalancePaise` INTEGER NOT NULL, `targetAmountPaise` INTEGER, `targetDateMillis` INTEGER, `isArchived` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`), FOREIGN KEY(`subcategoryId`) REFERENCES `subcategories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = """
                SELECT id, subcategoryId, name, categoryKey, monthlyContributionPaise, 0, targetAmountPaise,
                    targetDateMillis, CASE WHEN name = 'Removed fund' THEN 1 ELSE 0 END
                FROM fund_profiles
            """,
            indices = listOf(
                "CREATE INDEX IF NOT EXISTS `index_fund_profiles_subcategoryId` ON `fund_profiles` (`subcategoryId`)"
            )
        )

        db.rebuild(
            table = "plan_sub_allocations",
            createBody = "(`subcategoryId` TEXT NOT NULL, `categoryKey` TEXT NOT NULL, `mode` TEXT NOT NULL, `value` INTEGER NOT NULL, `rolloverPolicy` TEXT NOT NULL, `linkedFundId` TEXT, PRIMARY KEY(`subcategoryId`), FOREIGN KEY(`subcategoryId`) REFERENCES `subcategories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = "SELECT subcategoryId, categoryKey, mode, value, rolloverPolicy, linkedFundId FROM plan_sub_allocations"
        )

        db.rebuild(
            table = "cycle_category_budgets",
            createBody = "(`id` TEXT NOT NULL, `cycleId` TEXT NOT NULL, `categoryKey` TEXT NOT NULL, `allocatedPaise` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`cycleId`) REFERENCES `budget_cycles`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = "SELECT id, cycleId, categoryKey, allocatedPaise FROM cycle_category_budgets",
            indices = listOf(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_cycle_category_budgets_cycleId_categoryKey` ON `cycle_category_budgets` (`cycleId`, `categoryKey`)"
            )
        )

        db.rebuild(
            table = "cycle_sub_budgets",
            createBody = "(`id` TEXT NOT NULL, `cycleId` TEXT NOT NULL, `subcategoryId` TEXT NOT NULL, `allocatedPaise` INTEGER NOT NULL, `carriedInPaise` INTEGER NOT NULL, `movedInPaise` INTEGER NOT NULL, `movedOutPaise` INTEGER NOT NULL, `rolloverPolicy` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`cycleId`) REFERENCES `budget_cycles`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`subcategoryId`) REFERENCES `subcategories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = "SELECT id, cycleId, subcategoryId, allocatedPaise, carriedInPaise, movedInPaise, movedOutPaise, rolloverPolicy FROM cycle_sub_budgets",
            indices = listOf(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_cycle_sub_budgets_cycleId_subcategoryId` ON `cycle_sub_budgets` (`cycleId`, `subcategoryId`)",
                "CREATE INDEX IF NOT EXISTS `index_cycle_sub_budgets_subcategoryId` ON `cycle_sub_budgets` (`subcategoryId`)"
            )
        )

        db.rebuild(
            table = "planned_items",
            createBody = "(`id` TEXT NOT NULL, `name` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, `subcategoryId` TEXT NOT NULL, `dueDayOfMonth` INTEGER NOT NULL, `isAutoDebit` INTEGER NOT NULL, `isRecurring` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`subcategoryId`) REFERENCES `subcategories`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = "SELECT id, name, amountPaise, subcategoryId, dueDayOfMonth, isAutoDebit, isRecurring, isActive FROM planned_items",
            indices = listOf(
                "CREATE INDEX IF NOT EXISTS `index_planned_items_subcategoryId` ON `planned_items` (`subcategoryId`)"
            )
        )

        db.rebuild(
            table = "adjustments",
            createBody = "(`id` TEXT NOT NULL, `cycleId` TEXT NOT NULL, `fromSubcategoryId` TEXT NOT NULL, `toSubcategoryId` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, `reason` TEXT NOT NULL, `timestampMillis` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`cycleId`) REFERENCES `budget_cycles`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION )",
            copySql = "SELECT id, cycleId, fromSubcategoryId, toSubcategoryId, amountPaise, reason, timestampMillis FROM adjustments",
            indices = listOf(
                "CREATE INDEX IF NOT EXISTS `index_adjustments_cycleId` ON `adjustments` (`cycleId`)"
            )
        )
    }

    private fun SupportSQLiteDatabase.rebuild(
        table: String,
        createBody: String,
        copySql: String,
        indices: List<String> = emptyList()
    ) {
        execSQL("CREATE TABLE `_new_$table` $createBody")
        execSQL("INSERT INTO `_new_$table` $copySql")
        execSQL("DROP TABLE `$table`")
        execSQL("ALTER TABLE `_new_$table` RENAME TO `$table`")
        indices.forEach(::execSQL)
    }

    /**
     * Version 2 kept a bill's or goal's subcategory (and its money) after the bill or goal was
     * deleted. Only bills and goals created recurring subcategories with a budget, so any such
     * subcategory with neither is a leftover: archive it and give its allocation back to General.
     */
    private fun releaseLeftoverBillAllocations(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TEMP TABLE leftover_subs AS
            SELECT s.id AS id FROM subcategories s
            JOIN plan_sub_allocations p ON p.subcategoryId = s.id AND p.value > 0
            WHERE s.isGeneral = 0 AND s.isArchived = 0 AND s.isRecurring = 1 AND s.name != 'Other'
                AND s.id NOT IN (SELECT subcategoryId FROM planned_items WHERE isActive = 1)
                AND s.id NOT IN (SELECT subcategoryId FROM fund_profiles WHERE isArchived = 0)
            """
        )
        db.execSQL(
            """
            UPDATE cycle_sub_budgets SET allocatedPaise = allocatedPaise + COALESCE((
                SELECT SUM(o.allocatedPaise) FROM cycle_sub_budgets o
                JOIN subcategories os ON os.id = o.subcategoryId
                JOIN subcategories general ON general.id = cycle_sub_budgets.subcategoryId
                WHERE o.cycleId = cycle_sub_budgets.cycleId AND os.categoryKey = general.categoryKey
                    AND os.id IN (SELECT id FROM leftover_subs)
            ), 0)
            WHERE subcategoryId IN (SELECT id FROM subcategories WHERE isGeneral = 1)
                AND cycleId IN (SELECT id FROM budget_cycles WHERE isClosed = 0)
            """
        )
        db.execSQL(
            """
            UPDATE cycle_sub_budgets SET allocatedPaise = 0
            WHERE subcategoryId IN (SELECT id FROM leftover_subs)
                AND cycleId IN (SELECT id FROM budget_cycles WHERE isClosed = 0)
            """
        )
        db.execSQL("DELETE FROM plan_sub_allocations WHERE subcategoryId IN (SELECT id FROM leftover_subs)")
        db.execSQL("UPDATE subcategories SET isArchived = 1 WHERE id IN (SELECT id FROM leftover_subs)")
        db.execSQL("DROP TABLE leftover_subs")
    }
}
