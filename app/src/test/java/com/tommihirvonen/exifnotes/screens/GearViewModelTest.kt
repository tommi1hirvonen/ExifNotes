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

import android.os.Looper
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.FilmProcess
import com.tommihirvonen.exifnotes.core.entities.FilmStock
import com.tommihirvonen.exifnotes.core.entities.FilmStockFilterMode
import com.tommihirvonen.exifnotes.core.entities.FilmType
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.screens.gear.GearViewModel
import com.tommihirvonen.exifnotes.screens.gear.filmstocks.FilmStockFilterSet
import com.tommihirvonen.exifnotes.screens.gear.filmstocks.FilmStocksViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.testutil.ViewModelTestScopes
import com.tommihirvonen.exifnotes.util.LoadState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GearViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private val viewModelScopes = ViewModelTestScopes()
    private lateinit var fixture: AppDatabaseFixture

    @Before
    fun setUp() {
        application.databaseList().forEach(application::deleteDatabase)
        fixture = AppDatabaseFixture(application)
    }

    @After
    fun tearDown() {
        viewModelScopes.cancelAll()
        fixture.close()
        application.databaseList().forEach(application::deleteDatabase)
    }

    @Test
    fun gearViewModelUpdatesCollectionsAndCameraLensFilterLinks() {
        val camera = fixture.cameraRepository.addCamera(Camera(make = "Acme", model = "Body"))
        val lens = fixture.lensRepository.addLens(Lens(make = "Acme", model = "Prime"))
        val filter = fixture.filterRepository.addFilter(Filter(make = "Acme", model = "Red"))
        val viewModel = viewModelScopes.track(GearViewModel(
            fixture.cameraRepository,
            fixture.lensRepository,
            fixture.filterRepository,
            fixture.cameraLensRepository,
            fixture.lensFilterRepository
        ))

        await { viewModel.cameras.value is LoadState.Success && viewModel.lenses.value.size == 1 }
        assertEquals(listOf(camera.id), successCameras(viewModel).map(Camera::id))
        assertEquals(listOf(lens.id), viewModel.lenses.value.map(Lens::id))
        assertEquals(listOf(filter.id), viewModel.filters.value.map(Filter::id))

        val (linkedCamera, linkedLens) = viewModel.addCameraLensLink(camera, lens)
        assertTrue(linkedCamera.lensIds.contains(lens.id))
        assertTrue(linkedLens.cameraIds.contains(camera.id))
        assertTrue(fixture.cameraRepository.getLinkedLenses(camera).any { it.id == lens.id })

        val (linkedFilter, lensWithFilter) = viewModel.addLensFilterLink(filter, lens, null)
        assertTrue(linkedFilter.lensIds.contains(lens.id))
        assertTrue(lensWithFilter.filterIds.contains(filter.id))
        val (unlinkedFilter, lensWithoutFilter) =
            viewModel.deleteLensFilterLink(linkedFilter, lensWithFilter, null)
        assertFalse(unlinkedFilter.lensIds.contains(lens.id))
        assertFalse(lensWithoutFilter.filterIds.contains(filter.id))

        val (unlinkedCamera, unlinkedLens) = viewModel.deleteCameraLensLink(linkedCamera, linkedLens)
        assertFalse(unlinkedCamera.lensIds.contains(lens.id))
        assertFalse(unlinkedLens.cameraIds.contains(camera.id))

        viewModel.submitCamera(camera.copy(model = "Body Updated"))
        assertEquals("Acme Body Updated", successCameras(viewModel).single().name)
        viewModel.deleteFilter(filter)
        assertTrue(viewModel.filters.value.isEmpty())
        viewModel.deleteLens(lens)
        assertTrue(viewModel.lenses.value.isEmpty())
        viewModel.deleteCamera(camera)
        assertTrue(successCameras(viewModel).isEmpty())
    }

    @Test
    fun filmStocksViewModelCombinesFiltersAndKeepsAvailableFilterChoices() {
        val brandB100 = fixture.filmStockRepository.addFilmStock(
            FilmStock(make = "Brand-B", model = "100", iso = 100, type = FilmType.BWNegative,
                process = FilmProcess.BWNegative, isPreAdded = false)
        )
        val brandB400 = fixture.filmStockRepository.addFilmStock(
            FilmStock(make = "Brand-B", model = "400", iso = 400, type = FilmType.ColorNegative,
                process = FilmProcess.C41, isPreAdded = true)
        )
        fixture.filmStockRepository.addFilmStock(
            FilmStock(make = "Brand-C", model = "100", iso = 100, type = FilmType.BWNegative,
                process = FilmProcess.BWNegative, isPreAdded = false)
        )
        val viewModel = viewModelScopes.track(FilmStocksViewModel(fixture.filmStockRepository))

        await { viewModel.filmStocks.value.any { it.id == brandB100.id } }
        viewModel.filterSet = FilmStockFilterSet(
            filterMode = FilmStockFilterMode.UserAdded,
            manufacturers = listOf("Brand-B"),
            isoValues = listOf(100)
        )

        assertEquals(listOf(brandB100.id), viewModel.filmStocks.value.map(FilmStock::id))
        assertEquals(listOf(100), viewModel.filteredIsoValues)
        assertTrue(viewModel.filteredManufacturers.containsAll(listOf("Brand-B", "Brand-C")))

        viewModel.filterSet = FilmStockFilterSet(manufacturers = listOf("Brand-B"))
        assertEquals(setOf(brandB100.id, brandB400.id), viewModel.filmStocks.value.map(FilmStock::id).toSet())
        viewModel.deleteFilmStock(brandB100)
        assertFalse(viewModel.filmStocks.value.any { it.id == brandB100.id })
        assertEquals(null, fixture.filmStockRepository.getFilmStock(brandB100.id))
    }

    private fun successCameras(viewModel: GearViewModel): List<Camera> =
        (viewModel.cameras.value as? LoadState.Success)?.data.orEmpty()

    private fun await(timeoutMillis: Long = 3_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("View-model state did not settle before timeout", condition())
    }
}
