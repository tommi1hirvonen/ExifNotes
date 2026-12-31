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
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.FrameSortMode
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.di.EventBus
import com.tommihirvonen.exifnotes.di.export.CsvBuilder
import com.tommihirvonen.exifnotes.di.export.ExifToolCommandsBuilder
import com.tommihirvonen.exifnotes.di.export.JsonBuilder
import com.tommihirvonen.exifnotes.di.export.RollExportBuilder
import com.tommihirvonen.exifnotes.di.export.RollExportHelper
import com.tommihirvonen.exifnotes.di.export.RollShareIntentBuilder
import com.tommihirvonen.exifnotes.di.export.RollZipWriter
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.di.location.TimeZoneService
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesDirectoryProvider
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesManager
import com.tommihirvonen.exifnotes.screens.frames.FramesViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.testutil.ViewModelTestScopes
import com.tommihirvonen.exifnotes.testutil.awaitCondition
import com.tommihirvonen.exifnotes.util.LoadState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import java.time.LocalDateTime
import org.junit.After
import org.junit.Assert.assertEquals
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
class FramesViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private val viewModelScopes = ViewModelTestScopes()
    private lateinit var fixture: AppDatabaseFixture
    private lateinit var client: HttpClient

    @Before
    fun setUp() {
        application.databaseList().forEach(application::deleteDatabase)
        fixture = AppDatabaseFixture(application)
        client = HttpClient(MockEngine { error("No network request expected in frame list tests") })
    }

    @After
    fun tearDown() {
        viewModelScopes.cancelAll()
        client.close()
        fixture.close()
        application.databaseList().forEach(application::deleteDatabase)
    }

    @Test
    fun insertingFrameShiftsFollowingCountsAndKeepsSelectedFrameIdentity() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Frames", date = date))
        val first = fixture.frameRepository.addFrame(Frame(rollId = roll.id, count = 1, date = date))
        val last = fixture.frameRepository.addFrame(Frame(rollId = roll.id, count = 3, date = date.plusDays(2)))
        val eventBus = EventBus()
        val viewModel = viewModelScopes.track(createViewModel(roll.id, eventBus))
        val mainViewModel = viewModelScopes.track(
            com.tommihirvonen.exifnotes.screens.main.MainViewModel(
                application, fixture.rollRepository, fixture.labelRepository, eventBus
            )
        )
        awaitCondition { loadedFrames(viewModel).size == 2 }
        awaitCondition {
            (mainViewModel.rolls.value as? LoadState.Success)?.data?.singleOrNull()?.frameCount == 2
        }

        viewModel.toggleFrameSelection(last)
        viewModel.submitFrame(Frame(rollId = roll.id, count = 2, date = date.plusDays(1)), insert = true)

        assertEquals(listOf(4, 2, 1), loadedFrames(viewModel).map(Frame::count))
        assertEquals(4, viewModel.selectedFrames.value.single().count)
        assertEquals(listOf(1, 2, 4), fixture.frameRepository.getFrames(roll).map(Frame::count))
        awaitCondition {
            (mainViewModel.rolls.value as? LoadState.Success)?.data?.singleOrNull()?.frameCount == 3
        }
        assertEquals(first.id, loadedFrames(viewModel).single { it.count == 1 }.id)

        val inserted = loadedFrames(viewModel).single { it.count == 2 }
        viewModel.toggleFrameSelection(inserted)
        viewModel.deleteFrames(listOf(inserted))
        assertEquals(listOf(4, 1), loadedFrames(viewModel).map(Frame::count))
        assertEquals(listOf(last.id), viewModel.selectedFrames.value.map(Frame::id))
        assertEquals(2, fixture.frameRepository.getFrames(roll).size)
        awaitCondition {
            (mainViewModel.rolls.value as? LoadState.Success)?.data?.singleOrNull()?.frameCount == 2
        }
    }

    @Test
    fun changingSortAndDeletingSelectionUpdatesPublishedState() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Sort", date = date))
        val early = fixture.frameRepository.addFrame(Frame(rollId = roll.id, count = 2, date = date))
        val late = fixture.frameRepository.addFrame(Frame(rollId = roll.id, count = 1, date = date.plusDays(1)))
        val viewModel = viewModelScopes.track(createViewModel(roll.id, EventBus()))
        awaitCondition { loadedFrames(viewModel).size == 2 }

        viewModel.setSortMode(FrameSortMode.Date)
        assertEquals(listOf(late.id, early.id), loadedFrames(viewModel).map(Frame::id))
        viewModel.toggleFrameSelectionAll()
        assertEquals(2, viewModel.selectedFrames.value.size)
        viewModel.deleteFrames(listOf(late))

        assertEquals(listOf(early.id), loadedFrames(viewModel).map(Frame::id))
        assertEquals(listOf(early.id), viewModel.selectedFrames.value.map(Frame::id))
        assertEquals(FrameSortMode.Date, viewModel.frameSortMode.value)
    }

    private fun createViewModel(rollId: Long, eventBus: EventBus): FramesViewModel {
        val exportBuilder = RollExportBuilder(
            fixture.frameRepository,
            CsvBuilder(application),
            ExifToolCommandsBuilder(application),
            JsonBuilder(application)
        )
        val picturesDirectoryProvider = ComplementaryPicturesDirectoryProvider(application)
        val shareBuilder = RollShareIntentBuilder(
            application,
            exportBuilder,
            fixture.frameRepository,
            RollZipWriter(),
            picturesDirectoryProvider
        )
        val exportHelper = RollExportHelper(
            application,
            exportBuilder,
            RollZipWriter(),
            picturesDirectoryProvider
        )
        val pictureManager = ComplementaryPicturesManager(
            application,
            picturesDirectoryProvider,
            fixture.frameRepository
        )
        return FramesViewModel(
            rollId = rollId,
            rollRepository = fixture.rollRepository,
            frameRepository = fixture.frameRepository,
            cameraRepository = fixture.cameraRepository,
            lensRepository = fixture.lensRepository,
            filterRepository = fixture.filterRepository,
            complementaryPicturesManager = pictureManager,
            rollShareIntentBuilder = shareBuilder,
            rollExportHelper = exportHelper,
            locationService = LocationService(application),
            timeZoneService = TimeZoneService(client, ""),
            application = application,
            eventBus = eventBus
        )
    }

    private fun loadedFrames(viewModel: FramesViewModel): List<Frame> =
        (viewModel.frames.value as? LoadState.Success)?.data.orEmpty()

    private companion object {
        val date = LocalDateTime.of(2024, 6, 7, 8, 9)
    }
}
