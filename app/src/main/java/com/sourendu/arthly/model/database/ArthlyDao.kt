package com.sourendu.arthly.model.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.sourendu.arthly.model.domain.CategoryKey
import kotlinx.coroutines.flow.Flow

/** Spending of one subcategory in one cycle, split by the category it was recorded under. */
data class SpendAggregate(
    val subcategoryId: String?,
    val categoryKey: CategoryKey,
    val paidPaise: Long,
    val pendingPaise: Long
)

/** A balance derived from the ledger. */
data class LedgerBalance(
    val id: String,
    val balancePaise: Long
)

/*
 * Rows that other tables reference are never inserted with REPLACE: SQLite implements it as
 * delete-then-insert, which would break the foreign keys or silently drop ledger rows.
 */
@Dao
interface ArthlyDao {

    // --- Categories & Subcategories ---
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    suspend fun getAllCategoriesDirect(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    /** Includes archived subcategories, so history keeps its names. */
    @Query("SELECT * FROM subcategories ORDER BY sortOrder ASC, name ASC")
    fun getAllSubcategories(): Flow<List<SubcategoryEntity>>

    @Query("SELECT * FROM subcategories ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllSubcategoriesDirect(): List<SubcategoryEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSubcategories(subcategories: List<SubcategoryEntity>)

    @Insert
    suspend fun insertSubcategory(subcategory: SubcategoryEntity)

    @Update
    suspend fun updateSubcategory(subcategory: SubcategoryEntity)

    @Query("DELETE FROM subcategories WHERE id = :id AND isGeneral = 0")
    suspend fun deleteSubcategory(id: String)

    /** Number of ledger rows, bills, funds and closed-cycle budgets that still need the subcategory. */
    @Query(
        """
        SELECT (SELECT COUNT(*) FROM transactions WHERE subcategoryId = :id)
             + (SELECT COUNT(*) FROM planned_items WHERE subcategoryId = :id)
             + (SELECT COUNT(*) FROM fund_profiles WHERE subcategoryId = :id)
             + (SELECT COUNT(*) FROM cycle_sub_budgets b JOIN budget_cycles c ON c.id = b.cycleId
                WHERE b.subcategoryId = :id AND c.isClosed = 1)
        """
    )
    suspend fun countSubcategoryReferences(id: String): Int

    @Query("DELETE FROM plan_sub_allocations WHERE subcategoryId = :subcategoryId")
    suspend fun deletePlanSubAllocation(subcategoryId: String)

    @Query("DELETE FROM cycle_sub_budgets WHERE cycleId = :cycleId AND subcategoryId = :subcategoryId")
    suspend fun deleteCycleSubBudget(cycleId: String, subcategoryId: String)

    // --- Plan Settings & Allocations ---
    @Query("SELECT * FROM plan_settings WHERE id = 1 LIMIT 1")
    fun getPlanSettings(): Flow<PlanSettingsEntity?>

    @Query("SELECT * FROM plan_settings WHERE id = 1 LIMIT 1")
    suspend fun getPlanSettingsDirect(): PlanSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlanSettings(settings: PlanSettingsEntity)

    @Query("SELECT * FROM plan_category_allocations")
    suspend fun getPlanCategoryAllocationsDirect(): List<PlanCategoryAllocationEntity>

    @Query("SELECT * FROM plan_category_allocations")
    fun getPlanCategoryAllocations(): Flow<List<PlanCategoryAllocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlanCategoryAllocations(allocations: List<PlanCategoryAllocationEntity>)

    @Query("SELECT * FROM plan_sub_allocations")
    suspend fun getPlanSubAllocationsDirect(): List<PlanSubAllocationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlanSubAllocations(allocations: List<PlanSubAllocationEntity>)

    // --- Budget Cycles ---
    @Query("SELECT * FROM budget_cycles WHERE isClosed = 0 ORDER BY startDateMillis DESC LIMIT 1")
    fun getActiveCycle(): Flow<BudgetCycleEntity?>

    @Query("SELECT * FROM budget_cycles WHERE isClosed = 0 ORDER BY startDateMillis DESC LIMIT 1")
    suspend fun getActiveCycleDirect(): BudgetCycleEntity?

    @Query("SELECT * FROM budget_cycles ORDER BY startDateMillis DESC LIMIT 1")
    suspend fun getLatestCycleDirect(): BudgetCycleEntity?

    @Query("SELECT * FROM budget_cycles WHERE id = :id LIMIT 1")
    suspend fun getCycleById(id: String): BudgetCycleEntity?

    @Query("DELETE FROM budget_cycles WHERE id = :id")
    suspend fun deleteCycle(id: String)

    @Query("SELECT * FROM budget_cycles ORDER BY startDateMillis DESC")
    fun getAllCycles(): Flow<List<BudgetCycleEntity>>

    @Query("SELECT * FROM budget_cycles ORDER BY startDateMillis DESC")
    suspend fun getAllCyclesDirect(): List<BudgetCycleEntity>

    @Insert
    suspend fun insertCycle(cycle: BudgetCycleEntity)

    @Update
    suspend fun updateCycle(cycle: BudgetCycleEntity)

    // --- Cycle Budgets ---
    @Query("SELECT * FROM cycle_category_budgets WHERE cycleId = :cycleId")
    fun getCategoryBudgetsForCycle(cycleId: String): Flow<List<CycleCategoryBudgetEntity>>

    @Query("SELECT * FROM cycle_category_budgets WHERE cycleId = :cycleId")
    suspend fun getCategoryBudgetsForCycleDirect(cycleId: String): List<CycleCategoryBudgetEntity>

    @Query("DELETE FROM cycle_category_budgets WHERE cycleId = :cycleId")
    suspend fun deleteCategoryBudgetsForCycle(cycleId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryBudgets(budgets: List<CycleCategoryBudgetEntity>)

    @Query("SELECT * FROM cycle_sub_budgets WHERE cycleId = :cycleId")
    fun getSubBudgetsForCycle(cycleId: String): Flow<List<CycleSubBudgetEntity>>

    @Query("SELECT * FROM cycle_sub_budgets WHERE cycleId = :cycleId")
    suspend fun getSubBudgetsForCycleDirect(cycleId: String): List<CycleSubBudgetEntity>

    @Query("SELECT * FROM cycle_sub_budgets WHERE cycleId = :cycleId AND subcategoryId = :subcategoryId LIMIT 1")
    suspend fun getSubBudget(cycleId: String, subcategoryId: String): CycleSubBudgetEntity?

    @Query("DELETE FROM cycle_sub_budgets WHERE cycleId = :cycleId")
    suspend fun deleteSubBudgetsForCycle(cycleId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubBudgets(budgets: List<CycleSubBudgetEntity>)

    @Update
    suspend fun updateSubBudget(subBudget: CycleSubBudgetEntity)

    // --- Transactions ---
    @Query("SELECT * FROM transactions WHERE cycleId = :cycleId AND isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    fun getTransactionsForCycle(cycleId: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE cycleId = :cycleId AND isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    suspend fun getTransactionsForCycleDirect(cycleId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    fun getAllTransactions(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    suspend fun getAllTransactionsDirect(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE id = :id AND isDeleted = 0 LIMIT 1")
    fun observeTransaction(id: String): Flow<TransactionEntity?>

    /** The user's latest entries, by when they were typed. */
    @Query("SELECT * FROM transactions WHERE isDeleted = 0 AND kind = 'USER' ORDER BY createdAtMillis DESC LIMIT :limit")
    fun getRecentUserTransactions(limit: Int): Flow<List<TransactionEntity>>

    /** Used for the "Add again?" prompt. */
    @Query(
        "SELECT COUNT(*) FROM transactions WHERE isDeleted = 0 AND kind = 'USER' AND type = :type " +
            "AND amountPaise = :amountPaise AND subcategoryId IS :subcategoryId AND accountId = :accountId " +
            "AND createdAtMillis >= :sinceMillis"
    )
    suspend fun countRecentIdentical(
        type: String,
        amountPaise: Long,
        subcategoryId: String?,
        accountId: String,
        sinceMillis: Long
    ): Int

    @Insert
    suspend fun insertTransactionEdit(edit: TransactionEditEntity)

    @Query("SELECT * FROM transaction_edits WHERE transactionId = :transactionId ORDER BY editedAtMillis DESC")
    fun getTransactionEdits(transactionId: String): Flow<List<TransactionEditEntity>>

    /** Includes deleted rows: the (item, due date) pair stays reserved. */
    @Query("SELECT * FROM transactions WHERE plannedItemId = :plannedItemId AND dueDateMillis = :dueDateMillis LIMIT 1")
    suspend fun getPlannedInstance(plannedItemId: String, dueDateMillis: Long): TransactionEntity?

    @Query(
        """
        SELECT subcategoryId, categoryKeySnapshot AS categoryKey,
            SUM(CASE
                WHEN status = 'PAID' AND type IN ('EXPENSE', 'CONTRIBUTION') THEN amountPaise
                WHEN status = 'PAID' AND type = 'REFUND' THEN -amountPaise
                ELSE 0 END) AS paidPaise,
            SUM(CASE WHEN status = 'UNPAID' AND type IN ('EXPENSE', 'CONTRIBUTION') THEN amountPaise ELSE 0 END)
                AS pendingPaise
        FROM transactions
        WHERE cycleId = :cycleId AND isDeleted = 0 AND fundingSourceId IS NULL AND categoryKeySnapshot IS NOT NULL
        GROUP BY subcategoryId, categoryKeySnapshot
        """
    )
    fun getSpendAggregates(cycleId: String): Flow<List<SpendAggregate>>

    @Query(
        """
        SELECT subcategoryId, categoryKeySnapshot AS categoryKey,
            SUM(CASE
                WHEN status = 'PAID' AND type IN ('EXPENSE', 'CONTRIBUTION') THEN amountPaise
                WHEN status = 'PAID' AND type = 'REFUND' THEN -amountPaise
                ELSE 0 END) AS paidPaise,
            SUM(CASE WHEN status = 'UNPAID' AND type IN ('EXPENSE', 'CONTRIBUTION') THEN amountPaise ELSE 0 END)
                AS pendingPaise
        FROM transactions
        WHERE cycleId = :cycleId AND isDeleted = 0 AND fundingSourceId IS NULL AND categoryKeySnapshot IS NOT NULL
        GROUP BY subcategoryId, categoryKeySnapshot
        """
    )
    suspend fun getSpendAggregatesDirect(cycleId: String): List<SpendAggregate>

    /** Every row of the cycle, soft-deleted ones included. */
    @Query("SELECT * FROM transactions WHERE cycleId = :cycleId")
    suspend fun getEveryTransactionInCycle(cycleId: String): List<TransactionEntity>

    /**
     * Moves what belongs in a newer cycle out of [fromCycleId]: everything dated on or after the new
     * start, and everything still unpaid. The salary row always stays where it was credited.
     */
    @Query(
        """
        UPDATE transactions SET cycleId = :toCycleId, movedFromCycleId = :fromCycleId
        WHERE cycleId = :fromCycleId AND isDeleted = 0 AND kind != 'SALARY'
            AND (dateMillis >= :startMillis OR status = 'UNPAID')
        """
    )
    suspend fun moveRowsToCycle(fromCycleId: String, toCycleId: String, startMillis: Long)

    @Query(
        "UPDATE transactions SET cycleId = :originalCycleId, movedFromCycleId = NULL " +
            "WHERE cycleId = :currentCycleId AND movedFromCycleId = :originalCycleId"
    )
    suspend fun returnMovedRows(currentCycleId: String, originalCycleId: String)

    @Query("DELETE FROM transactions WHERE createdByCreditOf = :creditCycleId")
    suspend fun deleteRowsCreatedByCredit(creditCycleId: String)

    @Query("DELETE FROM transactions WHERE cycleId = :cycleId")
    suspend fun deleteTransactionsInCycle(cycleId: String)

    @Query("DELETE FROM adjustments WHERE cycleId = :cycleId")
    suspend fun deleteAdjustmentsForCycle(cycleId: String)

    @Query("UPDATE subcategories SET isArchived = 0, archivedByCreditOf = NULL WHERE archivedByCreditOf = :creditCycleId")
    suspend fun unarchiveSubcategoriesArchivedByCredit(creditCycleId: String)

    @Insert
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Update
    suspend fun updateTransaction(transaction: TransactionEntity)

    @Query("UPDATE transactions SET isDeleted = :isDeleted WHERE id IN (:ids)")
    suspend fun setTransactionsDeleted(ids: List<String>, isDeleted: Boolean)

    // --- Planned Items ---
    @Query("SELECT * FROM planned_items WHERE isActive = 1 ORDER BY dueDayOfMonth ASC")
    fun getAllPlannedItems(): Flow<List<PlannedItemEntity>>

    @Query("SELECT * FROM planned_items WHERE isActive = 1 ORDER BY dueDayOfMonth ASC")
    suspend fun getAllPlannedItemsDirect(): List<PlannedItemEntity>

    @Insert
    suspend fun insertPlannedItem(item: PlannedItemEntity)

    @Update
    suspend fun updatePlannedItem(item: PlannedItemEntity)

    /** Bills are retired rather than deleted, so past instances keep their link. */
    @Query("UPDATE planned_items SET isActive = 0 WHERE id = :id")
    suspend fun deactivatePlannedItem(id: String)

    // --- Fund Profiles ---
    @Query("SELECT * FROM fund_profiles WHERE isArchived = 0")
    fun getActiveFunds(): Flow<List<FundProfileEntity>>

    @Query("SELECT * FROM fund_profiles WHERE isArchived = 0")
    suspend fun getActiveFundsDirect(): List<FundProfileEntity>

    @Query("SELECT * FROM fund_profiles WHERE id = :id LIMIT 1")
    suspend fun getFundById(id: String): FundProfileEntity?

    @Query("SELECT * FROM fund_profiles WHERE subcategoryId = :subcategoryId AND isArchived = 0 LIMIT 1")
    suspend fun getFundBySubcategory(subcategoryId: String): FundProfileEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFund(fund: FundProfileEntity)

    @Update
    suspend fun updateFund(fund: FundProfileEntity)

    @Query("SELECT COUNT(*) FROM transactions WHERE fundId = :id OR fundingSourceId = :id")
    suspend fun countFundReferences(id: String): Int

    @Query("DELETE FROM fund_profiles WHERE id = :id")
    suspend fun deleteFund(id: String)

    @Query(
        """
        SELECT f.id AS id, f.openingBalancePaise + COALESCE(SUM(CASE
            WHEN t.fundingSourceId = f.id AND t.type = 'EXPENSE' THEN -t.amountPaise
            WHEN t.fundingSourceId = f.id AND t.type = 'REFUND' THEN t.amountPaise
            WHEN t.fundId = f.id AND t.type = 'CONTRIBUTION' THEN t.amountPaise
            WHEN t.fundId = f.id AND t.type = 'WITHDRAWAL' THEN -t.amountPaise
            ELSE 0 END), 0) AS balancePaise
        FROM fund_profiles f
        LEFT JOIN transactions t
            ON (t.fundId = f.id OR t.fundingSourceId = f.id) AND t.isDeleted = 0 AND t.status = 'PAID'
        GROUP BY f.id
        """
    )
    fun getFundBalances(): Flow<List<LedgerBalance>>

    @Query(
        """
        SELECT f.openingBalancePaise + COALESCE(SUM(CASE
            WHEN t.fundingSourceId = f.id AND t.type = 'EXPENSE' THEN -t.amountPaise
            WHEN t.fundingSourceId = f.id AND t.type = 'REFUND' THEN t.amountPaise
            WHEN t.fundId = f.id AND t.type = 'CONTRIBUTION' THEN t.amountPaise
            WHEN t.fundId = f.id AND t.type = 'WITHDRAWAL' THEN -t.amountPaise
            ELSE 0 END), 0)
        FROM fund_profiles f
        LEFT JOIN transactions t
            ON (t.fundId = f.id OR t.fundingSourceId = f.id) AND t.isDeleted = 0 AND t.status = 'PAID'
        WHERE f.id = :id
        GROUP BY f.id
        """
    )
    suspend fun getFundBalanceDirect(id: String): Long?

    // --- Accounts ---
    @Query("SELECT * FROM accounts")
    fun getAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun getAllAccountsDirect(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAccount(account: AccountEntity)

    /** A fund-funded expense or refund moves the fund only, not the account. */
    @Query(
        """
        SELECT a.id AS id, a.openingBalancePaise + COALESCE(SUM(CASE
            WHEN t.type IN ('INCOME', 'WITHDRAWAL') THEN t.amountPaise
            WHEN t.type = 'CONTRIBUTION' THEN -t.amountPaise
            WHEN t.type = 'REFUND' AND t.fundingSourceId IS NULL THEN t.amountPaise
            WHEN t.type = 'EXPENSE' AND t.fundingSourceId IS NULL THEN -t.amountPaise
            ELSE 0 END), 0) AS balancePaise
        FROM accounts a
        LEFT JOIN transactions t ON t.accountId = a.id AND t.isDeleted = 0 AND t.status = 'PAID'
        GROUP BY a.id
        """
    )
    fun getAccountBalances(): Flow<List<LedgerBalance>>

    // --- Adjustments ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAdjustment(adjustment: AdjustmentEntity)
}
