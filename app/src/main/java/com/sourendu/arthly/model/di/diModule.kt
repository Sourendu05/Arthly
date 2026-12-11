package com.sourendu.arthly.model.di

import android.content.Context
import androidx.room.Room
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.Migrations
import com.sourendu.arthly.model.domain.SettingsStore
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.repository.DataStoreSettingsStore
import com.sourendu.arthly.model.domain.repository.AccountRepository
import com.sourendu.arthly.model.domain.repository.BillRepository
import com.sourendu.arthly.model.domain.repository.CycleRepository
import com.sourendu.arthly.model.domain.repository.FundRepository
import com.sourendu.arthly.model.domain.repository.LedgerRepository
import com.sourendu.arthly.model.domain.repository.PlanRepository
import com.sourendu.arthly.model.repository.AccountRepositoryImpl
import com.sourendu.arthly.model.repository.BillRepositoryImpl
import com.sourendu.arthly.model.repository.CycleRepositoryImpl
import com.sourendu.arthly.model.repository.FundRepositoryImpl
import com.sourendu.arthly.model.repository.LedgerRepositoryImpl
import com.sourendu.arthly.model.repository.PlanRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The implementations are `@Singleton` classes, so each binding shares that one instance. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    abstract fun bindCycleRepository(impl: CycleRepositoryImpl): CycleRepository

    @Binds
    abstract fun bindPlanRepository(impl: PlanRepositoryImpl): PlanRepository

    @Binds
    abstract fun bindLedgerRepository(impl: LedgerRepositoryImpl): LedgerRepository

    @Binds
    abstract fun bindBillRepository(impl: BillRepositoryImpl): BillRepository

    @Binds
    abstract fun bindFundRepository(impl: FundRepositoryImpl): FundRepository

    @Binds
    abstract fun bindAccountRepository(impl: AccountRepositoryImpl): AccountRepository

    @Binds
    abstract fun bindSettingsStore(impl: DataStoreSettingsStore): SettingsStore
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ArthlyDatabase {
        return Room.databaseBuilder(
            context,
            ArthlyDatabase::class.java,
            "arthly_database.db"
        )
            .addMigrations(*Migrations.ALL)
            // Version 1 predates schema export and was never released; every later version migrates.
            .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)
            .build()
    }

    @Provides
    @Singleton
    fun provideTimeProvider(): TimeProvider = TimeProvider { System.currentTimeMillis() }
}
