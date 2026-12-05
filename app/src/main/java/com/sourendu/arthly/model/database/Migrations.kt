package com.sourendu.arthly.model.database

import androidx.room.migration.Migration

/**
 * Explicit schema migrations. Version 2 is the baseline (app/schemas/.../2.json).
 *
 * Every future bump of [ArthlyDatabase]'s version must add a [Migration] here, commit the newly
 * exported schema JSON and extend `MigrationTest`. User data is never dropped on upgrade.
 */
object Migrations {
    val ALL: Array<Migration> = emptyArray()
}
