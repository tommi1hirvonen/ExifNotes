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
import android.database.sqlite.SQLiteDatabase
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
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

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
        assertEquals(5, cameras.size)
        assertTrue(cameras.any { it.isFixedLens })
        assertTrue(cameras.any { it.isNotFixedLens })
        cameras.forEach { camera ->
            val speeds = camera.shutterSpeedValues(context).dropLast(2) // Bulb and NoValue
            assertEquals("${camera.name} shortest shutter time", camera.minShutter, speeds.firstOrNull())
            assertEquals("${camera.name} longest shutter time", camera.maxShutter, speeds.lastOrNull())
            assertTrue("${camera.name} must have a shutter range", speeds.size > 1)
        }

        // LensRepository.lenses returns interchangeable lenses only; fixed lenses live on Camera.lens.
        val lenses = dbFixture.lensRepository.lenses
        assertEquals(8, lenses.size)
        assertTrue(cameras.first { it.model == "XA" }.lens != null)
        val olympus35Rc = cameras.single { it.make == "Olympus" && it.model == "35 RC" }
        val fixedLens = requireNotNull(olympus35Rc.lens)
        assertEquals(43.5, fixedLens.threadSize)
        assertTrue(lenses.any { it.minFocalLength != it.maxFocalLength })
        assertTrue(lenses.any { it.customApertureValues.isNotEmpty() })
        assertEquals(setOf(52.0, 62.0), lenses.mapNotNull { it.threadSize }.toSet())

        val filters = dbFixture.filterRepository.filters
        assertEquals(11, filters.size)
        assertEquals(AttachmentType.entries.toSet(), filters.map { it.type }.toSet())
        val skylight = filters.single { it.make == "Olympus" && it.model == "Skylight 1A" }
        assertTrue(skylight.matchesThreadSize(fixedLens))
        assertTrue(skylight.id in fixedLens.filterIds)
        val allLenses = lenses + cameras.mapNotNull { it.lens }
        allLenses.forEach { lens ->
            val apertures = lens.apertureValues(context).filter { it.toDoubleOrNull() != null }
            assertEquals("${lens.name} widest aperture", lens.maxAperture, apertures.firstOrNull())
            assertEquals("${lens.name} smallest aperture", lens.minAperture, apertures.lastOrNull())
            assertTrue("${lens.name} must have an aperture range", apertures.size > 1)
        }
        val threadedFilters = filters.filter { it.threadSize != null }
        threadedFilters.forEach { filter ->
            val linkedLenses = allLenses.filter { filter.id in it.filterIds }
            assertTrue("${filter.name} must have compatible links", linkedLenses.isNotEmpty())
            assertTrue("${filter.name} must match all linked lenses", linkedLenses.all(filter::matchesThreadSize))
        }
        assertTrue(threadedFilters.any { filter ->
            lenses.any { filter.id !in it.filterIds && filter.matchesThreadSize(it) }
        })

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
        assertTrue(allFrames.any { it.lens?.id == fixedLens.id && it.filters.any { f -> f.id == skylight.id } })
        allFrames.forEach { frame ->
            frame.filters.filter { it.threadSize != null }.forEach { filter ->
                assertTrue(
                    "Frame ${frame.count} on roll ${frame.rollId} must use a linked, matching ${filter.name}",
                    frame.lens?.let { filter.id in it.filterIds && filter.matchesThreadSize(it) } == true
                )
            }
        }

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
            System.getProperty("exifnotes.demo.orphanFrameOutput")?.let { output ->
                exportOrphanFrameBackup(exportedFile, File(output), importTarget)
            }
        } finally {
            importTarget.close()
            if (outputPath.isNullOrBlank()) {
                exportedFile.delete()
            }
        }
    }

    private fun exportOrphanFrameBackup(clean: File, output: File, importTarget: Database) {
        val staged = File.createTempFile("demo-orphan-frame-", ".db", output.absoluteFile.parentFile)
        try {
            clean.copyTo(staged, overwrite = true)
            SQLiteDatabase.openDatabase(staged.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.setForeignKeyConstraintsEnabled(false)
                db.compileStatement(
                    """
                    UPDATE frames SET roll_id = -1
                    WHERE frame_id = (
                        SELECT MAX(frames.frame_id)
                        FROM frames JOIN rolls USING (roll_id)
                        WHERE rolls.rollname = 'Helsinki Street Walk'
                    )
                    """.trimIndent()
                ).use { statement ->
                    assertEquals(1, statement.executeUpdateDelete())
                }
                db.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("frames", cursor.getString(0))
                    assertEquals("rolls", cursor.getString(2))
                    assertFalse(cursor.moveToNext())
                }
            }
            val prepared = importTarget.prepareImport(staged.absolutePath) as Database.PreparedImport
            prepared.use { assertTrue(it.hasForeignKeyViolations) }
            Files.move(staged.toPath(), output.toPath(), REPLACE_EXISTING)
        } finally {
            SQLiteDatabase.deleteDatabase(staged)
        }
    }
}
