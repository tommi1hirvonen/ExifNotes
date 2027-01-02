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

import android.graphics.Bitmap
import android.os.Looper
import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.di.geocoder.GeocoderRequestBuilder
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.di.location.TimeZoneService
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesDirectoryProvider
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesManager
import com.tommihirvonen.exifnotes.screens.frameedit.estimateFrameDateTime
import com.tommihirvonen.exifnotes.screens.frameedit.FrameViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.testutil.ViewModelTestScopes
import com.tommihirvonen.exifnotes.testutil.awaitCondition
import java.time.LocalDateTime
import java.io.File
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FrameViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private val viewModelScopes = ViewModelTestScopes()
    private val httpClients = mutableListOf<HttpClient>()
    private val pictureFiles = mutableListOf<File>()
    private lateinit var fixture: AppDatabaseFixture

    @Before
    fun setUp() {
        application.databaseList().forEach(application::deleteDatabase)
        fixture = AppDatabaseFixture(application)
    }

    @After
    fun tearDown() {
        httpClients.forEach { it.close() }
        httpClients.clear()
        viewModelScopes.cancelAll()
        pictureFiles.forEach { it.delete() }
        fixture.close()
        application.databaseList().forEach(application::deleteDatabase)
    }

    @Test
    fun resolvingTimezoneKeepsLocalFrameDateAndCalculatesDateSpecificOffset() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Summer", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 4, date = date, timeZoneId = "UTC", utcOffsetSeconds = 0)
        )
        val client = mockClient {
            respond(
                """{"status":"OK","timeZoneId":"Europe/Helsinki","rawOffset":7200}""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString())
            )
        }
        val viewModel = viewModelScopes.track(
            frameViewModel(roll.id, savedFrame.id, TimeZoneService(client, "key"), client)
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384), "Helsinki")
        awaitCondition { !viewModel.isResolvingTimeZone.value && viewModel.frame.value.timeZoneId == "Europe/Helsinki" }

        assertEquals(date, viewModel.frame.value.date)
        assertEquals(10_800, viewModel.frame.value.utcOffsetSeconds)
        assertEquals("Helsinki", viewModel.frame.value.formattedAddress)
        assertEquals("Europe/Helsinki", viewModel.frameForSave().timeZoneId)
    }

    @Test
    fun failedTimezoneLookupLeavesExistingZoneAndMakesValidationReadyAgain() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Winter", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = date, timeZoneId = "UTC", utcOffsetSeconds = 0)
        )
        val client = mockClient {
            respond("{}", HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        }
        val viewModel = viewModelScopes.track(
            frameViewModel(roll.id, savedFrame.id, TimeZoneService(client, "key"), client)
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384), "Helsinki")
        awaitCondition {
            !viewModel.isResolvingTimeZone.value &&
                viewModel.snackbarMessage.value.message ==
                application.getString(com.tommihirvonen.exifnotes.R.string.TimeZoneLookupFailed)
        }

        assertEquals("UTC", viewModel.frame.value.timeZoneId)
        assertEquals(0, viewModel.frame.value.utcOffsetSeconds)
        assertTrue(viewModel.validate())
    }

    @Test
    fun manualTimeZoneEditAndClearCancelLookupAndPersistInFrameForSave() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Manual", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = date, timeZoneId = "UTC", utcOffsetSeconds = 0)
        )
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(roll.id, savedFrame.id, TimeZoneService(client, ""), client)
        )

        viewModel.setTimeZone("Europe/Helsinki")
        assertEquals("Europe/Helsinki", viewModel.frame.value.timeZoneId)
        assertEquals(10_800, viewModel.frame.value.utcOffsetSeconds)
        assertEquals("Europe/Helsinki", viewModel.frameForSave().timeZoneId)
        assertTrue(viewModel.validate())

        // Simulate a concurrent DB update before saving a cleared time zone.
        fixture.frameRepository.updateFrame(
            savedFrame.copy(timeZoneId = "America/New_York", utcOffsetSeconds = -14_400)
        )
        viewModel.setTimeZone(null)
        assertEquals(null, viewModel.frame.value.timeZoneId)
        assertEquals(null, viewModel.frame.value.utcOffsetSeconds)
        assertEquals(null, viewModel.frameForSave().timeZoneId)
        assertEquals(null, viewModel.frameForSave().utcOffsetSeconds)
    }

    @Test
    fun frameSettersRejectInvalidCountsAndClearOptionalZeroValues() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Test", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = date, noOfExposures = 2, exposureComp = "1/3")
        )
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(roll.id, savedFrame.id, TimeZoneService(client, ""), client)
        )

        viewModel.setNoOfExposures(0)
        assertEquals(2, viewModel.frame.value.noOfExposures)
        viewModel.setExposureComp("0")
        assertEquals(null, viewModel.frame.value.exposureComp)
        viewModel.setShutter("invalid")
        assertEquals(null, viewModel.frame.value.shutter)
        viewModel.setAperture("2.8")
        assertEquals("2.8", viewModel.frame.value.aperture)
        assertTrue(viewModel.validate())
    }

    @Test
    fun newFrameDateUsesNeighborMidpointAndReestimatesUntilManuallyChanged() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Insert", date = date))
        val previousFrame = fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 1,
                date = LocalDateTime.of(2024, 6, 7, 8, 0),
                timeZoneId = "Europe/Helsinki",
                utcOffsetSeconds = 10_800,
                shutter = "1/125",
                aperture = "2.8",
                focalLength = 35,
                lightSource = LightSource.Daylight
            )
        )
        fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 3,
                date = LocalDateTime.of(2024, 6, 7, 12, 0),
                timeZoneId = "UTC",
                utcOffsetSeconds = 0,
                shutter = "1/60",
                aperture = "5.6",
                focalLength = 50,
                lightSource = LightSource.Tungsten
            )
        )
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, ""),
                client = client,
                previousFrameId = previousFrame.id,
                frameCount = 2
            )
        )

        assertEquals(LocalDateTime.of(2024, 6, 7, 11, 30), viewModel.frame.value.date)
        assertEquals("Europe/Helsinki", viewModel.frame.value.timeZoneId)
        assertEquals(10_800, viewModel.frame.value.utcOffsetSeconds)
        assertEquals("1/125", viewModel.frame.value.shutter)
        assertEquals("2.8", viewModel.frame.value.aperture)
        assertEquals(35, viewModel.frame.value.focalLength)
        assertEquals(LightSource.Daylight, viewModel.frame.value.lightSource)
        assertFalse(viewModel.dateEstimateNeedsReview.value)
        assertTrue(viewModel.shiftsExistingFrames.value)

        viewModel.setCount(4)
        assertEquals(LocalDateTime.of(2024, 6, 7, 12, 5), viewModel.frame.value.date)
        assertEquals("1/60", viewModel.frame.value.shutter)
        assertEquals("5.6", viewModel.frame.value.aperture)
        assertEquals(50, viewModel.frame.value.focalLength)
        assertEquals(LightSource.Tungsten, viewModel.frame.value.lightSource)
        assertFalse(viewModel.shiftsExistingFrames.value)

        val manuallyChosenDate = LocalDateTime.of(2024, 6, 7, 15, 30)
        viewModel.setDate(manuallyChosenDate)
        viewModel.setShutter("1/100")
        viewModel.setCount(2)
        assertEquals(manuallyChosenDate, viewModel.frame.value.date)
        assertEquals("1/100", viewModel.frame.value.shutter)
        assertEquals("2.8", viewModel.frame.value.aperture)
        assertEquals(35, viewModel.frame.value.focalLength)
        assertFalse(viewModel.dateEstimateNeedsReview.value)
        assertTrue(viewModel.shiftsExistingFrames.value)
    }

    @Test
    fun changingNewFrameCountPreservesManuallySelectedTimeZone() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Manual time zone", date = date))
        val previousFrame = fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 1,
                date = LocalDateTime.of(2024, 6, 7, 8, 0),
                timeZoneId = "Europe/Helsinki",
                utcOffsetSeconds = 10_800
            )
        )
        fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 3,
                date = LocalDateTime.of(2024, 6, 7, 12, 0),
                timeZoneId = "UTC",
                utcOffsetSeconds = 0
            )
        )
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, ""),
                client = client,
                previousFrameId = previousFrame.id,
                frameCount = 2
            )
        )

        viewModel.setTimeZone("America/New_York")
        viewModel.setCount(4)

        assertEquals(LocalDateTime.of(2024, 6, 7, 12, 5), viewModel.frame.value.date)
        assertEquals("America/New_York", viewModel.frame.value.timeZoneId)
        assertEquals(-14_400, viewModel.frame.value.utcOffsetSeconds)
    }

    @Test
    fun changingNewFrameCountPreservesResolvedTimeZone() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Resolved time zone", date = date))
        fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 2,
                date = LocalDateTime.of(2024, 6, 7, 12, 0),
                timeZoneId = "UTC",
                utcOffsetSeconds = 0
            )
        )
        val client = mockClient {
            respond(
                """{"status":"OK","timeZoneId":"Europe/Helsinki","rawOffset":7200}""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString())
            )
        }
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, "key"),
                client = client,
                frameCount = 1
            )
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384), "Helsinki")
        awaitCondition {
            !viewModel.isResolvingTimeZone.value &&
                viewModel.frame.value.timeZoneId == "Europe/Helsinki"
        }
        viewModel.setCount(3)

        assertEquals(LocalDateTime.of(2024, 6, 7, 12, 5), viewModel.frame.value.date)
        assertEquals("Europe/Helsinki", viewModel.frame.value.timeZoneId)
        assertEquals(10_800, viewModel.frame.value.utcOffsetSeconds)
    }

    @Test
    fun changingNewFrameCountPreservesManuallyClearedTimeZone() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Cleared time zone", date = date))
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, ""),
                client = client
            )
        )

        viewModel.setTimeZone(null)
        viewModel.setCount(2)

        assertEquals(null, viewModel.frame.value.timeZoneId)
        assertEquals(null, viewModel.frame.value.utcOffsetSeconds)
    }

    @Test
    fun changingNewFrameCountRecalculatesResolvedZoneOffsetAcrossDst() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "DST", date = date))
        fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 2,
                date = LocalDateTime.of(2024, 3, 10, 3, 0),
                timeZoneId = "America/New_York",
                utcOffsetSeconds = -14_400
            )
        )
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, ""),
                client = client,
                frameCount = 1
            )
        )

        viewModel.setTimeZone("America/Chicago")
        viewModel.setCount(3)

        assertEquals(LocalDateTime.of(2024, 3, 10, 3, 5), viewModel.frame.value.date)
        assertEquals("America/Chicago", viewModel.frame.value.timeZoneId)
        assertEquals(-18_000, viewModel.frame.value.utcOffsetSeconds)
    }

    @Test
    fun conflictingNeighborDatesFallBackAndRequestReview() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Conflicting", date = date))
        val previousFrame = fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 1,
                date = LocalDateTime.of(2024, 6, 7, 8, 15),
                timeZoneId = "UTC",
                utcOffsetSeconds = 0
            )
        )
        fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 3,
                date = LocalDateTime.of(2024, 6, 7, 8, 0),
                timeZoneId = "UTC",
                utcOffsetSeconds = 0
            )
        )
        val client = mockClient { error("No request expected") }
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, ""),
                client = client,
                previousFrameId = previousFrame.id,
                frameCount = 2
            )
        )

        assertEquals(LocalDateTime.of(2024, 6, 7, 8, 20), viewModel.frame.value.date)
        assertTrue(viewModel.dateEstimateNeedsReview.value)

        viewModel.setDate(LocalDateTime.of(2024, 6, 7, 8, 10))
        assertFalse(viewModel.dateEstimateNeedsReview.value)
    }

    @Test
    fun estimateUsesFiveMinuteOffsetAtRollEndsAndCurrentTimeWhenEmpty() {
        val nextFrame = Frame(
            rollId = 1,
            count = 2,
            date = LocalDateTime.of(2024, 6, 7, 8, 9),
            timeZoneId = "UTC",
            utcOffsetSeconds = 0
        )
        val now = java.time.ZonedDateTime.parse("2024-06-07T10:00:00+02:00[Europe/Helsinki]")

        assertEquals(
            LocalDateTime.of(2024, 6, 7, 8, 4),
            estimateFrameDateTime(1, listOf(nextFrame), now).date
        )
        assertEquals(
            LocalDateTime.of(2024, 6, 7, 8, 14),
            estimateFrameDateTime(3, listOf(nextFrame), now).date
        )
        assertEquals(
            now.toLocalDateTime(),
            estimateFrameDateTime(
                3,
                listOf(nextFrame),
                now,
                useCurrentDateTimeForAppend = true
            ).date
        )
        assertEquals(
            now.zone.id,
            estimateFrameDateTime(
                3,
                listOf(nextFrame),
                now,
                useCurrentDateTimeForAppend = true
            ).timeZoneId
        )
        assertEquals(
            "UTC",
            estimateFrameDateTime(
                3,
                listOf(nextFrame),
                now,
                useCurrentDateTimeForAppend = true,
                preferPreviousTimeZone = true
            ).timeZoneId
        )
        assertEquals(
            now.zone.id,
            estimateFrameDateTime(
                1,
                emptyList(),
                now,
                useCurrentDateTimeForAppend = true,
                preferPreviousTimeZone = true
            ).timeZoneId
        )
        assertEquals(now.toLocalDateTime(), estimateFrameDateTime(1, emptyList(), now).date)
    }

    @Test
    fun addingFrameWithFabUsesCurrentTimeWithoutWarningWhenPreviousFrameHasNoTimeZone() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Append", date = date))
        val previousFrame = fixture.frameRepository.addFrame(
            Frame(
                rollId = roll.id,
                count = 1,
                date = LocalDateTime.of(2024, 6, 7, 8, 9)
            )
        )
        val client = mockClient { error("No request expected") }
        val before = java.time.ZonedDateTime.now().toLocalDateTime().minusSeconds(1)
        val viewModel = viewModelScopes.track(
            frameViewModel(
                rollId = roll.id,
                frameId = -1,
                timeZoneService = TimeZoneService(client, ""),
                client = client,
                previousFrameId = previousFrame.id,
                frameCount = 2,
                estimateDate = false,
                useCurrentDateTimeForAppend = true
            )
        )
        val after = java.time.ZonedDateTime.now().toLocalDateTime().plusSeconds(1)

        assertFalse(viewModel.frame.value.date.isBefore(before))
        assertFalse(viewModel.frame.value.date.isAfter(after))
        assertFalse(viewModel.dateEstimateNeedsReview.value)
        assertFalse(viewModel.shiftsExistingFrames.value)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun newFrameKeepsDraftAndAttachesPendingCaptureAfterRestoration() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Draft", date = date))
        val lens = fixture.lensRepository.addLens(Lens(make = "Nikon", model = "35mm"))
        val client = mockClient { error("No request expected") }
        fun editor(handle: SavedStateHandle) = viewModelScopes.track(
            frameViewModel(
                roll.id, -1, TimeZoneService(client, ""), client, savedStateHandle = handle
            )
        )
        val handle = SavedStateHandle()
        val original = editor(handle)
        original.setNote("Draft note")
        original.setLens(lens)
        original.setShutter("1/125")
        original.setDate(date.plusDays(2))
        original.setTimeZone("Europe/Helsinki")
        val filename = original.createNewPictureFile().name
        writePicture(filename)
        val draft = original.frame.value

        val restored = editor(restoreSavedState(handle))
        assertEquals(draft, restored.frame.value)
        restored.setCount(2)
        assertEquals(draft.copy(count = 2), restored.frame.value)
        restored.onPictureCaptureResult(true)

        awaitCondition { restored.pictureBitmap.value != null }
        assertEquals(filename, restored.frameForSave().pictureFilename)
        assertTrue(restored.frameForSave().pictureFileExists)
        assertTrue(fixture.frameRepository.getFrames(roll).isEmpty())
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun existingFrameKeepsDraftAndPreviousPictureWhenRestoredCaptureIsCanceled() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Draft", date = date))
        val previousPicture = writePicture("previous.jpg")
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, date = date, pictureFilename = previousPicture.name)
        )
        val client = mockClient { error("No request expected") }
        fun editor(handle: SavedStateHandle) = viewModelScopes.track(
            frameViewModel(
                roll.id, savedFrame.id, TimeZoneService(client, ""), client, savedStateHandle = handle
            )
        )
        val handle = SavedStateHandle()
        val original = editor(handle)
        original.setNote("Unsaved edit")
        val filename = original.createNewPictureFile().name
        val canceledPicture = writePicture(filename)

        val restored = editor(restoreSavedState(handle))
        restored.onPictureCaptureResult(false)
        restored.onPictureCaptureResult(true)

        awaitCondition { restored.pictureBitmap.value != null }
        assertEquals("Unsaved edit", restored.frameForSave().note)
        assertEquals(previousPicture.name, restored.frameForSave().pictureFilename)
        assertTrue(previousPicture.isFile)
        assertFalse(canceledPicture.exists())
        assertEquals(savedFrame.note, fixture.frameRepository.getFrame(savedFrame.id)?.note)
    }

    private fun writePicture(filename: String): File {
        val file = File(ComplementaryPicturesDirectoryProvider(application).directory, filename)
        pictureFiles += file
        file.parentFile?.mkdirs()
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        bitmap.recycle()
        return file
    }

    private fun restoreSavedState(handle: SavedStateHandle): SavedStateHandle {
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(handle.savedStateProvider().saveState())
            parcel.setDataPosition(0)
            SavedStateHandle.createHandle(parcel.readBundle(Frame::class.java.classLoader), null)
        } finally {
            parcel.recycle()
        }
    }

    private fun frameViewModel(
        rollId: Long,
        frameId: Long,
        timeZoneService: TimeZoneService,
        client: HttpClient,
        previousFrameId: Long = 0,
        frameCount: Int = 1,
        estimateDate: Boolean = true,
        useCurrentDateTimeForAppend: Boolean = false,
        savedStateHandle: SavedStateHandle = SavedStateHandle()
    ) = FrameViewModel(
        rollId = rollId,
        frameId = frameId,
        previousFrameId = previousFrameId,
        frameCount = frameCount,
        estimateDate = estimateDate,
        useCurrentDateTimeForAppend = useCurrentDateTimeForAppend,
        savedStateHandle = savedStateHandle,
        application = application,
        frameRepository = fixture.frameRepository,
        rollRepository = fixture.rollRepository,
        lensRepository = fixture.lensRepository,
        cameraRepository = fixture.cameraRepository,
        cameraLensRepository = fixture.cameraLensRepository,
        filterRepository = fixture.filterRepository,
        lensFilterRepository = fixture.lensFilterRepository,
        locationService = LocationService(application),
        timeZoneService = timeZoneService,
        geocoderRequestBuilder = GeocoderRequestBuilder(client, "test-key"),
        complementaryPicturesManager = ComplementaryPicturesManager(
            application,
            ComplementaryPicturesDirectoryProvider(application),
            fixture.frameRepository
        )
    )

    private fun mockClient(
        handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(io.ktor.client.request.HttpRequestData) -> io.ktor.client.request.HttpResponseData
    ): HttpClient = HttpClient(MockEngine(handler)).also { httpClients += it }

    private companion object {
        val date = LocalDateTime.of(2024, 6, 7, 8, 9)
    }
}
