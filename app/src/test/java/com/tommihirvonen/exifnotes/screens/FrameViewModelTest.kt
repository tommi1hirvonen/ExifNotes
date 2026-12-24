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
import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.di.geocoder.GeocoderRequestBuilder
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.di.location.TimeZoneService
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesDirectoryProvider
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesManager
import com.tommihirvonen.exifnotes.screens.frameedit.FrameViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.testutil.ViewModelTestScopes
import java.time.LocalDateTime
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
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
class FrameViewModelTest {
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
    fun resolvingTimezoneKeepsLocalFrameDateAndCalculatesDateSpecificOffset() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Summer", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 4, date = date, timeZoneId = "UTC", utcOffsetSeconds = 0)
        )
        val client = HttpClient(MockEngine {
            respond(
                """{"status":"OK","timeZoneId":"Europe/Helsinki","rawOffset":7200}""",
                HttpStatusCode.OK,
                headersOf("Content-Type", ContentType.Application.Json.toString())
            )
        })
        val viewModel = viewModelScopes.track(
            frameViewModel(roll.id, savedFrame.id, TimeZoneService(client, "key"), client)
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384), "Helsinki")
        await { !viewModel.isResolvingTimeZone.value && viewModel.frame.value.timeZoneId == "Europe/Helsinki" }

        assertEquals(date, viewModel.frame.value.date)
        assertEquals(10_800, viewModel.frame.value.utcOffsetSeconds)
        assertEquals("Helsinki", viewModel.frame.value.formattedAddress)
        assertEquals("Europe/Helsinki", viewModel.frameForSave().timeZoneId)
        client.close()
    }

    @Test
    fun failedTimezoneLookupLeavesExistingZoneAndMakesValidationReadyAgain() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Winter", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = date, timeZoneId = "UTC", utcOffsetSeconds = 0)
        )
        val client = HttpClient(MockEngine {
            respond("{}", HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
        })
        val viewModel = viewModelScopes.track(
            frameViewModel(roll.id, savedFrame.id, TimeZoneService(client, "key"), client)
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384), "Helsinki")
        await {
            !viewModel.isResolvingTimeZone.value &&
                viewModel.snackbarMessage.value.message ==
                application.getString(com.tommihirvonen.exifnotes.R.string.TimeZoneLookupFailed)
        }

        assertEquals("UTC", viewModel.frame.value.timeZoneId)
        assertEquals(0, viewModel.frame.value.utcOffsetSeconds)
        assertTrue(viewModel.validate())
        client.close()
    }

    @Test
    fun frameSettersRejectInvalidCountsAndClearOptionalZeroValues() {
        val roll = fixture.rollRepository.addRoll(Roll(name = "Test", date = date))
        val savedFrame = fixture.frameRepository.addFrame(
            Frame(rollId = roll.id, count = 1, date = date, noOfExposures = 2, exposureComp = "1/3")
        )
        val client = HttpClient(MockEngine { error("No request expected") })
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
        client.close()
    }

    private fun frameViewModel(
        rollId: Long,
        frameId: Long,
        timeZoneService: TimeZoneService,
        client: HttpClient
    ) = FrameViewModel(
        rollId = rollId,
        frameId = frameId,
        previousFrameId = 0,
        frameCount = 1,
        estimateDate = true,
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

    private fun await(timeoutMillis: Long = 3_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("View-model state did not settle before timeout", condition())
    }

    private companion object {
        val date = LocalDateTime.of(2024, 6, 7, 8, 9)
    }
}
