/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.DatabaseImportResult
import com.tommihirvonen.exifnotes.data.constants.KEY_CAMERA_MAKE
import com.tommihirvonen.exifnotes.data.constants.KEY_CAMERA_MODEL
import com.tommihirvonen.exifnotes.data.constants.KEY_CAMERA_SHUTTER_INCREMENTS
import com.tommihirvonen.exifnotes.data.constants.KEY_CAMERA_EXPOSURE_COMP_INCREMENTS
import com.tommihirvonen.exifnotes.data.constants.TABLE_CAMERAS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseImportTest {
    private lateinit var context: Context
    private var database: Database? = null
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("filmnotes.db")
        context.deleteDatabase("filmnotes.db_backup")
    }

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase("filmnotes.db")
        context.deleteDatabase("filmnotes.db_backup")
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
    }

    @Test
    fun nonExistentFile_reportsInvalidBackup() {
        val db = Database(context).also { database = it }
        db.writableDatabase
        assertEquals(
            DatabaseImportResult.INVALID_BACKUP,
            db.importDatabase(File(context.cacheDir, "non_existent.db").absolutePath)
        )
    }

    @Test
    fun versionZeroBackup_reportsInvalidBackupAndPreservesActiveData() {
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "ActiveMake", "ActiveModel")
        val importFile = tempFile("version_zero.db")
        SQLiteDatabase.openOrCreateDatabase(importFile, null).use { source ->
            // Write a valid SQLite file without setting the Exif Notes schema version.
            source.execSQL("CREATE TABLE unrelated (id INTEGER PRIMARY KEY)")
            assertEquals(0, source.version)
        }

        assertEquals(DatabaseImportResult.INVALID_BACKUP, db.importDatabase(importFile.absolutePath))
        db.close()
        assertEquals(listOf("ActiveModel"), getCameraModels(db.readableDatabase))
    }

    @Test
    fun newerVersionBackup_reportsNewerVersionAndPreservesActiveData() {
        val db = Database(context).also { database = it }
        val live = db.writableDatabase
        insertCamera(live, "ActiveMake", "ActiveModel")
        val currentVersion = live.version
        db.close()

        val importFile = db.getDatabaseFile().copyTo(tempFile("newer_version.db"), overwrite = true)
        SQLiteDatabase.openDatabase(importFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { source ->
            source.delete(TABLE_CAMERAS, null, null)
            insertCamera(source, "ImportedMake", "ImportedModel")
            source.version = currentVersion + 1
        }

        assertEquals(DatabaseImportResult.NEWER_VERSION, db.importDatabase(importFile.absolutePath))
        assertEquals(currentVersion, db.readableDatabase.version)
        assertEquals(listOf("ActiveModel"), getCameraModels(db.readableDatabase))
    }

    @Test
    fun successfulImport_replacesActiveDatabaseContents() {
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "ActiveMake", "ActiveModel")
        db.close()

        // Prepare an import file from a valid database seeded with different data
        val importFile = tempFile("import_valid.db")
        db.getDatabaseFile().copyTo(importFile, overwrite = true)
        SQLiteDatabase.openDatabase(importFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { sourceSqlite ->
            sourceSqlite.delete(TABLE_CAMERAS, null, null)
            insertCamera(sourceSqlite, "ImportedMake", "ImportedModel")
        }

        // Verify active database starts with ActiveModel
        assertEquals(listOf("ActiveModel"), getCameraModels(db.readableDatabase))

        // Import the new file
        assertEquals(DatabaseImportResult.SUCCESS, db.importDatabase(importFile.absolutePath))

        // Verify active database now contains only imported data
        assertEquals(listOf("ImportedModel"), getCameraModels(db.readableDatabase))
    }

    @Test
    fun corruptFile_triggersRollbackAndPreservesActiveData() {
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "PreservedMake", "PreservedModel")
        db.close()

        val corruptFile = tempFile("corrupt.db").apply {
            writeBytes("not a valid sqlite database header at all".toByteArray())
        }

        assertEquals(DatabaseImportResult.INVALID_BACKUP, db.importDatabase(corruptFile.absolutePath))

        // Verify original data is preserved
        assertEquals(listOf("PreservedModel"), getCameraModels(db.readableDatabase))
    }

    @Test
    fun schemaFailingIntegrityCheck_triggersRollbackAndPreservesActiveData() {
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "PreservedMake", "PreservedModel")
        db.close()

        // Create an SQLite database with the current version but missing a required table
        val invalidSchemaFile = tempFile("invalid_schema.db")
        db.getDatabaseFile().copyTo(invalidSchemaFile, overwrite = true)
        SQLiteDatabase.openDatabase(invalidSchemaFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { foreignDb ->
            foreignDb.execSQL("DROP TABLE $TABLE_CAMERAS;")
        }

        assertEquals(
            DatabaseImportResult.INTEGRITY_CHECK_FAILED,
            db.importDatabase(invalidSchemaFile.absolutePath)
        )

        // Verify original data is preserved
        assertEquals(listOf("PreservedModel"), getCameraModels(db.readableDatabase))
    }

    private fun insertCamera(db: SQLiteDatabase, make: String, model: String) {
        val id = db.insert(TABLE_CAMERAS, null, ContentValues().apply {
            put(KEY_CAMERA_MAKE, make)
            put(KEY_CAMERA_MODEL, model)
            put(KEY_CAMERA_SHUTTER_INCREMENTS, 0)
            put(KEY_CAMERA_EXPOSURE_COMP_INCREMENTS, 0)
        })
        assertTrue("Insert camera should succeed", id > 0)
    }

    private fun getCameraModels(db: SQLiteDatabase): List<String> {
        val models = mutableListOf<String>()
        db.rawQuery("SELECT $KEY_CAMERA_MODEL FROM $TABLE_CAMERAS", null).use { cursor ->
            while (cursor.moveToNext()) {
                models.add(cursor.getString(0))
            }
        }
        return models
    }

    private fun tempFile(name: String): File =
        File(context.cacheDir, name).also { tempFiles.add(it) }
}
