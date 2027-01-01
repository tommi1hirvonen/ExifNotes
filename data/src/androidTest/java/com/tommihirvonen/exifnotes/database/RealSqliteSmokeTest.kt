/*
 * Exif Notes
 * Copyright (C) 2026  Tommi Hirvonen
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
import androidx.core.database.sqlite.transaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.DatabaseImportResult
import com.tommihirvonen.exifnotes.data.constants.*
import com.tommihirvonen.exifnotes.data.integrity.ExifNotesIntegrityCheck
import com.tommihirvonen.exifnotes.data.repositories.CameraRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RealSqliteSmokeTest {
    private lateinit var context: Context
    private var database: Database? = null
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase("filmnotes.db")
        context.deleteDatabase("filmnotes.db_backup")
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
        context.deleteDatabase("filmnotes.db")
        context.deleteDatabase("filmnotes.db_backup")
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
    }

    @Test
    fun freshDatabase_passesIntegrityCheckAndEnablesForeignKeys() {
        val db = Database(context).also { database = it }
        val sqlite = db.writableDatabase

        assertEquals(28, sqlite.version)
        assertTrue(ExifNotesIntegrityCheck(sqlite).runCheck())

        val foreignKeys = sqlite.rawQuery("PRAGMA foreign_keys;", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }
        assertEquals(1, foreignKeys)
    }

    @Test
    fun upgradeDirectlyFrom25To28_preservesRowsAndAddsExpectedColumns() {
        Database(context, 25).use { helper ->
            val sqlite = helper.writableDatabase
            sqlite.insert(TABLE_FILTERS, null, ContentValues().apply {
                put(KEY_FILTER_ID, 7L)
                put(KEY_FILTER_MAKE, "Hoya")
                put(KEY_FILTER_MODEL, "ND")
            })
            val rollId = sqlite.insert(TABLE_ROLLS, null, ContentValues().apply {
                put(KEY_ROLL_ID, 3L)
                put(KEY_ROLLNAME, "Real SQLite roll")
                put(KEY_ROLL_DATE, "2024-06-01T10:20:30")
            })
            sqlite.insert(TABLE_FRAMES, null, ContentValues().apply {
                put(KEY_FRAME_ID, 9L)
                put(KEY_ROLL_ID, rollId)
                put(KEY_COUNT, 1)
                put(KEY_DATE, "2024-06-01T10:20:30")
            })
        }

        val db = Database(context).also { database = it }
        val sqlite = db.writableDatabase

        assertEquals(28, sqlite.version)
        assertTrue(ExifNotesIntegrityCheck(sqlite).runCheck())

        sqlite.rawQuery(
            "SELECT $KEY_FILTER_MAKE, $KEY_FILTER_MODEL, $KEY_FILTER_TYPE, $KEY_FILTER_FACTOR, $KEY_FILTER_THREAD_SIZE " +
                "FROM $TABLE_FILTERS WHERE $KEY_FILTER_ID = 7",
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Hoya", cursor.getString(0))
            assertEquals("ND", cursor.getString(1))
            assertEquals(0, cursor.getInt(2))
            assertEquals("1.0", cursor.getString(3))
            assertTrue(cursor.isNull(4))
        }

        sqlite.rawQuery(
            "SELECT $KEY_ROLL_ID, $KEY_COUNT, $KEY_DATE, $KEY_TIME_ZONE_ID, $KEY_UTC_OFFSET_SECONDS " +
                "FROM $TABLE_FRAMES WHERE $KEY_FRAME_ID = 9",
            null
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(3L, cursor.getLong(0))
            assertEquals(1, cursor.getInt(1))
            assertEquals("2024-06-01T10:20:30", cursor.getString(2))
            assertTrue(cursor.isNull(3))
            assertTrue(cursor.isNull(4))
        }
    }

    @Test
    fun deletingRoll_cascadesToFrames() {
        val db = Database(context).also { database = it }
        val sqlite = db.writableDatabase

        val rollId = sqlite.insert(TABLE_ROLLS, null, ContentValues().apply {
            put(KEY_ROLLNAME, "Cascade test roll")
            put(KEY_ROLL_DATE, "2024-06-01T10:20:30")
        })
        assertTrue(rollId > 0)

        val frameId = sqlite.insert(TABLE_FRAMES, null, ContentValues().apply {
            put(KEY_ROLL_ID, rollId)
            put(KEY_COUNT, 1)
            put(KEY_DATE, "2024-06-01T10:25:00")
        })
        assertTrue(frameId > 0)

        assertEquals(1, sqlite.delete(TABLE_ROLLS, "$KEY_ROLL_ID = ?", arrayOf(rollId.toString())))

        val remainingFrames = sqlite.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_FRAMES WHERE $KEY_ROLL_ID = ?",
            arrayOf(rollId.toString())
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }
        assertEquals(0, remainingFrames)
    }

    @Test
    fun importDatabase_withCorruptFile_reportsInvalidBackupAndPreservesPreviousDatabase() {
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "PreservedMake", "PreservedModel")
        db.close()

        val corruptFile = tempFile("corrupt.db").apply {
            writeBytes("not a valid sqlite database header at all".toByteArray())
        }

        assertEquals(DatabaseImportResult.INVALID_BACKUP, db.importDatabase(corruptFile.absolutePath))
        assertEquals(listOf("PreservedModel"), getCameraModels(db.readableDatabase))
    }

    @Test
    fun importDatabase_withVersion25Backup_migratesBeforeReplacingActiveDatabase() {
        val importFile = version25Backup("import_v25.db")
        val db = Database(context).also { database = it }
        val live = db.writableDatabase
        assertTrue(live.enableWriteAheadLogging())
        insertCamera(live, "ActiveMake", "ActiveModel")

        assertEquals(DatabaseImportResult.SUCCESS, db.importDatabase(importFile.absolutePath))
        val imported = db.readableDatabase
        assertEquals(28, imported.version)
        assertTrue(ExifNotesIntegrityCheck(imported).runCheck())
        assertEquals(listOf("ImportedModel"), getCameraModels(imported))

        val recovery = context.getDatabasePath("filmnotes.db_backup")
        SQLiteDatabase.openDatabase(recovery.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use {
            assertEquals(listOf("ActiveModel"), getCameraModels(it))
        }
    }

    @Test
    fun importDatabase_withOrphanedFrame_discardKeepsLiveAndRecoveryDatabases() {
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "ActiveMake", "ActiveModel")
        db.close()
        val recovery = db.getDatabaseFile().copyTo(context.getDatabasePath("filmnotes.db_backup"))
        val recoveryBytes = recovery.readBytes()
        val source = db.getDatabaseFile().copyTo(tempFile("current_with_orphan.db"))
        SQLiteDatabase.openDatabase(source.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use {
            insertOrphanedFrame(it)
        }
        val live = db.writableDatabase

        assertEquals(DatabaseImportResult.FOREIGN_KEY_VIOLATIONS, db.importDatabase(source.path))
        (db.prepareImport(source.path) as Database.PreparedImport).use {
            assertTrue(it.hasForeignKeyViolations)
            assertSame(live, db.readableDatabase)
        }
        assertSame(live, db.readableDatabase)
        assertEquals(listOf("ActiveModel"), getCameraModels(live))
        assertArrayEquals(recoveryBytes, recovery.readBytes())
        assertFalse(db.getDatabaseFile().parentFile!!.listFiles().orEmpty().any {
            it.name.startsWith("filmnotes-import-")
        })
    }

    @Test
    fun importDatabase_withOrphanedFrame_confirmInstallsMigratedCopy() {
        val source = version25Backup("v25_with_orphan.db")
        SQLiteDatabase.openDatabase(source.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use {
            insertOrphanedFrame(it)
        }
        val db = Database(context).also { database = it }
        val live = db.writableDatabase
        insertCamera(live, "ActiveMake", "ActiveModel")

        (db.prepareImport(source.path) as Database.PreparedImport).use {
            assertTrue(it.hasForeignKeyViolations)
            assertSame(live, db.readableDatabase)
            assertTrue(source.delete())
            it.install()
        }

        val imported = db.readableDatabase
        assertEquals(28, imported.version)
        assertEquals(listOf("ImportedModel"), getCameraModels(imported))
        imported.rawQuery("PRAGMA foreign_key_check", null).use {
            assertTrue(it.moveToFirst())
            assertEquals(TABLE_FRAMES, it.getString(0))
        }
        val recovery = context.getDatabasePath("filmnotes.db_backup")
        SQLiteDatabase.openDatabase(recovery.path, null, SQLiteDatabase.OPEN_READONLY).use {
            assertEquals(listOf("ActiveModel"), getCameraModels(it))
        }
    }

    @Test
    fun importDatabase_withMigrationFailure_preservesOpenDatabaseAndDataOnDisk() {
        val importFile = version25Backup("import_v25_broken.db") {
            // Version 26 can run, but version 27 attempts to add this column again.
            it.execSQL(ALTER_TABLE_FRAMES_ADD_TIME_ZONE)
        }
        val db = Database(context).also { database = it }
        val live = db.writableDatabase
        insertCamera(live, "ActiveMake", "ActiveModel")

        assertEquals(DatabaseImportResult.INVALID_BACKUP, db.importDatabase(importFile.absolutePath))
        assertSame(live, db.readableDatabase)
        db.close()
        assertEquals(28, db.readableDatabase.version)
        assertEquals(listOf("ActiveModel"), getCameraModels(db.readableDatabase))
    }

    @Test
    fun importDatabase_withBusyLiveWal_preservesLiveFilesAndPreviousRecovery() {
        val importFile = version25Backup("import_v25.db")
        val db = Database(context).also { database = it }
        insertCamera(db.writableDatabase, "RecoveryMake", "RecoveryModel")
        db.close()

        val live = db.getDatabaseFile()
        val recovery = live.copyTo(context.getDatabasePath("filmnotes.db_backup"))
        val recoveryBytes = recovery.readBytes()
        val wal = File(live.path + "-wal")
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING
        SQLiteDatabase.openDatabase(live.absolutePath, null, flags).use { connection ->
            insertCamera(connection, "LiveMake", "LiveModel")

            // Hold the WAL open and prevent the importer from switching to DELETE mode.
            connection.transaction(exclusive = false) {
                val liveBytes = live.readBytes()
                val walBytes = wal.readBytes()
                assertTrue(walBytes.isNotEmpty())

                val error = assertThrows(IOException::class.java) {
                    db.importDatabase(importFile.absolutePath)
                }

                assertTrue(error.message.orEmpty().startsWith("Could not finalize journal for ${live.name}"))
                assertArrayEquals(liveBytes, live.readBytes())
                assertArrayEquals(walBytes, wal.readBytes())
                assertArrayEquals(recoveryBytes, recovery.readBytes())
            }
        }

        assertEquals(setOf("RecoveryModel", "LiveModel"), getCameraModels(db.readableDatabase).toSet())
    }

    @Test
    fun exportDatabase_roundTripPreservesCommittedWalData() {
        val db = Database(context).also { database = it }
        val sqlite = db.writableDatabase
        assertTrue(sqlite.enableWriteAheadLogging())
        insertCamera(sqlite, "WalMake", "WalModel")

        // Prove the fixture exercises the bug. Copying just the live file loses the committed row.
        val live = db.getDatabaseFile()
        assertTrue(File(live.path + "-wal").length() > 0)
        val mainFileOnly = live.copyTo(tempFile("main_file_only.db"))
        SQLiteDatabase.openDatabase(mainFileOnly.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            assertTrue(getCameraModels(it).isEmpty())
        }

        val backup = tempFile("wal_export.db")
        db.exportDatabase { backup.outputStream() }
        insertCamera(db.writableDatabase, "LaterMake", "LaterModel")

        assertEquals(DatabaseImportResult.SUCCESS, db.importDatabase(backup.path))
        assertEquals(listOf("WalModel"), getCameraModels(db.readableDatabase))
        assertTrue(ExifNotesIntegrityCheck(db.readableDatabase).runCheck())
    }

    @Test
    fun exportDatabase_waitsForTransactionAndReleasesAccessBeforeOpeningDestination() {
        val db = Database(context).also { database = it }
        val cameras = CameraRepository(db, LensRepository(db))
        val transactionStarted = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val exportStarted = CountDownLatch(1)
        val destinationOpened = CountDownLatch(1)
        val resumeExport = CountDownLatch(1)
        val backup = tempFile("concurrent_export.db")
        val executor = Executors.newFixedThreadPool(3)
        try {
            val writer = executor.submit {
                db.writeTransaction {
                    assertTrue(cameras.addCamera(Camera(make = "Test", model = "Before snapshot")).id > 0)
                    transactionStarted.countDown()
                    assertTrue(commit.await(10, TimeUnit.SECONDS))
                }
            }
            assertTrue(transactionStarted.await(10, TimeUnit.SECONDS))
            val export = executor.submit {
                exportStarted.countDown()
                db.exportDatabase {
                    destinationOpened.countDown()
                    assertTrue(resumeExport.await(10, TimeUnit.SECONDS))
                    backup.outputStream()
                }
            }
            assertTrue(exportStarted.await(10, TimeUnit.SECONDS))
            assertFalse(destinationOpened.await(200, TimeUnit.MILLISECONDS))
            commit.countDown()
            writer.get(10, TimeUnit.SECONDS)

            assertTrue(destinationOpened.await(10, TimeUnit.SECONDS))
            executor.submit {
                assertTrue(cameras.addCamera(Camera(make = "Test", model = "After snapshot")).id > 0)
            }.get(10, TimeUnit.SECONDS)
            resumeExport.countDown()
            export.get(10, TimeUnit.SECONDS)

            SQLiteDatabase.openDatabase(backup.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                assertEquals(listOf("Before snapshot"), getCameraModels(it))
            }
            assertEquals(
                setOf("Before snapshot", "After snapshot"),
                getCameraModels(db.readableDatabase).toSet()
            )
        } finally {
            commit.countDown()
            resumeExport.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
        }
    }

    private fun version25Backup(name: String, prepare: (SQLiteDatabase) -> Unit = {}): File {
        val source = Database(context, 25).use { helper ->
            val sqlite = helper.writableDatabase
            insertCamera(sqlite, "ImportedMake", "ImportedModel")
            prepare(sqlite)
            helper.getDatabaseFile()
        }
        val backup = source.copyTo(tempFile(name), overwrite = true)
        assertTrue(context.deleteDatabase(source.name))
        return backup
    }

    private fun insertOrphanedFrame(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(false)
        db.insertOrThrow(TABLE_FRAMES, null, ContentValues().apply {
            put(KEY_ROLL_ID, 9999L)
            put(KEY_COUNT, 1)
            put(KEY_DATE, "2026-12-24 12:00:00")
        })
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
