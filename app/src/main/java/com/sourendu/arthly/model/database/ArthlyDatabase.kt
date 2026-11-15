package com.sourendu.arthly.model.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        CategoryEntity::class,
        SubcategoryEntity::class,
        PlanSettingsEntity::class,
        PlanCategoryAllocationEntity::class,
        PlanSubAllocationEntity::class,
        BudgetCycleEntity::class,
        CycleCategoryBudgetEntity::class,
        CycleSubBudgetEntity::class,
        TransactionEntity::class,
        PlannedItemEntity::class,
        FundProfileEntity::class,
        AccountEntity::class,
        AdjustmentEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ArthlyDatabase : RoomDatabase() {
    abstract fun dao(): ArthlyDao
}
