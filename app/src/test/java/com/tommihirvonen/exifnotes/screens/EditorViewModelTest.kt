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

import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.FilmProcess
import com.tommihirvonen.exifnotes.core.entities.FilmType
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.screens.gear.cameras.CameraViewModel
import com.tommihirvonen.exifnotes.screens.gear.filters.FilterViewModel
import com.tommihirvonen.exifnotes.screens.gear.filmstocks.FilmStockViewModel
import com.tommihirvonen.exifnotes.screens.gear.lenses.FixedLensViewModel
import com.tommihirvonen.exifnotes.screens.gear.lenses.InterchangeableLensViewModel
import com.tommihirvonen.exifnotes.screens.labels.LabelViewModel
import com.tommihirvonen.exifnotes.screens.rolledit.RollViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditorViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private lateinit var fixture: AppDatabaseFixture

    @Before
    fun setUp() {
        application.databaseList().forEach(application::deleteDatabase)
        fixture = AppDatabaseFixture(application)
    }

    @After
    fun tearDown() {
        fixture.close()
        application.databaseList().forEach(application::deleteDatabase)
    }

    @Test
    fun rollEditor_validatesNameAndSelectingFilmStockOrCameraUpdatesDefaults() {
        val viewModel = RollViewModel(0, application, fixture.rollRepository,
            fixture.cameraRepository, fixture.filmStockRepository)

        assertFalse(viewModel.validate())
        assertTrue(viewModel.nameError.value)
        viewModel.setName("Spring roll")
        assertFalse(viewModel.nameError.value)

        val stock = fixture.filmStockRepository.addFilmStock(
            com.tommihirvonen.exifnotes.core.entities.FilmStock(make = "Acme", model = "Color", iso = 200)
        )
        viewModel.setFilmStock(stock)
        assertEquals(200, viewModel.roll.value.iso)
        assertEquals("Spring roll", viewModel.roll.value.name)
        viewModel.setName("")
        viewModel.setFilmStock(stock)
        assertEquals("Acme Color", viewModel.roll.value.name)
        viewModel.setName("My roll")
        viewModel.setFilmStock(stock.copy(iso = 400))
        assertEquals("My roll", viewModel.roll.value.name)
        assertEquals(400, viewModel.roll.value.iso)

        val camera = fixture.cameraRepository.addCamera(
            Camera(make = "Acme", model = "6x7", format = Format.MediumFormat67)
        )
        viewModel.setCamera(camera)
        assertEquals(Format.MediumFormat67, viewModel.roll.value.format)
        viewModel.setCamera(null)
        assertEquals(Format.MediumFormat67, viewModel.roll.value.format)
        assertTrue(viewModel.validate())
    }

    @Test
    fun cameraEditor_validatesRequiredFieldsAndPairedShutterEndpoints() {
        val viewModel = CameraViewModel(0, application, fixture.cameraRepository)

        assertFalse(viewModel.validate())
        assertTrue(viewModel.makeError.value)
        assertTrue(viewModel.modelError.value)
        viewModel.setMake("Acme")
        viewModel.setModel("Body")
        viewModel.setMinShutter("1/1000")
        assertFalse(viewModel.validate())
        assertFalse(viewModel.shutterRangeError.value.isEmpty())

        viewModel.setMaxShutter("1/2")
        assertTrue(viewModel.validate())
        viewModel.setSerialNumber("")
        assertNull(viewModel.camera.value.serialNumber)
        viewModel.setShutterIncrements(Increment.Full)
        assertEquals(Increment.Full, viewModel.camera.value.shutterIncrements)
    }

    @Test
    fun cameraEditor_startsInheritedLensFieldsBlankAndKeepsAModelOnlyEdit() {
        val cameras = fixture.cameraRepository
        val camera = cameras.addCamera(
            Camera(make = "Zeiss Ikon", model = "Ikonta", lens = Lens(serialNumber = "12345"))
        )
        assertEquals(camera.name, camera.lens?.name)
        val editor = CameraViewModel(camera.id, application, cameras)
        val lens = editor.camera.value.lens!!
        assertNull(lens.make)
        assertNull(lens.model)
        assertEquals("12345", lens.serialNumber)

        editor.setLens(lens.copy(model = "Tessar"))
        cameras.updateCamera(editor.camera.value)
        val reopened = CameraViewModel(camera.id, application, cameras)
        assertEquals(lens.copy(make = "", model = "Tessar"), reopened.camera.value.lens)
    }

    @Test
    fun interchangeableLens_validatesFocalAndApertureRangesAndNormalizesCustomValues() {
        val viewModel = InterchangeableLensViewModel(application, 0, fixture.lensRepository)

        assertFalse(viewModel.validate())
        viewModel.setMake("Acme")
        viewModel.setModel("Zoom")
        viewModel.setMinFocalLength("100")
        viewModel.setMaxFocalLength("50")
        assertFalse(viewModel.validate())
        assertFalse(viewModel.minFocalLengthError.value.isEmpty())

        viewModel.setMinFocalLength("24")
        viewModel.setMaxFocalLength("70")
        viewModel.setMinAperture("22")
        viewModel.setMaxAperture("2.8")
        viewModel.setCustomApertureValues(listOf(5.6f, -1f, 4f, 5.6f))
        assertEquals(listOf(4f, 5.6f), viewModel.lens.value.customApertureValues)
        assertTrue(viewModel.validate())

        viewModel.setApertureIncrements(Increment.Full)
        assertEquals(Increment.Full, viewModel.lens.value.apertureIncrements)
    }

    @Test
    fun fixedLens_doesNotRequireSeparateMakeOrModelButStillChecksRanges() {
        val viewModel = FixedLensViewModel(application,
            Lens(minFocalLength = 100, maxFocalLength = 50))

        assertFalse(viewModel.validate())
        assertFalse(viewModel.minFocalLengthError.value.isEmpty())
        viewModel.setMinFocalLength("35")
        viewModel.setMaxFocalLength("35")
        assertTrue(viewModel.validate())
    }

    @Test
    fun filterEditorClearsThreadSizeWhenChangingToAnAccessory() {
        val viewModel = FilterViewModel(0, false, fixture.filterRepository)
        viewModel.setThreadSize(40.5)
        viewModel.setType(AttachmentType.Filter)
        assertEquals(40.5, viewModel.filter.value.threadSize)
        viewModel.setType(AttachmentType.Accessory)
        assertNull(viewModel.filter.value.threadSize)
    }

    @Test
    fun filterEditorAppliesTypeDefaultsAndValidatesFactorForAccessoryTypes() {
        val viewModel = FilterViewModel(0, true, fixture.filterRepository)

        assertEquals(AttachmentType.Accessory, viewModel.filter.value.type)
        viewModel.setType(AttachmentType.Teleconverter)
        assertEquals("1.4", viewModel.factor.value)
        assertFalse(viewModel.validate())
        viewModel.setMake("Acme")
        viewModel.setModel("Converter")
        viewModel.setFactor("1.0")
        assertFalse(viewModel.validate())
        assertTrue(viewModel.modifierError.value)
        viewModel.setFactor("2.0")
        assertTrue(viewModel.validate())
        assertEquals(2.0, viewModel.filter.value.factor, 0.0)
        viewModel.setType(AttachmentType.FocalReducer)
        assertEquals("0.71", viewModel.factor.value)
        viewModel.setFactor("1")
        assertFalse(viewModel.validate())
    }

    @Test
    fun filmStockEditorPreservesValidIsoAndRejectsOutOfRangeInput() {
        val viewModel = FilmStockViewModel(0, fixture.filmStockRepository)

        assertFalse(viewModel.validate())
        assertTrue(viewModel.makeError.value)
        assertTrue(viewModel.modelError.value)
        viewModel.setMake("Acme")
        viewModel.setModel("BW")
        viewModel.setIso("400")
        viewModel.setIso("bad")
        assertEquals(400, viewModel.filmStock.value.iso)
        viewModel.setIso("1000001")
        assertEquals(400, viewModel.filmStock.value.iso)
        viewModel.setType(FilmType.BWNegative)
        viewModel.setProcess(FilmProcess.BWNegative)
        assertTrue(viewModel.validate())
        assertEquals(FilmType.BWNegative, viewModel.filmStock.value.type)
        assertEquals(FilmProcess.BWNegative, viewModel.filmStock.value.process)
    }

    @Test
    fun labelEditorClearsValidationErrorWhenNameIsEntered() {
        val viewModel = LabelViewModel(0, fixture.labelRepository)

        assertFalse(viewModel.validate())
        assertTrue(viewModel.labelNameError.value)
        viewModel.setLabelName("Travel")
        assertFalse(viewModel.labelNameError.value)
        assertTrue(viewModel.validate())
        assertEquals("Travel", viewModel.label.value.name)
    }
}
