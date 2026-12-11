package com.sourendu.arthly.model.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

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
        AdjustmentEntity::class,
        TransactionEditEntity::class
    ],
    version = 5,
    exportSchema = true
)
@TypeConverters(LenientEnumConverters::class)
abstract class ArthlyDatabase : RoomDatabase() {
    abstract fun dao(): ArthlyDao
}
