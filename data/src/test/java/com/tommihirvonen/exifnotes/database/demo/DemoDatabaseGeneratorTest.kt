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

package com.tommihirvonen.exifnotes.database.demo

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.RollFilterMode
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.DatabaseImportResult
import com.tommihirvonen.exifnotes.data.integrity.ExifNotesIntegrityCheck
import com.tommihirvonen.exifnotes.database.fixtures.DatabaseTestFixture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * Verifies the demo dataset builds cleanly through the production schema and repositories,
 * passes [ExifNotesIntegrityCheck], and optionally exports the SQLite file when
 * `-Dexifnotes.demo.output=<path>` is provided (used by `:data:generateDemoDatabase`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DemoDatabaseGeneratorTest {
    private lateinit var context: Context
    private var fixture: DatabaseTestFixture? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("filmnotes.db")
        context.deleteDatabase("filmnotes.db_backup")
    }

    @After
    fun tearDown() {
        fixture?.close()
        context.deleteDatabase("filmnotes.db")
        context.deleteDatabase("filmnotes.db_backup")
    }

    @Test
    fun generateAndValidateDemoDatabase() {
        val dbFixture = DatabaseTestFixture(context).also { fixture = it }
        DemoDatabaseSeed.seed(dbFixture)

        // Integrity check
        assertTrue(
            "Generated demo database must pass ExifNotesIntegrityCheck",
            ExifNotesIntegrityCheck(dbFixture.database.readableDatabase).runCheck()
        )

        // Gear counts & coverage
        val cameras = dbFixture.cameraRepository.cameras
        assertEquals(4, cameras.size)
        assertTrue(cameras.any { it.isFixedLens })
        assertTrue(cameras.any { it.isNotFixedLens })

        // LensRepository.lenses returns interchangeable lenses only; fixed lenses live on Camera.lens.
        val lenses = dbFixture.lensRepository.lenses
        assertEquals(8, lenses.size)
        assertTrue(cameras.first { it.model == "XA" }.lens != null)
        assertTrue(lenses.any { it.minFocalLength != it.maxFocalLength })
        assertTrue(lenses.any { it.customApertureValues.isNotEmpty() })

        val filters = dbFixture.filterRepository.filters
        assertEquals(8, filters.size)
        assertEquals(AttachmentType.entries.toSet(), filters.map { it.type }.toSet())

        // Film stocks include custom stock
        val filmStocks = dbFixture.filmStockRepository.filmStocks
        assertTrue(filmStocks.any { !it.isPreAdded })
        assertTrue(filmStocks.any { it.isPreAdded })

        // Labels & rolls
        assertEquals(8, dbFixture.labelRepository.labels.size)
        val rolls = dbFixture.rollRepository.getRolls(RollFilterMode.All)
        assertEquals(7, rolls.size)
        assertEquals(3, dbFixture.rollRepository.rollCounts.active)
        assertEquals(4, dbFixture.rollRepository.rollCounts.archived)
        assertEquals(3, dbFixture.rollRepository.rollCounts.favorites)

        val expectedFrameCounts = mapOf(
            "Helsinki Street Walk" to 37,
            "Stockholm Weekend" to 36,
            "Repovesi National Park" to 36,
            "Berlin Long Weekend – Day" to 37,
            "Berlin Long Weekend – Night" to 36,
            "Helsinki Autumn (In Progress)" to 12,
            "Suomenlinna Afternoon" to 12
        )
        val allFrames = rolls.flatMap { roll ->
            val frames = dbFixture.frameRepository.getFrames(roll)
            assertEquals("Frame count for ${roll.name}", expectedFrameCounts[roll.name], frames.size)
            frames
        }

        // Feature coverage across frames
        assertEquals(LightSource.entries.toSet(), allFrames.map { it.lightSource }.toSet())
        assertTrue(allFrames.any { it.location != null })
        assertTrue(allFrames.any { !it.formattedAddress.isNullOrBlank() })
        assertTrue(allFrames.any { it.formattedAddress == null })
        assertTrue(allFrames.any { !it.timeZoneId.isNullOrBlank() && it.utcOffsetSeconds != null })
        assertTrue(allFrames.any { it.noOfExposures > 1 })
        assertTrue(allFrames.any { it.flashUsed })
        assertTrue(allFrames.any { it.filters.any { f -> f.type == AttachmentType.Teleconverter } })
        assertTrue(allFrames.any { it.filters.any { f -> f.type == AttachmentType.FocalReducer } })
        assertTrue(allFrames.any { it.filters.any { f -> f.type == AttachmentType.ExtensionTube } })
        assertTrue(allFrames.any { it.filters.any { f -> f.type == AttachmentType.Accessory } })

        // Complementary pictures referenced by frames exist in repo demo/pictures/
        val expectedPictures = setOf(
            "demo-helsinki-autumn-01.jpg",
            "demo-helsinki-autumn-02.jpg",
            "demo-helsinki-autumn-03.jpg",
            "demo-helsinki-autumn-04.jpg"
        )
        assertEquals(expectedPictures, allFrames.mapNotNull { it.pictureFilename }.toSet())
        assertEquals(expectedPictures, dbFixture.frameRepository.complementaryPictureFilenames.toSet())
        val picturesDir = File("../demo/pictures")
        expectedPictures.forEach { filename ->
            val file = File(picturesDir, filename)
            assertTrue("Expected demo picture at ${file.path}", file.exists() && file.length() > 0L)
            assertEquals("Demo picture must be a JPEG", "jpg", file.extension.lowercase())
        }

        // Close cleanly and verify round-trip import via Database.importDatabase
        val sourceDbFile = dbFixture.database.getDatabaseFile()
        dbFixture.close()
        fixture = null

        val outputPath = System.getProperty("exifnotes.demo.output")
        val exportedFile = if (!outputPath.isNullOrBlank()) {
            File(outputPath).also { target ->
                target.parentFile?.mkdirs()
                sourceDbFile.copyTo(target, overwrite = true)
                // Remove SQLite sidecar files if any were left alongside the source
                listOf("-wal", "-shm", "-journal").forEach { suffix ->
                    File(target.absolutePath + suffix).delete()
                }
                assertTrue("Exported database must exist", target.exists())
                assertTrue("Exported database must be non-empty", target.length() > 0L)
            }
        } else {
            val temp = File(context.cacheDir, "demo-import-check.db")
            sourceDbFile.copyTo(temp, overwrite = true)
            temp
        }

        // Verify the exported file imports cleanly into a fresh active database
        context.deleteDatabase("filmnotes.db")
        val importTarget = Database(context)
        try {
            importTarget.writableDatabase
            assertEquals(
                "Exported demo database must pass Database.importDatabase",
                DatabaseImportResult.SUCCESS,
                importTarget.importDatabase(exportedFile.absolutePath)
            )
            assertFalse(
                "Backup file should not be needed after verifying valid import",
                !File(context.getDatabasePath("filmnotes.db").absolutePath).exists()
            )
        } finally {
            importTarget.close()
            if (outputPath.isNullOrBlank()) {
                exportedFile.delete()
            }
        }
    }
}
