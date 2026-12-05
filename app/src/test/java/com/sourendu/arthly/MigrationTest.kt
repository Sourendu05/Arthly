package com.sourendu.arthly

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.sourendu.arthly.model.database.ArthlyDatabase
import com.sourendu.arthly.model.database.Migrations
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Creates a database from the exported baseline schema, then opens it with the current code.
 *
 * Fails if a version bump lacks a migration. The pinned identity hash also fails it if entities
 * change without a version bump (the build would otherwise silently rewrite 2.json).
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        ArthlyDatabase::class.java,
    )

    @Test
    fun baselineData_survivesUpgradeToCurrentVersion() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Absolute path: Room 2.8's helper rejects a bare name once it resolves it to a full path.
        val dbPath = context.getDatabasePath(DB_NAME).absolutePath

        helper.createDatabase(dbPath, BASELINE_VERSION).apply {
            query("SELECT identity_hash FROM room_master_table").use { cursor ->
                assertThat(cursor.moveToFirst()).isTrue()
                assertThat(cursor.getString(0)).isEqualTo(BASELINE_IDENTITY_HASH)
            }
            execSQL("INSERT INTO accounts (id, name, type, balancePaise) VALUES ('a1', 'Cash', 'CASH', 12345)")
            close()
        }

        val db = Room.databaseBuilder(context, ArthlyDatabase::class.java, dbPath)
            .addMigrations(*Migrations.ALL)
            .build()
        try {
            val account = db.dao().getAllAccountsDirect().single()
            assertThat(account.balancePaise).isEqualTo(12345L)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB_NAME = "migration-test.db"
        const val BASELINE_VERSION = 2

        /** Identity hash of the shipped version 2 schema. Never change it. */
        const val BASELINE_IDENTITY_HASH = "60b2391facca91d3c337a2703310a58b"
    }
}
