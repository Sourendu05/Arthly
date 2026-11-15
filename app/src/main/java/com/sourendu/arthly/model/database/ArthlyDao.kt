package com.sourendu.arthly.model.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ArthlyDao {

    // --- Categories & Subcategories ---
    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    fun getAllCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY sortOrder ASC")
    suspend fun getAllCategoriesDirect(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(categories: List<CategoryEntity>)

    @Query("SELECT * FROM subcategories WHERE isArchived = 0 ORDER BY sortOrder ASC, name ASC")
    fun getAllActiveSubcategories(): Flow<List<SubcategoryEntity>>

    @Query("SELECT * FROM subcategories ORDER BY sortOrder ASC, name ASC")
    suspend fun getAllSubcategoriesDirect(): List<SubcategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubcategories(subcategories: List<SubcategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubcategory(subcategory: SubcategoryEntity)

    @Update
    suspend fun updateSubcategory(subcategory: SubcategoryEntity)

    @Query("DELETE FROM subcategories WHERE id = :id AND isGeneral = 0")
    suspend fun deleteSubcategory(id: String)

    @Query("DELETE FROM plan_sub_allocations WHERE subcategoryId = :subcategoryId")
    suspend fun deletePlanSubAllocation(subcategoryId: String)

    @Query("DELETE FROM cycle_sub_budgets WHERE subcategoryId = :subcategoryId")
    suspend fun deleteCycleSubBudget(subcategoryId: String)

    // --- Plan Settings & Allocations ---
    @Query("SELECT * FROM plan_settings WHERE id = 1 LIMIT 1")
    fun getPlanSettings(): Flow<PlanSettingsEntity?>

    @Query("SELECT * FROM plan_settings WHERE id = 1 LIMIT 1")
    suspend fun getPlanSettingsDirect(): PlanSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlanSettings(settings: PlanSettingsEntity)

    @Query("SELECT * FROM plan_category_allocations")
    fun getPlanCategoryAllocations(): Flow<List<PlanCategoryAllocationEntity>>

    @Query("SELECT * FROM plan_category_allocations")
    suspend fun getPlanCategoryAllocationsDirect(): List<PlanCategoryAllocationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlanCategoryAllocations(allocations: List<PlanCategoryAllocationEntity>)

    @Query("SELECT * FROM plan_sub_allocations")
    fun getPlanSubAllocations(): Flow<List<PlanSubAllocationEntity>>

    @Query("SELECT * FROM plan_sub_allocations")
    suspend fun getPlanSubAllocationsDirect(): List<PlanSubAllocationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlanSubAllocations(allocations: List<PlanSubAllocationEntity>)

    // --- Budget Cycles ---
    @Query("SELECT * FROM budget_cycles WHERE isClosed = 0 ORDER BY startDateMillis DESC LIMIT 1")
    fun getActiveCycle(): Flow<BudgetCycleEntity?>

    @Query("SELECT * FROM budget_cycles WHERE isClosed = 0 ORDER BY startDateMillis DESC LIMIT 1")
    suspend fun getActiveCycleDirect(): BudgetCycleEntity?

    @Query("SELECT * FROM budget_cycles WHERE id = :id LIMIT 1")
    suspend fun getCycleById(id: String): BudgetCycleEntity?

    @Query("SELECT * FROM budget_cycles ORDER BY startDateMillis DESC")
    fun getAllCycles(): Flow<List<BudgetCycleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCycle(cycle: BudgetCycleEntity)

    @Update
    suspend fun updateCycle(cycle: BudgetCycleEntity)

    // --- Cycle Budgets ---
    @Query("SELECT * FROM cycle_category_budgets WHERE cycleId = :cycleId")
    fun getCategoryBudgetsForCycle(cycleId: String): Flow<List<CycleCategoryBudgetEntity>>

    @Query("SELECT * FROM cycle_category_budgets WHERE cycleId = :cycleId")
    suspend fun getCategoryBudgetsForCycleDirect(cycleId: String): List<CycleCategoryBudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategoryBudgets(budgets: List<CycleCategoryBudgetEntity>)

    @Query("SELECT * FROM cycle_sub_budgets WHERE cycleId = :cycleId")
    fun getSubBudgetsForCycle(cycleId: String): Flow<List<CycleSubBudgetEntity>>

    @Query("SELECT * FROM cycle_sub_budgets WHERE cycleId = :cycleId")
    suspend fun getSubBudgetsForCycleDirect(cycleId: String): List<CycleSubBudgetEntity>

    @Query("SELECT * FROM cycle_sub_budgets WHERE cycleId = :cycleId AND subcategoryId = :subcategoryId LIMIT 1")
    suspend fun getSubBudget(cycleId: String, subcategoryId: String): CycleSubBudgetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSubBudgets(budgets: List<CycleSubBudgetEntity>)

    @Update
    suspend fun updateSubBudget(subBudget: CycleSubBudgetEntity)

    // --- Transactions ---
    @Query("SELECT * FROM transactions WHERE cycleId = :cycleId AND isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    fun getTransactionsForCycle(cycleId: String): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    fun getAllTransactionsFlow(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE cycleId = :cycleId AND isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    suspend fun getTransactionsForCycleDirect(cycleId: String): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    fun getAllTransactions(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY dateMillis DESC, createdAtMillis DESC")
    suspend fun getAllTransactionsDirect(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: String): TransactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Update
    suspend fun updateTransaction(transaction: TransactionEntity)

    @Query("UPDATE transactions SET isDeleted = 1 WHERE id = :id")
    suspend fun softDeleteTransaction(id: String)

    // --- Planned Items ---
    @Query("SELECT * FROM planned_items WHERE isActive = 1 ORDER BY dueDayOfMonth ASC")
    fun getAllPlannedItems(): Flow<List<PlannedItemEntity>>

    @Query("SELECT * FROM planned_items WHERE isActive = 1 ORDER BY dueDayOfMonth ASC")
    suspend fun getAllPlannedItemsDirect(): List<PlannedItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlannedItem(item: PlannedItemEntity)

    @Update
    suspend fun updatePlannedItem(item: PlannedItemEntity)

    @Query("DELETE FROM planned_items WHERE id = :id")
    suspend fun deletePlannedItem(id: String)

    // --- Fund Profiles ---
    @Query("SELECT * FROM fund_profiles")
    fun getAllFunds(): Flow<List<FundProfileEntity>>

    @Query("SELECT * FROM fund_profiles")
    suspend fun getAllFundsDirect(): List<FundProfileEntity>

    @Query("SELECT * FROM fund_profiles WHERE id = :id LIMIT 1")
    suspend fun getFundById(id: String): FundProfileEntity?

    @Query("SELECT * FROM fund_profiles WHERE subcategoryId = :subcategoryId LIMIT 1")
    suspend fun getFundBySubcategory(subcategoryId: String): FundProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFund(fund: FundProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFunds(funds: List<FundProfileEntity>)

    @Update
    suspend fun updateFund(fund: FundProfileEntity)

    @Query("DELETE FROM fund_profiles WHERE id = :id")
    suspend fun deleteFund(id: String)

    @Query("UPDATE fund_profiles SET currentBalancePaise = currentBalancePaise + :deltaPaise WHERE id = :id")
    suspend fun updateFundBalance(id: String, deltaPaise: Long)

    // --- Accounts ---
    @Query("SELECT * FROM accounts")
    fun getAllAccounts(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts")
    suspend fun getAllAccountsDirect(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getAccountById(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccounts(accounts: List<AccountEntity>)

    @Query("UPDATE accounts SET balancePaise = balancePaise + :deltaPaise WHERE id = :id")
    suspend fun updateAccountBalance(id: String, deltaPaise: Long)

    // --- Adjustments ---
    @Query("SELECT * FROM adjustments WHERE cycleId = :cycleId ORDER BY timestampMillis DESC")
    fun getAdjustmentsForCycle(cycleId: String): Flow<List<AdjustmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAdjustment(adjustment: AdjustmentEntity)
}
