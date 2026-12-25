/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.data.integrity

import android.database.sqlite.SQLiteDatabase
import android.content.Context
import com.tommihirvonen.exifnotes.database.fixtures.DatabaseTestFixture
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IntegrityCheckTest {
    private lateinit var context: Context
    private var fixture: DatabaseTestFixture? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("filmnotes.db")
    }

    @After
    fun tearDown() {
        fixture?.close()
        context.deleteDatabase("filmnotes.db")
    }

    @Test
    fun production_current_schema_passes_integrity_check() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture

        assertTrue(ExifNotesIntegrityCheck(testFixture.database.readableDatabase).runCheck())
    }

    @Test
    fun column_check_accepts_integer_text_primary_key_and_autoincrement_metadata() =
        withSchema("create table sample(id integer primary key autoincrement, name text not null)") { db ->
            assertTrue(ColumnIntegrityCheck("sample", "id", Datatype.INT)
                .primaryKey().autoIncrement().check(db))
            assertTrue(ColumnIntegrityCheck("sample", "name", Datatype.TEXT).notNull().check(db))
        }

    @Test
    fun column_check_rejects_missing_column_wrong_type_nullability_and_primary_key() =
        withSchema("create table sample(id text, optional integer)") { db ->
            assertFalse(ColumnIntegrityCheck("sample", "missing", Datatype.TEXT).check(db))
            assertFalse(ColumnIntegrityCheck("sample", "id", Datatype.INT).check(db))
            assertFalse(ColumnIntegrityCheck("sample", "id", Datatype.TEXT).notNull().check(db))
            assertFalse(ColumnIntegrityCheck("sample", "optional", Datatype.INT).primaryKey().check(db))
        }

    @Test
    fun column_check_rejects_missing_autoincrement_and_wrong_foreign_key_action() =
        withSchema(
            "create table parent(id integer primary key); " +
                "create table child(parent_id integer references parent on delete cascade)"
        ) { db ->
            assertFalse(ColumnIntegrityCheck("parent", "id", Datatype.INT)
                .primaryKey().autoIncrement().check(db))
            assertFalse(ColumnIntegrityCheck("child", "parent_id", Datatype.INT)
                .foreignKey("parent", OnDelete.SET_NULL).check(db))
        }

    @Test
    fun column_check_accepts_matching_foreign_key_target_and_cascade_action() =
        withSchema(
            "create table parent(id integer primary key); " +
                "create table child(parent_id integer references parent on delete cascade)"
        ) { db ->
            assertTrue(ColumnIntegrityCheck("child", "parent_id", Datatype.INT)
                .foreignKey("parent", OnDelete.CASCADE).check(db))
        }

    @Test
    fun integrity_check_composes_all_declared_table_columns() =
        withSchema("create table sample(id integer primary key autoincrement, name text not null)") { db ->
            assertTrue(SampleIntegrityCheck(db).runCheck())
            assertFalse(SampleIntegrityCheck(db, requireMissingColumn = true).runCheck())
        }

    private fun withSchema(createSql: String, block: (SQLiteDatabase) -> Unit) {
        val db = SQLiteDatabase.create(null)
        db.use { db ->
            createSql
                .split(';')
                .map(String::trim)
                .filter(String::isNotEmpty)
                .forEach(db::execSQL)
            block(db)
        }
    }

    private class SampleIntegrityCheck(
        db: SQLiteDatabase,
        requireMissingColumn: Boolean = false
    ) : IntegrityCheck(db) {
        init {
            table("sample") {
                col("id", Datatype.INT).primaryKey().autoIncrement()
                col("name", Datatype.TEXT).notNull()
                if (requireMissingColumn) col("absent", Datatype.INT)
            }
        }
    }
}
