/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.di.export

import androidx.preference.PreferenceManager
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.repositories.CameraRepository
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.FilmStockRepository
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.data.repositories.LabelRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import com.tommihirvonen.exifnotes.data.repositories.RollRepository
import com.tommihirvonen.exifnotes.screens.settings.SettingsViewModel
import java.time.LocalDateTime
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExportBuildersTest {
    private val context = RuntimeEnvironment.getApplication()
    private lateinit var preferences: android.content.SharedPreferences
    private lateinit var database: Database

    @Before
    fun setUp() {
        context.databaseList().forEach(context::deleteDatabase)
        preferences = PreferenceManager.getDefaultSharedPreferences(context)
        preferences.edit().clear().putString(SettingsViewModel.KEY_FILE_ENDING, ".jpg").commit()
        database = Database(context)
    }

    @After
    fun tearDown() {
        database.close()
        context.databaseList().forEach(context::deleteDatabase)
    }

    @Test
    fun csv_containsStableHeaderAndEscapesFrameText() {
        val roll = Roll(name = "Winter roll", date = date, format = Format.MM35)
        val frame = Frame(
            rollId = 1,
            count = 3,
            date = date,
            note = "snow, \"bright\"",
            formattedAddress = "North, Helsinki",
            timeZoneId = "Europe/Helsinki",
            utcOffsetSeconds = 7200,
            lightSource = LightSource.Daylight
        )

        val csv = CsvBuilder(context).create(roll, listOf(frame))

        assertTrue(csv.contains("Frame Count,Date,Lens,Lens serial number,Shutter,Aperture,Focal length"))
        assertTrue(csv.contains("Time zone,UTC offset\n"))
        assertTrue(csv.contains("3,2024-06-07 08:09,,,,,,,\"snow, \"\"bright\"\"\""))
        assertTrue(csv.contains("\"North, Helsinki\""))
        assertTrue(csv.contains("Europe/Helsinki,+02:00"))
    }

    @Test
    fun json_includesRequestedFramesAndExportPreferences() {
        preferences.edit()
            .putString(SettingsViewModel.KEY_ARTIST_NAME, "A. Photographer")
            .putString(SettingsViewModel.KEY_COPYRIGHT_INFO, "Copyright 2024")
            .commit()
        val roll = Roll(name = "Test", date = date)
        val json = JsonBuilder(context).create(roll, listOf(Frame(rollId = roll.id, count = 5, date = date)))
        val result = kotlinx.serialization.json.Json.parseToJsonElement(json).jsonObject

        assertEquals("A. Photographer", result.getValue("artist").jsonPrimitive.content)
        assertEquals("Copyright 2024", result.getValue("copyright").jsonPrimitive.content)
        assertEquals(5, result.getValue("frames").jsonArray.single().jsonObject.getValue("count").jsonPrimitive.content.toInt())
    }

    @Test
    fun partialLensNames_omitBlankTagsAndKeepSerialNumbers() {
        val lens = Lens(make = "", model = "Tessar", serialNumber = "12345")
        val roll = Roll(camera = Camera(make = "Zeiss Ikon", model = "Ikonta", lens = lens), date = date)
        val frame = Frame(rollId = roll.id, lens = lens, date = date)
        val builder = ExifToolCommandsBuilder(context)
        val commands = builder.create(roll, listOf(frame), LineSeparatorOs.UNIX)

        assertFalse(commands.contains("-LensMake="))
        assertTrue(commands.contains("-LensModel=\"Tessar\" -Lens=\"Tessar\" -LensSerialNumber=\"12345\""))
        assertTrue(CsvBuilder(context).create(roll, listOf(frame)).contains(",Tessar,12345,"))

        val makeOnly = frame.copy(lens = Lens(make = "Zeiss", model = ""))
        val makeCommands = builder.create(roll, listOf(makeOnly), LineSeparatorOs.UNIX)
        assertFalse(makeCommands.contains("-LensModel="))
        assertTrue(makeCommands.contains("-LensMake=\"Zeiss\" -Lens=\"Zeiss\""))
    }

    @Test
    fun exifToolCommands_normalizeNotesAndFractionalExposureCompensation() {
        preferences.edit()
            .putString(SettingsViewModel.KEY_EXIFTOOL_PATH, "/tools/")
            .putString(SettingsViewModel.KEY_PATH_TO_PICTURES, "/Pictures/My Roll")
            .putString(SettingsViewModel.KEY_FILE_ENDING, "jpg")
            .putBoolean(SettingsViewModel.KEY_IGNORE_WARNINGS, true)
            .putString(SettingsViewModel.KEY_ARTIST_NAME, "Photographer")
            .commit()
        val lens = Lens(make = "Acme", model = "Prime")
        val camera = Camera(make = "Acme", model = "Body")
        val roll = Roll(name = "Roll", date = date, camera = camera, iso = 400)
        val accessory = Filter(make = "Acme", model = "2x", type = AttachmentType.Teleconverter, factor = 2.0)
        val frame = Frame(
            rollId = roll.id,
            count = 8,
            date = date,
            aperture = "2.8",
            focalLength = 50,
            exposureComp = "-1 1/3",
            note = "Cafe\u0301 \"window\"\nsecond line",
            lens = lens,
            filters = listOf(accessory),
            timeZoneId = "Europe/Helsinki",
            utcOffsetSeconds = 7200,
            flashUsed = true
        )

        val commands = ExifToolCommandsBuilder(context).create(roll, listOf(frame), LineSeparatorOs.WINDOWS)

        assertTrue(commands.startsWith("/tools/exiftool -m -Make=\"Acme\" -Model=\"Body\""))
        assertTrue(commands.contains("-LensModel=\"Prime + Acme 2x\""))
        assertTrue(commands.contains("-Lens=\"Acme Prime + Acme 2x\""))
        assertTrue(commands.contains("-ExposureCompensation=\"-1.3333333333333333\""))
        assertTrue(commands.contains("-UserComment=\"Café 'window' second line\""))
        assertTrue(commands.contains("-OffsetTime=\"+02:00\""))
        assertTrue(commands.contains("-FocalLength=\"100.0\""))
        assertTrue(commands.contains("/Pictures/My Roll*_8.jpg\""))
        assertTrue(commands.endsWith("\r\n\r\n"))
    }

    @Test
    fun rollExportBuilder_keepsOptionOrderAndSanitizesFileNames() {
        val lensRepository = LensRepository(database)
        val filterRepository = FilterRepository(database)
        val frameRepository = FrameRepository(database, filterRepository, lensRepository)
        val filmStockRepository = FilmStockRepository(database)
        val labelRepository = LabelRepository(database)
        val cameraRepository = CameraRepository(database, lensRepository)
        val rollRepository = RollRepository(database, cameraRepository, labelRepository, filmStockRepository)
        val roll = rollRepository.addRoll(Roll(name = "Bad/Name", date = date))
        frameRepository.addFrame(Frame(rollId = roll.id, count = 2, date = date))
        val builder = RollExportBuilder(
            frameRepository,
            CsvBuilder(context),
            ExifToolCommandsBuilder(context),
            JsonBuilder(context)
        )

        val exports = builder.create(
            roll,
            listOf(RollExportOptionData.JSON, RollExportOptionData.CSV, RollExportOptionData.ExifTool(LineSeparatorOs.UNIX))
        )

        assertEquals(listOf("Bad_Name.json", "Bad_Name_csv.txt", "Bad_Name_ExifToolCmds.txt"), exports.map(RollExport::fileName))
        assertEquals(listOf(RollExportOptionData.JSON, RollExportOptionData.CSV), exports.take(2).map(RollExport::option))
        assertTrue(exports.first().content.contains("\"count\": 2"))
        assertTrue(exports[1].content.contains("Frame Count,Date"))
        assertTrue(exports.last().content.contains("*_2.jpg"))
        assertFalse(exports.any { it.content.isEmpty() })
    }

    private companion object {
        val date: LocalDateTime = LocalDateTime.of(2024, 6, 7, 8, 9)
    }
}
