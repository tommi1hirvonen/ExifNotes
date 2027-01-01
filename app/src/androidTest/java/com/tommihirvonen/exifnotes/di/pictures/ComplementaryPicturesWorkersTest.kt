/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.tommihirvonen.exifnotes.di.pictures

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.system.Os
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.repositories.CameraRepository
import com.tommihirvonen.exifnotes.data.repositories.FilmStockRepository
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.data.repositories.LabelRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import com.tommihirvonen.exifnotes.data.repositories.RollRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ComplementaryPicturesWorkersTest {

    private lateinit var context: Context
    private lateinit var picturesDir: File
    private lateinit var tempDir: File
    private lateinit var database: Database
    private lateinit var rollRepository: RollRepository
    private lateinit var frameRepository: FrameRepository
    private val createdPictureFiles = mutableListOf<File>()
    private val databaseName = "picture-worker-test-${UUID.randomUUID()}.db"
    private var preExistingExternalCacheFiles: Set<String> = emptySet()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        val databaseContext = object : ContextWrapper(context) {
            override fun getDatabasePath(name: String): File = context.getDatabasePath(databaseName)

            override fun openOrCreateDatabase(
                name: String,
                mode: Int,
                factory: SQLiteDatabase.CursorFactory?
            ): SQLiteDatabase = context.openOrCreateDatabase(databaseName, mode, factory)

            override fun openOrCreateDatabase(
                name: String,
                mode: Int,
                factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?
            ): SQLiteDatabase = context.openOrCreateDatabase(databaseName, mode, factory, errorHandler)
        }
        database = Database(databaseContext)
        val filterRepository = FilterRepository(database)
        val lensRepository = LensRepository(database)
        val cameraRepository = CameraRepository(database, lensRepository)
        val labelRepository = LabelRepository(database)
        val filmStockRepository = FilmStockRepository(database)
        rollRepository = RollRepository(database, cameraRepository, labelRepository, filmStockRepository)
        frameRepository = FrameRepository(database, filterRepository, lensRepository)
        val dir = ComplementaryPicturesDirectoryProvider(context).directory
        assertNotNull("External pictures directory should be available", dir)
        picturesDir = dir!!
        if (!picturesDir.exists()) {
            assertTrue("Failed to create pictures directory", picturesDir.mkdirs())
        }
        tempDir = File(context.cacheDir, "worker_test_${UUID.randomUUID()}").apply {
            assertTrue("Failed to create temp directory", mkdirs())
        }
        preExistingExternalCacheFiles = context.externalCacheDir
            ?.listFiles()
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) {
            database.close()
            context.deleteDatabase(databaseName)
        }
        createdPictureFiles.forEach { file ->
            if (file.exists()) {
                file.delete()
            }
        }
        createdPictureFiles.clear()
        if (::tempDir.isInitialized) {
            tempDir.deleteRecursively()
        }
        if (::context.isInitialized) {
            context.externalCacheDir?.listFiles()?.forEach { file ->
                if (file.name !in preExistingExternalCacheFiles &&
                    (file.name.startsWith("complementary_pictures") || file.name.startsWith("pictures")) &&
                    file.name.endsWith(".zip")
                ) {
                    file.delete()
                }
            }
        }
    }

    private fun exportWorker(target: File, workerContext: Context = context): ComplementaryPicturesExportWorker =
        TestListenableWorkerBuilder<ComplementaryPicturesExportWorker>(workerContext)
            .setWorkerFactory(object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters
                ): ComplementaryPicturesExportWorker = ComplementaryPicturesExportWorker(
                    appContext,
                    workerParameters
                ) { frameRepository.complementaryPictureFilenames }
            })
            .setInputData(workDataOf(ComplementaryPicturesExportWorker.TARGET_URI to target.toUri().toString()))
            .setRunAttemptCount(0)
            .build()

    @Test
    fun exportWorker_exportsMatchingFilesToTargetZip() = runBlocking {
        val bytes1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4)
        val bytes2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 5, 6, 7, 8)
        val pic1 = createPictureFile("test_export_1_${UUID.randomUUID()}.jpg", bytes1)
        val pic2 = createPictureFile("test_export_2_${UUID.randomUUID()}.jpg", bytes2)
        val unrequested = createPictureFile("test_export_skip_${UUID.randomUUID()}.jpg", byteArrayOf(9, 9))

        val roll = rollRepository.addRoll(Roll(name = "Export test ${UUID.randomUUID()}", date = LocalDateTime.now()))
        frameRepository.addFrame(Frame(rollId = roll.id, count = 1, date = LocalDateTime.now(), pictureFilename = pic1.name))
        frameRepository.addFrame(Frame(rollId = roll.id, count = 2, date = LocalDateTime.now(), pictureFilename = pic2.name))

        val targetZip = File(tempDir, "export_target.zip")
        val worker = exportWorker(targetZip)

        val result = worker.doWork()

        assertEquals(
            Result.success(PicturesExportOutcome(PicturesExportStatus.COMPLETE, written = 2).toData()),
            result
        )
        assertTrue("Target zip should exist", targetZip.exists())
        ZipFile(targetZip).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertEquals(setOf(pic1.name, pic2.name), names)
            assertFalse(names.contains(unrequested.name))
            assertArrayEquals(bytes1, zip.getInputStream(zip.getEntry(pic1.name)).readBytes())
            assertArrayEquals(bytes2, zip.getInputStream(zip.getEntry(pic2.name)).readBytes())
        }
    }

    @Test
    fun exportWorker_exportsExistingFilesWhenDatabaseHasManyDanglingLinks() = runBlocking {
        val bytes1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 11, 12, 13)
        val bytes2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 21, 22, 23)
        val pic1 = createPictureFile("test_export_dangling_1_${UUID.randomUUID()}.jpg", bytes1)
        val pic2 = createPictureFile("test_export_dangling_2_${UUID.randomUUID()}.jpg", bytes2)
        val unrequested = createPictureFile("test_export_dangling_skip_${UUID.randomUUID()}.jpg", byteArrayOf(9, 9))

        val roll = rollRepository.addRoll(Roll(name = "Dangling links test ${UUID.randomUUID()}", date = LocalDateTime.now()))
        frameRepository.addFrame(Frame(rollId = roll.id, count = 1, date = LocalDateTime.now(), pictureFilename = pic1.name))
        frameRepository.addFrame(Frame(rollId = roll.id, count = 2, date = LocalDateTime.now(), pictureFilename = pic2.name))
        repeat(498) { index ->
            frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = index + 3,
                    date = LocalDateTime.now(),
                    pictureFilename = "dangling_${UUID.randomUUID()}.jpg"
                )
            )
        }

        val targetZip = File(tempDir, "export_dangling_target.zip")
        val worker = exportWorker(targetZip)

        val result = worker.doWork()

        assertEquals(
            Result.success(
                PicturesExportOutcome(PicturesExportStatus.INCOMPLETE, written = 2, missing = 498).toData()
            ),
            result
        )
        assertTrue("Target zip should exist", targetZip.exists())
        ZipFile(targetZip).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toSet()
            assertEquals(setOf(pic1.name, pic2.name), names)
            assertFalse(names.contains(unrequested.name))
            assertArrayEquals(bytes1, zip.getInputStream(zip.getEntry(pic1.name)).readBytes())
            assertArrayEquals(bytes2, zip.getInputStream(zip.getEntry(pic2.name)).readBytes())
        }
    }

    @Test
    fun exportWorker_noReferences_reportsNothingToExport() = runBlocking {
        val targetZip = File(tempDir, "no_references.zip")
        val worker = exportWorker(targetZip)

        assertEquals(
            Result.success(PicturesExportOutcome(PicturesExportStatus.NOTHING_TO_EXPORT).toData()),
            worker.doWork()
        )
        assertFalse(targetZip.exists())
    }

    @Test
    fun exportWorker_allReferencedFilesMissing_reportsNoBackup() = runBlocking {
        val roll = rollRepository.addRoll(Roll(name = "No match test ${UUID.randomUUID()}", date = LocalDateTime.now()))
        frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 1,
                date = LocalDateTime.now(),
                pictureFilename = "nonexistent_${UUID.randomUUID()}.jpg"
            )
        )

        val targetZip = File(tempDir, "no_match.zip")
        val worker = exportWorker(targetZip)

        val result = worker.doWork()

        assertEquals(
            Result.failure(PicturesExportOutcome(PicturesExportStatus.ALL_MISSING, missing = 1).toData()),
            result
        )
        assertFalse(targetZip.exists())
    }

    @Test
    fun exportWorker_cannotListPicturesDirectory_reportsFailure() = runBlocking {
        val roll = rollRepository.addRoll(Roll(name = "Pictures directory test", date = LocalDateTime.now()))
        frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = LocalDateTime.now(), pictureFilename = "picture.jpg")
        )
        val notADirectory = File(tempDir, "not_a_directory").apply { writeText("file") }
        val workerContext = object : ContextWrapper(context) {
            override fun getExternalFilesDir(type: String?): File = notADirectory
        }
        val targetZip = File(tempDir, "unreadable_directory.zip")
        val worker = exportWorker(targetZip, workerContext)

        assertEquals(Result.failure(PicturesExportOutcome(PicturesExportStatus.FAILED).toData()), worker.doWork())
        assertFalse(targetZip.exists())
    }

    @Test
    fun exportWorker_cannotOpenDestination_reportsFailureAndRemovesTemporaryZip() = runBlocking {
        val picture = createPictureFile("test_export_failure_${UUID.randomUUID()}.jpg", byteArrayOf(1))
        val roll = rollRepository.addRoll(Roll(name = "Export failure test", date = LocalDateTime.now()))
        frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = LocalDateTime.now(), pictureFilename = picture.name)
        )
        val targetZip = File(tempDir, "missing_parent/backup.zip")
        val cacheDirectory = context.externalCacheDir ?: context.cacheDir
        fun temporaryZipFiles() = cacheDirectory.listFiles().orEmpty().filter {
            it.name.startsWith("complementary_pictures") && it.extension == "zip"
        }.toSet()
        val cacheFiles = temporaryZipFiles()
        val worker = exportWorker(targetZip)

        assertEquals(Result.failure(PicturesExportOutcome(PicturesExportStatus.FAILED).toData()), worker.doWork())
        assertFalse(targetZip.exists())
        assertEquals(cacheFiles, temporaryZipFiles())
    }

    @Test
    fun exportWorker_missingTargetUri_returnsFailure() = runBlocking {
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesExportWorker>(context)
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(PicturesExportOutcome(PicturesExportStatus.FAILED).toData()), result)
    }

    @Test
    fun importWorker_extractsImagesFromZipIntoPicturesDirectory() = runBlocking {
        val name1 = "test_import_1_${UUID.randomUUID()}.jpg"
        val name2 = "test_import_2_${UUID.randomUUID()}.jpg"
        val bytes1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 10, 20, 30)
        val bytes2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 40, 50, 60)

        val importedFile1 = createPictureFile(name1, byteArrayOf(1, 2, 3))
        val importedFile2 = File(picturesDir, name2).also { createdPictureFiles.add(it) }
        val unrelatedFile = createPictureFile("unrelated_${UUID.randomUUID()}.jpg", bytes1)

        val sourceZip = createZip(
            File(tempDir, "import_source.zip"),
            mapOf(name1 to bytes1, name2 to bytes2)
        )
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setInputData(
                workDataOf(ComplementaryPicturesImportWorker.TARGET_URI to sourceZip.toUri().toString())
            )
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.success(), result)
        assertTrue("First imported file should exist", importedFile1.exists())
        assertTrue("Second imported file should exist", importedFile2.exists())
        assertArrayEquals(bytes1, importedFile1.readBytes())
        assertArrayEquals(bytes2, importedFile2.readBytes())
        assertArrayEquals(bytes1, unrelatedFile.readBytes())
    }

    @Test
    fun importWorker_missingTargetUri_returnsFailure() = runBlocking {
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(), result)
    }

    @Test
    fun importWorker_nonExistentUri_returnsFailure() = runBlocking {
        val missingZip = File(tempDir, "does_not_exist.zip")
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setInputData(
                workDataOf(ComplementaryPicturesImportWorker.TARGET_URI to missingZip.toUri().toString())
            )
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(), result)
    }

    @Test
    fun importWorker_corruptZip_returnsFailure() = runBlocking {
        val corruptFile = File(tempDir, "corrupt.zip").apply {
            writeBytes("not a valid zip archive".toByteArray())
        }
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setInputData(
                workDataOf(ComplementaryPicturesImportWorker.TARGET_URI to corruptFile.toUri().toString())
            )
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(), result)
    }

    @Test
    fun importWorker_corruptReplacement_preservesOriginal() = runBlocking {
        val originalBytes = byteArrayOf(1, 2, 3)
        val original = createPictureFile("${UUID.randomUUID()}.jpg", originalBytes)
        val archive = createZip(
            File(tempDir, "corrupt_replacement.zip"),
            mapOf(original.name to byteArrayOf(4, 5, 6)),
            corruptEntry = original.name
        )

        assertEquals(Result.failure(), runImportWorker(archive))
        assertArrayEquals(originalBytes, original.readBytes())
    }

    @Test
    fun importWorker_corruptSecondEntry_preservesBothOriginals() = runBlocking {
        val originalBytes = byteArrayOf(1, 2, 3)
        val first = createPictureFile("${UUID.randomUUID()}.jpg", originalBytes)
        val second = createPictureFile("${UUID.randomUUID()}.jpg", originalBytes)
        val archive = createZip(
            File(tempDir, "corrupt_second.zip"),
            linkedMapOf(first.name to byteArrayOf(4), second.name to byteArrayOf(5)),
            corruptEntry = second.name
        )

        assertEquals(Result.failure(), runImportWorker(archive))
        assertArrayEquals(originalBytes, first.readBytes())
        assertArrayEquals(originalBytes, second.readBytes())
    }

    @Test
    fun import_cancelledDuringExtraction_preservesOriginals() = runBlocking {
        withImportFixture { directory, archive, first, second, _ ->
            val failure = runCatching {
                ComplementaryPicturesImport(directory).run(archive::inputStream, {}) { progress, _ ->
                    if (progress == 1) throw CancellationException("Import cancelled")
                }
            }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertArrayEquals(byteArrayOf(1), first.readBytes())
            assertArrayEquals(byteArrayOf(2), second.readBytes())
        }
    }

    @Test
    fun import_writeFailsAfterPartialExtraction_preservesOriginals() = runBlocking {
        withImportFixture { directory, archive, first, second, _ ->
            val failure = runCatching {
                ComplementaryPicturesImport(directory, openStagedFile = { file ->
                    val stream = file.outputStream()
                    object : OutputStream() {
                        override fun write(value: Int) {
                            stream.write(value)
                            throw IOException("Injected staging write failure")
                        }

                        override fun close() = stream.close()
                    }
                }).run(archive::inputStream, {}) { _, _ -> }
            }.exceptionOrNull()
            assertEquals("Injected staging write failure", failure?.message)
            assertArrayEquals(byteArrayOf(1), first.readBytes())
            assertArrayEquals(byteArrayOf(2), second.readBytes())
        }
    }

    @Test
    fun import_cancelledDuringCommit_rollsBackInstalledPictures() = runBlocking {
        assertRollback(CancellationException("Import cancelled"), simulateRestart = false)
    }

    @Test
    fun import_replacementFailure_rollsBackInstalledPictures() = runBlocking {
        assertRollback(IOException("Injected replacement failure"), simulateRestart = false)
    }

    @Test
    fun import_restartDuringCommit_recoversInstalledPictures() = runBlocking {
        assertRollback(AssertionError("Simulated process exit"), simulateRestart = true)
    }

    private suspend fun assertRollback(failure: Throwable, simulateRestart: Boolean) {
        withImportFixture { directory, archive, first, second, added ->
            val thrown = runCatching {
                ComplementaryPicturesImport(directory, installPicture = { source, target ->
                    if (target == second) throw failure
                    Os.rename(source.path, target.path)
                }).run(archive::inputStream, {}) { _, _ -> }
            }.exceptionOrNull()
            assertEquals(failure, thrown)
            if (simulateRestart) {
                assertArrayEquals(byteArrayOf(4, 7), first.readBytes())
                assertTrue(added.exists())
                ComplementaryPicturesImport(directory).recover()
            }
            assertArrayEquals(byteArrayOf(1), first.readBytes())
            assertArrayEquals(byteArrayOf(2), second.readBytes())
            assertFalse(added.parentFile!!.exists())
            assertTrue(File(directory.parentFile, ".complementary-pictures-import").list().isNullOrEmpty())
        }
    }

    private suspend fun withImportFixture(
        test: suspend (directory: File, archive: File, first: File, second: File, added: File) -> Unit
    ) {
        val directory = File(tempDir, "Pictures").apply { mkdir() }.canonicalFile
        val first = File(directory, "first.jpg").apply { writeBytes(byteArrayOf(1)) }
        val second = File(directory, "second.jpg").apply { writeBytes(byteArrayOf(2)) }
        val added = File(directory, "nested/added.jpg")
        val archive = createZip(
            File(tempDir, "import.zip"),
            linkedMapOf(
                "first.jpg" to byteArrayOf(4, 7),
                "nested/added.jpg" to byteArrayOf(5),
                "second.jpg" to byteArrayOf(6)
            )
        )
        test(directory, archive, first, second, added)
    }

    private suspend fun runImportWorker(archive: File): Result =
        TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setInputData(
                workDataOf(ComplementaryPicturesImportWorker.TARGET_URI to archive.toUri().toString())
            )
            .setRunAttemptCount(0)
            .build()
            .doWork()

    @Test
    fun importWorker_emptyZip_returnsFailure() = runBlocking {
        val emptyZip = File(tempDir, "empty.zip").apply {
            // An empty ZIP contains only the 22-byte end of central directory record.
            // Android 5.0's ZipOutputStream refuses to write archives with no entries.
            writeBytes(byteArrayOf(0x50, 0x4b, 0x05, 0x06).copyOf(22))
        }
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setInputData(
                workDataOf(ComplementaryPicturesImportWorker.TARGET_URI to emptyZip.toUri().toString())
            )
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(), result)
    }

    @Test
    fun importWorker_pathTraversalEntry_returnsFailureAndDoesNotWriteOutside() = runBlocking {
        val escapedName = "escaped_${UUID.randomUUID()}.jpg"
        val escapedFile = File(picturesDir.parentFile, escapedName).also {
            createdPictureFiles.add(it)
        }
        val maliciousZip = createZip(
            File(tempDir, "traversal.zip"),
            mapOf("../$escapedName" to byteArrayOf(1, 2, 3))
        )
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesImportWorker>(context)
            .setInputData(
                workDataOf(ComplementaryPicturesImportWorker.TARGET_URI to maliciousZip.toUri().toString())
            )
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(), result)
        assertFalse("Path traversal entry must not be written outside picturesDir", escapedFile.exists())
    }

    private fun createPictureFile(name: String, content: ByteArray): File {
        return File(picturesDir, name).apply {
            writeBytes(content)
            createdPictureFiles.add(this)
        }
    }

    private fun createZip(
        target: File,
        entries: Map<String, ByteArray>,
        corruptEntry: String? = null
    ): File {
        var corruptOffset: Long? = null
        FileOutputStream(target).use { output ->
            ZipOutputStream(output).use { zos ->
                entries.forEach { (name, content) ->
                    val entry = ZipEntry(name)
                    if (name == corruptEntry) {
                        entry.method = ZipEntry.STORED
                        entry.size = content.size.toLong()
                        entry.crc = CRC32().apply { update(content) }.value
                    }
                    zos.putNextEntry(entry)
                    if (name == corruptEntry) corruptOffset = output.channel.position()
                    zos.write(content)
                    zos.closeEntry()
                }
            }
        }
        // Keep the ZIP structure and its recorded CRC intact.
        corruptOffset?.let { offset ->
            RandomAccessFile(target, "rw").use { file ->
                file.seek(offset)
                val value = file.readUnsignedByte()
                file.seek(offset)
                file.write(value xor 1)
            }
        }
        return target
    }
}
