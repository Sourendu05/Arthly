package com.sourendu.arthly.model.di

import android.content.Context
import androidx.room.Room
import com.sourendu.arthly.model.database.ArthlyDao
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.Migrations
import com.sourendu.arthly.model.domain.TimeProvider
import com.sourendu.arthly.model.repository.ArthlyRepository
import com.sourendu.arthly.model.repository.ArthlyRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindRepository(impl: ArthlyRepositoryImpl): ArthlyRepository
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
    fun provideDao(database: ArthlyDatabase): ArthlyDao {
        return database.dao()
    }

    @Provides
    @Singleton
    fun provideTimeProvider(): TimeProvider = TimeProvider { System.currentTimeMillis() }
}
