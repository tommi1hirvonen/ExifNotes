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

package com.tommihirvonen.exifnotes.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import com.tommihirvonen.exifnotes.di.export.CsvBuilder
import com.tommihirvonen.exifnotes.di.export.ExifToolCommandsBuilder
import com.tommihirvonen.exifnotes.di.export.JsonBuilder
import com.tommihirvonen.exifnotes.di.export.RollExportBuilder
import com.tommihirvonen.exifnotes.di.export.RollExportOptionData
import com.tommihirvonen.exifnotes.di.export.RollShareIntentBuilder
import com.tommihirvonen.exifnotes.di.export.RollZipWriter
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesDirectoryProvider
import com.tommihirvonen.exifnotes.screens.settings.ContentResolverSettingsDocumentGateway
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DocumentAndShareUriTest {

    private lateinit var context: Context
    private lateinit var gateway: ContentResolverSettingsDocumentGateway
    private lateinit var tempCacheDir: File
    private lateinit var externalFilesDir: File
    private lateinit var database: Database
    private val createdExternalFiles = mutableListOf<File>()
    private val createdCachedCopies = mutableListOf<File>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        gateway = ContentResolverSettingsDocumentGateway(context)
        tempCacheDir = File(context.cacheDir, "doc_gateway_test_${UUID.randomUUID()}").apply {
            assertTrue("Failed to create temp cache directory", mkdirs())
        }
        val extDir = context.getExternalFilesDir(null)
        assertNotNull("External files directory should be available", extDir)
        externalFilesDir = extDir!!
        database = Database(context)
    }

    @After
    fun tearDown() {
        database.close()
        createdExternalFiles.forEach { file ->
            if (file.exists()) file.delete()
        }
        createdExternalFiles.clear()
        createdCachedCopies.forEach { file ->
            if (file.exists()) file.delete()
        }
        createdCachedCopies.clear()
        tempCacheDir.deleteRecursively()
    }

    @Test
    fun gateway_openOutputAndCacheCopy_roundTripsFileUri() {
        val targetFile = File(tempCacheDir, "roundtrip.db")
        val targetUri = targetFile.toUri()
        val payload = "sqlite-test-payload-${UUID.randomUUID()}".toByteArray()

        gateway.openOutput(targetUri).use { output ->
            assertNotNull("openOutput should return a non-null OutputStream", output)
            output!!.write(payload)
        }

        val cachedFile = gateway.cacheCopy(targetUri).also { createdCachedCopies.add(it) }
        assertTrue("Cached copy should exist", cachedFile.exists())
        assertEquals(context.externalCacheDir?.canonicalPath, cachedFile.parentFile?.canonicalPath)
        assertArrayEquals(payload, cachedFile.readBytes())
        assertNull("displayName should be null for file:// URIs", gateway.displayName(targetUri))
    }

    @Test
    fun gateway_fileProviderUri_roundTripsAndReturnsDisplayName() {
        val filename = "gateway_provider_${UUID.randomUUID()}.db"
        val file = File(externalFilesDir, filename).apply {
            createNewFile()
            createdExternalFiles.add(this)
        }
        val authority = "${context.packageName}.provider"
        val contentUri = FileProvider.getUriForFile(context, authority, file)
        val payload = byteArrayOf(10, 20, 30, 40, 50)

        assertEquals(filename, gateway.displayName(contentUri))

        gateway.openOutput(contentUri).use { output ->
            assertNotNull("openOutput should return a non-null OutputStream for FileProvider URI", output)
            output!!.write(payload)
        }

        val cachedFile = gateway.cacheCopy(contentUri).also { createdCachedCopies.add(it) }
        assertTrue("Cached copy should exist", cachedFile.exists())
        assertArrayEquals(payload, cachedFile.readBytes())
    }

    @Test
    fun gateway_cacheCopy_throwsIOExceptionForNonexistentUri() {
        val missingUri = File(tempCacheDir, "does_not_exist_${UUID.randomUUID()}.db").toUri()

        try {
            val file = gateway.cacheCopy(missingUri)
            createdCachedCopies.add(file)
            fail("Expected IOException for nonexistent URI")
        } catch (_: IOException) {
            // Expected
        }
    }

    @Test
    fun rollShareIntentBuilder_returnsNullWhenOptionsEmpty() {
        val builder = createRollShareIntentBuilder()
        val roll = Roll(id = -1L, name = "EmptyExport_${UUID.randomUUID()}", date = LocalDateTime.of(2024, 6, 7, 8, 9))

        assertNull(builder.create(roll, emptyList()))
    }

    @Test
    fun rollShareIntentBuilder_singleExport_createsReadableContentUri() {
        val rollName = "ShareSingle_${UUID.randomUUID()}"
        val roll = Roll(id = -1L, name = rollName, date = LocalDateTime.of(2024, 6, 7, 8, 9))
        val expectedFile = File(externalFilesDir, "${rollName}_csv.txt").also {
            createdExternalFiles.add(it)
        }

        val intent = createRollShareIntentBuilder().create(roll, listOf(RollExportOptionData.CSV))

        assertNotNull("Expected non-null share Intent", intent)
        assertEquals(Intent.ACTION_SEND, intent!!.action)
        assertEquals("text/plain", intent.type)
        assertTrue("Exported CSV file should exist", expectedFile.exists())

        val uri = getSingleStreamUri(intent)
        assertNotNull("Expected EXTRA_STREAM URI", uri)
        assertEquals("content", uri!!.scheme)
        assertEquals("${context.packageName}.provider", uri.authority)

        assertTrue(
            "Expected FLAG_GRANT_READ_URI_PERMISSION to be set",
            (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        )
        assertNotNull("Expected ClipData to be set", intent.clipData)
        assertEquals(1, intent.clipData!!.itemCount)
        assertEquals(uri, intent.clipData!!.getItemAt(0).uri)

        val content = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
        assertNotNull("ContentResolver should open the FileProvider URI", content)
        assertTrue("Exported content should be non-empty", content!!.isNotBlank())
        assertTrue("Exported CSV should contain roll name", content.contains(rollName))
    }

    @Test
    fun rollShareIntentBuilder_multipleExports_createsReadableContentUris() {
        val rollName = "ShareMulti_${UUID.randomUUID()}"
        val roll = Roll(id = -1L, name = rollName, date = LocalDateTime.of(2024, 6, 7, 8, 9))
        createdExternalFiles.add(File(externalFilesDir, "${rollName}_csv.txt"))
        createdExternalFiles.add(File(externalFilesDir, "${rollName}.json"))

        val intent = createRollShareIntentBuilder().create(
            roll,
            listOf(RollExportOptionData.CSV, RollExportOptionData.JSON)
        )

        assertNotNull("Expected non-null share Intent", intent)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, intent!!.action)
        assertEquals("text/plain", intent.type)

        val uris = getMultipleStreamUris(intent)
        assertEquals(2, uris.size)
        assertTrue(
            "Expected FLAG_GRANT_READ_URI_PERMISSION to be set",
            (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        )
        assertNotNull("Expected ClipData to be set", intent.clipData)
        assertEquals(uris.size, intent.clipData!!.itemCount)
        uris.forEachIndexed { index, uri ->
            assertEquals(uri, intent.clipData!!.getItemAt(index).uri)
        }
        uris.forEach { uri ->
            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.provider", uri.authority)
            val content = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            assertNotNull("ContentResolver should open $uri", content)
            assertTrue("Exported content should be non-empty for $uri", content!!.isNotBlank())
        }
    }

    private fun createRollShareIntentBuilder(): RollShareIntentBuilder {
        val frameRepository = FrameRepository(
            database = database,
            filters = FilterRepository(database),
            lenses = LensRepository(database)
        )
        val exportBuilder = RollExportBuilder(
            frameRepository = frameRepository,
            csvBuilder = CsvBuilder(context),
            exifToolCommandsBuilder = ExifToolCommandsBuilder(context),
            jsonBuilder = JsonBuilder(context)
        )
        return RollShareIntentBuilder(
            context,
            exportBuilder,
            frameRepository,
            RollZipWriter(),
            ComplementaryPicturesDirectoryProvider(context)
        )
    }

    @Suppress("DEPRECATION")
    private fun getSingleStreamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Suppress("DEPRECATION")
    private fun getMultipleStreamUris(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
}
