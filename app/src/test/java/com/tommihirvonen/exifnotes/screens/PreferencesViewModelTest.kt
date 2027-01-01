/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.screens

import androidx.preference.PreferenceManager
import com.google.maps.android.compose.MapType
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.screens.settings.DatabaseImportState
import com.tommihirvonen.exifnotes.screens.settings.PicturesExportMessage
import com.tommihirvonen.exifnotes.screens.framesmap.FramesMapViewModel
import com.tommihirvonen.exifnotes.screens.location.LocationPickViewModel
import com.tommihirvonen.exifnotes.screens.settings.SettingsViewModel
import com.tommihirvonen.exifnotes.screens.settings.SettingsWorkScheduler
import com.tommihirvonen.exifnotes.screens.settings.SettingsDocumentGateway
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.RollFilterMode
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesExportWorker
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesImportWorker
import com.tommihirvonen.exifnotes.di.pictures.PicturesExportOutcome
import com.tommihirvonen.exifnotes.di.pictures.PicturesExportStatus
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.theme.Theme
import com.tommihirvonen.exifnotes.theme.ThemeViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Looper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDateTime
import java.util.UUID
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreferencesViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private lateinit var fixture: AppDatabaseFixture
    private val preferences by lazy { PreferenceManager.getDefaultSharedPreferences(application) }

    @Before
    fun setUp() {
        application.databaseList().forEach(application::deleteDatabase)
        preferences.edit().clear().commit()
        fixture = AppDatabaseFixture(application)
    }

    @After
    fun tearDown() {
        fixture.close()
        preferences.edit().clear().commit()
        application.databaseList().forEach(application::deleteDatabase)
    }

    @Test
    fun settingsViewModel_readsAndPersistsPreferenceChanges() {
        preferences.edit()
            .putBoolean(SettingsViewModel.KEY_GPS_UPDATE, false)
            .putString(SettingsViewModel.KEY_ARTIST_NAME, "Initial artist")
            .putString(SettingsViewModel.KEY_FILE_ENDING, ".jpeg")
            .commit()
        val viewModel = settingsViewModel(RecordingScheduler(), RecordingDocuments())

        assertFalse(viewModel.locationUpdatesEnabled.value)
        assertEquals("Initial artist", viewModel.artistName.value)
        viewModel.setArtistName("Updated artist")
        viewModel.setCopyrightInfo("Copyright 2026")
        viewModel.setExiftoolPath("/usr/bin/")
        viewModel.setPathToPictures("/Pictures")
        viewModel.setFileEnding(".tif")
        viewModel.setIgnoreWarnings(true)
        viewModel.setLocationUpdatesEnabled(true)

        assertEquals("Updated artist", viewModel.artistName.value)
        assertEquals("Copyright 2026", viewModel.copyrightInfo.value)
        assertEquals("/usr/bin/", viewModel.exiftoolPath.value)
        assertEquals("/Pictures", viewModel.pathToPictures.value)
        assertEquals(".tif", viewModel.fileEnding.value)
        assertTrue(viewModel.ignoreWarnings.value)
        assertTrue(viewModel.locationUpdatesEnabled.value)
        assertEquals("Updated artist", preferences.getString(SettingsViewModel.KEY_ARTIST_NAME, null))
        assertEquals(".tif", preferences.getString(SettingsViewModel.KEY_FILE_ENDING, null))
        assertTrue(preferences.getBoolean(SettingsViewModel.KEY_IGNORE_WARNINGS, false))
    }

    @Test
    fun settingsViewModel_acceptsTermsAndReflectsState() {
        val viewModel = settingsViewModel(RecordingScheduler(), RecordingDocuments())

        assertFalse(viewModel.termsOfUseAccepted.value)
        viewModel.acceptTermsOfUse()

        assertTrue(viewModel.termsOfUseAccepted.value)
    }

    @Test
    fun settingsSchedulesComplementaryPictureWorkersWithUri() {
        val scheduler = RecordingScheduler()
        val documents = RecordingDocuments()
        val viewModel = settingsViewModel(scheduler, documents)
        val uri = android.net.Uri.parse("content://test/pictures")

        viewModel.exportComplementaryPictures(uri)
        viewModel.importComplementaryPictures(uri)

        assertEquals(2, scheduler.requests.size)
        val exportData = scheduler.requests[0].workSpec.input
        assertEquals(uri.toString(), exportData.getString(ComplementaryPicturesExportWorker.TARGET_URI))
        val importData = scheduler.requests[1].workSpec.input
        assertEquals(uri.toString(), importData.getString(ComplementaryPicturesImportWorker.TARGET_URI))
    }

    @Test
    fun settingsExportComplementaryPicturesHandlesManyFilenames() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Large Roll", date = LocalDateTime.now()))
        repeat(1000) { index ->
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = index + 1,
                    date = LocalDateTime.now(),
                    pictureFilename = "${UUID.randomUUID()}.jpg"
                )
            )
        }

        val scheduler = RecordingScheduler()
        val viewModel = settingsViewModel(scheduler, RecordingDocuments())
        val uri = android.net.Uri.parse("content://test/pictures")

        viewModel.exportComplementaryPictures(uri)

        assertEquals(1, scheduler.requests.size)
        val exportData = scheduler.requests[0].workSpec.input
        assertEquals(uri.toString(), exportData.getString(ComplementaryPicturesExportWorker.TARGET_URI))
    }

    @Test
    fun settingsShowsIncompletePictureBackupFromWorkResult() {
        val scheduler = RecordingScheduler()
        val viewModel = settingsViewModel(scheduler, RecordingDocuments())
        viewModel.exportComplementaryPictures(Uri.parse("content://test/pictures"))
        val request = scheduler.requests.single()
        scheduler.workInfo.value = WorkInfo(
            id = request.id,
            state = WorkInfo.State.SUCCEEDED,
            tags = request.tags,
            outputData = PicturesExportOutcome(PicturesExportStatus.INCOMPLETE, written = 3, missing = 2).toData()
        )

        shadowOf(Looper.getMainLooper()).idle()

        val message = PicturesExportMessage(
            request.id,
            application.getString(R.string.PicturesExportIncompleteMessage, 3, 2)
        )
        assertEquals(message, viewModel.picturesExportMessage.value)

        viewModel.acknowledgePicturesExport(message.copy(workId = UUID.randomUUID()))
        assertEquals(message, viewModel.picturesExportMessage.value)
        viewModel.acknowledgePicturesExport(message)
        assertEquals(null, viewModel.picturesExportMessage.value)
    }

    @Test
    fun databaseExportWritesOpenableBackupAndCallsSuccessAfterClose() = runBlocking {
        fixture.rollRepository.addRoll(Roll(name = "Exported Roll", date = LocalDateTime.now()))
        val documents = RecordingDocuments()
        val viewModel = settingsViewModel(RecordingScheduler(), documents)
        var succeeded = false
        var failed = false

        viewModel.exportDatabase(android.net.Uri.parse("content://test/export"), {
            assertTrue(documents.outputClosed)
            succeeded = true
        }, { failed = true })

        assertTrue(succeeded)
        assertFalse(failed)
        val backup = File.createTempFile("app-export-test", ".db", application.cacheDir)
        try {
            backup.writeBytes(documents.output.toByteArray())
            SQLiteDatabase.openDatabase(backup.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT rollname FROM rolls", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("Exported Roll", cursor.getString(0))
                    assertFalse(cursor.moveToNext())
                }
            }
        } finally {
            SQLiteDatabase.deleteDatabase(backup)
        }
        assertNoExportSnapshots()
    }

    @Test
    fun databaseImportRejectsNonDatabaseDocumentBeforeCopying() {
        val documents = RecordingDocuments().apply { name = "notes.txt" }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)

        val outcome = importDatabase(viewModel) as DatabaseImportState.Finished

        assertEquals("Not a valid .db file!", outcome.message)
        assertFalse(documents.cacheCopyRequested)
    }

    @Test
    fun databaseImportCopiesDatabaseAndReportsSuccess() {
        fixture.rollRepository.addRoll(Roll(name = "Active Roll", date = LocalDateTime.now()))
        val sourceCopy = File.createTempFile("app-import-test", ".db", application.cacheDir)
        fixture.database.getDatabaseFile().copyTo(sourceCopy, overwrite = true)
        SQLiteDatabase.openDatabase(sourceCopy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { sourceDb ->
            sourceDb.delete("rolls", null, null)
            val values = ContentValues().apply {
                put("rollname", "Imported Roll")
                put("roll_date", "2026-12-24 12:00:00")
            }
            sourceDb.insert("rolls", null, values)
        }

        val documents = RecordingDocuments().apply { cachedFile = sourceCopy }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)

        val outcome = importDatabase(viewModel) as DatabaseImportState.Finished

        assertEquals(application.getString(R.string.DatabaseImported), outcome.message)
        assertTrue(outcome.imported)
        assertFalse("Temporary cache file must be deleted", sourceCopy.exists())
        assertEquals(listOf("Imported Roll"), fixture.rollRepository.getRolls(RollFilterMode.All).map { it.name })
    }

    @Test
    fun databaseImportReportsInvalidBackupAndPreservesOriginalData() {
        fixture.rollRepository.addRoll(Roll(name = "Preserved Roll", date = LocalDateTime.now()))
        val corruptCopy = File.createTempFile("app-corrupt-test", ".db", application.cacheDir).apply {
            writeBytes("not a database file".toByteArray())
        }
        val documents = RecordingDocuments().apply { cachedFile = corruptCopy }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)

        val outcome = importDatabase(viewModel) as DatabaseImportState.Finished

        assertFalse(outcome.imported)
        assertEquals(application.getString(R.string.DatabaseImportInvalidBackup), outcome.message)
        assertFalse("Temporary cache file must be deleted even on failure", corruptCopy.exists())
        assertEquals(listOf("Preserved Roll"), fixture.rollRepository.getRolls(RollFilterMode.All).map { it.name })
    }

    @Test
    fun databaseImportAsksUserToUpdateForNewerBackup() {
        val newerBackup = File.createTempFile("app-newer-backup", ".db", application.cacheDir)
        val currentVersion = fixture.database.writableDatabase.version
        SQLiteDatabase.openOrCreateDatabase(newerBackup, null).use { it.version = currentVersion + 1 }
        val documents = RecordingDocuments().apply { cachedFile = newerBackup }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)

        val outcome = importDatabase(viewModel) as DatabaseImportState.Finished

        assertEquals(application.getString(R.string.DatabaseImportNewerVersion), outcome.message)
        assertFalse(newerBackup.exists())
    }

    @Test
    fun databaseImportReportsUnreadableDocument() {
        val documents = RecordingDocuments().apply { name = null }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)

        val outcome = importDatabase(viewModel) as DatabaseImportState.Finished

        assertEquals("Could not read source document name", outcome.message)
        assertFalse(documents.cacheCopyRequested)
    }

    @Test
    fun databaseImportReportsCacheCopyFailure() {
        val documents = RecordingDocuments().apply {
            cacheCopyError = IOException("Failed to read from content provider")
        }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)

        val outcome = importDatabase(viewModel) as DatabaseImportState.Finished

        assertEquals("Failed to read from content provider", outcome.message)
        assertTrue(documents.cacheCopyRequested)
    }

    @Test
    fun databaseImportWithMissingCamera_canBeDiscardedOrConfirmed() = runBlocking {
        fixture.rollRepository.addRoll(Roll(name = "Active Roll", date = LocalDateTime.now()))
        val documents = RecordingDocuments()
        val viewModel = settingsViewModel(RecordingScheduler(), documents)
        val source = Uri.parse("content://test/import")

        fun stageSource(): File {
            val cached = File.createTempFile("app-import-orphan", ".db", application.cacheDir)
            fixture.database.getDatabaseFile().copyTo(cached, overwrite = true)
            SQLiteDatabase.openDatabase(cached.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use {
                it.setForeignKeyConstraintsEnabled(false)
                it.execSQL("UPDATE rolls SET rollname = 'Imported Roll', camera_id = 9999")
            }
            documents.cachedFile = cached
            return cached
        }

        val discarded = stageSource()
        viewModel.importDatabaseFrom(source)
        assertEquals(DatabaseImportState.NeedsConfirmation, viewModel.databaseImportState.value)
        assertFalse(discarded.exists())
        assertEquals(listOf("Active Roll"), fixture.rollRepository.getRolls(RollFilterMode.All).map { it.name })
        viewModel.discardDatabaseImport()
        viewModel.installPendingImport()
        assertEquals(DatabaseImportState.Idle, viewModel.databaseImportState.value)
        assertEquals(listOf("Active Roll"), fixture.rollRepository.getRolls(RollFilterMode.All).map { it.name })

        val accepted = stageSource()
        viewModel.importDatabaseFrom(source)
        assertEquals(DatabaseImportState.NeedsConfirmation, viewModel.databaseImportState.value)
        assertFalse(accepted.exists())
        viewModel.installPendingImport()
        assertEquals(
            DatabaseImportState.Finished(application.getString(R.string.DatabaseImported), imported = true),
            viewModel.databaseImportState.value
        )
        val roll = fixture.rollRepository.getRolls(RollFilterMode.All).single()
        assertEquals("Imported Roll", roll.name)
        assertEquals("Imported Roll", fixture.rollRepository.getRoll(roll.id)?.name)
        assertTrue(fixture.frameRepository.getFrames(roll).isEmpty())
    }

    @Test
    fun databaseExportReportsUnavailableDestination() = runBlocking {
        val documents = RecordingDocuments().apply { outputAvailable = false }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)
        var failed = false

        viewModel.exportDatabase(android.net.Uri.parse("content://test/export"), {
            throw AssertionError("Export succeeded without a destination")
        }, { failed = true })

        assertTrue(failed)
        assertNoExportSnapshots()
    }

    @Test
    fun databaseExportReportsDestinationCloseFailureAndDeletesSnapshot() = runBlocking {
        val documents = RecordingDocuments().apply { outputCloseError = IOException("Close failed") }
        val viewModel = settingsViewModel(RecordingScheduler(), documents)
        var failed = false

        viewModel.exportDatabase(android.net.Uri.parse("content://test/export"), {
            throw AssertionError("Export succeeded after a destination error")
        }, { failed = true })

        assertTrue(failed)
        assertTrue(documents.outputClosed)
        assertNoExportSnapshots()
    }

    private fun importDatabase(viewModel: SettingsViewModel): DatabaseImportState = runBlocking {
        viewModel.importDatabaseFrom(Uri.parse("content://test/import"))
        viewModel.databaseImportState.value
    }

    private fun assertNoExportSnapshots() {
        assertTrue(application.cacheDir.listFiles().orEmpty().none { it.name.startsWith("filmnotes-export-") })
    }

    private class RecordingScheduler : SettingsWorkScheduler {
        val requests = mutableListOf<OneTimeWorkRequest>()
        val workInfo = MutableStateFlow<WorkInfo?>(null)
        override fun enqueue(request: OneTimeWorkRequest) { requests += request }
        override fun observe(id: UUID) = workInfo
    }

    private fun settingsViewModel(scheduler: RecordingScheduler, documents: RecordingDocuments) =
        SettingsViewModel(application, fixture.database, scheduler, documents)

    private class RecordingDocuments : SettingsDocumentGateway {
        var name: String? = "backup.db"
        var outputAvailable = true
        var cacheCopyRequested = false
        var cacheCopyError: IOException? = null
        var cachedFile: File? = null
        var outputClosed = false
        var outputCloseError: IOException? = null
        val output = object : ByteArrayOutputStream() {
            override fun close() {
                outputClosed = true
                super.close()
                outputCloseError?.let { throw it }
            }
        }
        override fun displayName(uri: android.net.Uri): String? = name
        override fun openOutput(uri: android.net.Uri): OutputStream? = if (outputAvailable) output else null
        override fun cacheCopy(uri: android.net.Uri): File {
            cacheCopyRequested = true
            cacheCopyError?.let { throw it }
            cachedFile?.let { return it }
            throw IOException("Not used in this test")
        }
    }

    @Test
    fun themeViewModel_mapsUnknownPreferenceToAutoAndPersistsSelection() {
        preferences.edit().putString(ThemeViewModel.KEY_APP_THEME, "unrecognized").commit()
        val viewModel = ThemeViewModel(application)
        assertEquals(Theme.Auto, viewModel.theme.value)

        viewModel.setTheme(Theme.Dark)

        assertEquals(Theme.Dark, viewModel.theme.value)
        assertEquals("DARK", preferences.getString(ThemeViewModel.KEY_APP_THEME, null))
    }

    @Test
    fun framesMapViewModel_persistsMapTypeAndFallsBackForUnknownValue() {
        preferences.edit().putInt(LocationPickViewModel.KEY_MAP_TYPE, Int.MAX_VALUE).commit()
        val viewModel = FramesMapViewModel(application)
        assertEquals(MapType.NORMAL, viewModel.mapType.value)

        viewModel.setMapType(MapType.SATELLITE)

        assertEquals(MapType.SATELLITE, viewModel.mapType.value)
        assertEquals(MapType.SATELLITE.ordinal,
            preferences.getInt(LocationPickViewModel.KEY_MAP_TYPE, MapType.NORMAL.value))
    }
}
