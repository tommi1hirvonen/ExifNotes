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
import com.google.maps.android.compose.MapType
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.screens.rollsmap.RollsMapViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.testutil.ViewModelTestScopes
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
class RollsMapViewModelTest {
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
    fun mapModelLoadsFramesSortsSelectedRollsAndUpdatesSelectedRollAfterFrameSave() {
        val first = fixture.rollRepository.addRoll(Roll(name = "Beta", date = date))
        val second = fixture.rollRepository.addRoll(Roll(name = "Alpha", date = date))
        val viewModel = viewModelScopes.track(
            RollsMapViewModel(application, listOf(first, second), fixture.frameRepository)
        )
        await { viewModel.allRolls.value.size == 2 }

        viewModel.setSelectedRolls(listOf(first, second))
        assertEquals(listOf("Alpha", "Beta"), viewModel.selectedRolls.value.map { it.first.name })
        viewModel.setMapType(MapType.HYBRID)
        val frame = Frame(rollId = first.id, count = 1, date = date)
        viewModel.submitFrame(frame)

        assertEquals(MapType.HYBRID, viewModel.mapType.value)
        assertEquals(listOf(frame.copy(id = fixture.frameRepository.getFrames(first).single().id)),
            viewModel.allRolls.value.single { it.id == first.id }.frames)
        assertEquals(1, viewModel.selectedRolls.value.single { it.first.id == first.id }.first.frames.size)
        assertTrue(fixture.frameRepository.getFrames(first).isNotEmpty())
    }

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
