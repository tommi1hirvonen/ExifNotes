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
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker.Result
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
import java.time.LocalDateTime
import java.util.UUID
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
    private val createdRolls = mutableListOf<Roll>()
    private var preExistingExternalCacheFiles: Set<String> = emptySet()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Database(context)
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
        if (::rollRepository.isInitialized) {
            createdRolls.forEach { roll ->
                rollRepository.deleteRoll(roll)
            }
            createdRolls.clear()
        }
        if (::database.isInitialized) {
            database.close()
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

    @Test
    fun exportWorker_exportsMatchingFilesToTargetZip() = runBlocking {
        val bytes1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4)
        val bytes2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 5, 6, 7, 8)
        val pic1 = createPictureFile("test_export_1_${UUID.randomUUID()}.jpg", bytes1)
        val pic2 = createPictureFile("test_export_2_${UUID.randomUUID()}.jpg", bytes2)
        val unrequested = createPictureFile("test_export_skip_${UUID.randomUUID()}.jpg", byteArrayOf(9, 9))

        val roll = rollRepository.addRoll(Roll(name = "Export test ${UUID.randomUUID()}", date = LocalDateTime.now()))
        createdRolls.add(roll)
        frameRepository.addFrame(Frame(rollId = roll.id, count = 1, date = LocalDateTime.now(), pictureFilename = pic1.name))
        frameRepository.addFrame(Frame(rollId = roll.id, count = 2, date = LocalDateTime.now(), pictureFilename = pic2.name))

        val targetZip = File(tempDir, "export_target.zip")
        val inputData = workDataOf(
            ComplementaryPicturesExportWorker.TARGET_URI to targetZip.toUri().toString()
        )
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesExportWorker>(context)
            .setInputData(inputData)
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.success(), result)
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
        createdRolls.add(roll)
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
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesExportWorker>(context)
            .setInputData(workDataOf(ComplementaryPicturesExportWorker.TARGET_URI to targetZip.toUri().toString()))
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.success(), result)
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
    fun exportWorker_noMatchingFiles_returnsSuccess() = runBlocking {
        val roll = rollRepository.addRoll(Roll(name = "No match test ${UUID.randomUUID()}", date = LocalDateTime.now()))
        createdRolls.add(roll)
        frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 1,
                date = LocalDateTime.now(),
                pictureFilename = "nonexistent_${UUID.randomUUID()}.jpg"
            )
        )

        val targetZip = File(tempDir, "no_match.zip")
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesExportWorker>(context)
            .setInputData(
                workDataOf(
                    ComplementaryPicturesExportWorker.TARGET_URI to targetZip.toUri().toString()
                )
            )
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.success(), result)
        assertFalse(targetZip.exists())
    }

    @Test
    fun exportWorker_missingTargetUri_returnsFailure() = runBlocking {
        val worker = TestListenableWorkerBuilder<ComplementaryPicturesExportWorker>(context)
            .setRunAttemptCount(0)
            .build()

        val result = worker.doWork()

        assertEquals(Result.failure(), result)
    }

    @Test
    fun importWorker_extractsImagesFromZipIntoPicturesDirectory() = runBlocking {
        val name1 = "test_import_1_${UUID.randomUUID()}.jpg"
        val name2 = "test_import_2_${UUID.randomUUID()}.jpg"
        val bytes1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 10, 20, 30)
        val bytes2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 40, 50, 60)

        val importedFile1 = File(picturesDir, name1).also { createdPictureFiles.add(it) }
        val importedFile2 = File(picturesDir, name2).also { createdPictureFiles.add(it) }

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

    private fun createZip(target: File, entries: Map<String, ByteArray>): File {
        ZipOutputStream(FileOutputStream(target)).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return target
    }
}
