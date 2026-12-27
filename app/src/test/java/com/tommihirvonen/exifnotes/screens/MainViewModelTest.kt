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

import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Label
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.RollFilterMode
import com.tommihirvonen.exifnotes.core.entities.RollSortMode
import com.tommihirvonen.exifnotes.di.EventBus
import com.tommihirvonen.exifnotes.screens.main.MainViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.testutil.ViewModelTestScopes
import com.tommihirvonen.exifnotes.testutil.awaitCondition
import com.tommihirvonen.exifnotes.util.LoadState
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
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
class MainViewModelTest {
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
    fun filtersSortsAndSelectionReflectLoadedRepositoryRolls() {
        val older = fixture.rollRepository.addRoll(Roll(name = "Beta", date = date(2024, 1, 1)))
        val archived = fixture.rollRepository.addRoll(
            Roll(name = "Archive", date = date(2024, 3, 1), archived = true)
        )
        val favorite = fixture.rollRepository.addRoll(
            Roll(name = "Favorite", date = date(2024, 2, 1), favorite = true)
        )
        val viewModel = viewModelScopes.track(MainViewModel(application, fixture.rollRepository,
            fixture.labelRepository, EventBus()))

        awaitCondition { viewModel.rolls.value is LoadState.Success }
        awaitCondition {
            viewModel.rollCounts.value.active == 2 &&
                viewModel.rollCounts.value.archived == 1 &&
                viewModel.rollCounts.value.favorites == 1
        }
        assertEquals(listOf(favorite.id, older.id), successRolls(viewModel).map(Roll::id))
        assertEquals(2, viewModel.rollCounts.value.active)
        assertEquals(1, viewModel.rollCounts.value.archived)
        assertEquals(1, viewModel.rollCounts.value.favorites)

        viewModel.toggleRollSelectionAll()
        assertEquals(setOf(older.id, favorite.id), viewModel.selectedRolls.value.map(Roll::id).toSet())
        viewModel.toggleRollSelection(older)
        assertEquals(setOf(favorite.id), viewModel.selectedRolls.value.map(Roll::id).toSet())
        viewModel.toggleRollSelectionNone()
        assertTrue(viewModel.selectedRolls.value.isEmpty())

        viewModel.setRollFilterMode(RollFilterMode.Archived)
        awaitCondition { successRolls(viewModel).singleOrNull()?.id == archived.id }
        assertEquals(application.getString(com.tommihirvonen.exifnotes.R.string.ArchivedRolls),
            viewModel.toolbarSubtitle.value)
        viewModel.setRollFilterMode(RollFilterMode.Favorites)
        awaitCondition { successRolls(viewModel).singleOrNull()?.id == favorite.id }

        viewModel.setRollSortMode(RollSortMode.Name)
        assertEquals(RollSortMode.Name, viewModel.rollSortMode.value)
        assertEquals(listOf(favorite.id), successRolls(viewModel).map(Roll::id))
    }

    @Test
    fun unfavoriteRollRemovesItFromFavoritesFilter() {
        val favorite = fixture.rollRepository.addRoll(
            Roll(name = "Favorite", date = date(2024, 2, 1), favorite = true)
        )
        val viewModel = viewModelScopes.track(
            MainViewModel(application, fixture.rollRepository, fixture.labelRepository, EventBus())
        )

        viewModel.setRollFilterMode(RollFilterMode.Favorites)
        awaitCondition { successRolls(viewModel).singleOrNull()?.id == favorite.id }

        viewModel.toggleRollSelectionAll()
        viewModel.submitRoll(favorite.copy(favorite = false))
        viewModel.toggleRollSelectionNone()

        awaitCondition { successRolls(viewModel).isEmpty() }
        assertFalse(fixture.rollRepository.getRoll(favorite.id)?.favorite ?: true)
    }

    @Test
    fun submitAndDeleteRollAndLabelUpdateListsAndFrameCountEvents() = runBlocking {
        val eventBus = EventBus()
        val roll = fixture.rollRepository.addRoll(Roll(name = "Original", date = date(2024, 4, 1)))
        val viewModel = viewModelScopes.track(
            MainViewModel(application, fixture.rollRepository, fixture.labelRepository, eventBus)
        )
        awaitCondition { viewModel.rolls.value is LoadState.Success }
        awaitCondition { viewModel.rollCounts.value.active == 1 }

        viewModel.submitRoll(Roll(name = "New", date = date(2024, 5, 1)))
        val added = successRolls(viewModel).single { it.name == "New" }
        assertTrue(added.id > 0)
        viewModel.toggleRollSelection(added)
        viewModel.submitRoll(added.copy(archived = true))
        assertFalse(successRolls(viewModel).any { it.id == added.id })

        val frame = fixture.frameRepository.addFrame(Frame(rollId = roll.id, count = 1, date = date(2024, 4, 1)))
        eventBus.sendFrameCountRefreshEvent(roll.id)
        awaitCondition { successRolls(viewModel).firstOrNull { it.id == roll.id }?.frameCount == 1 }
        assertEquals(frame.rollId, successRolls(viewModel).single { it.id == roll.id }.id)

        val zebra = fixture.labelRepository.addLabel(Label(name = "Zebra"))
        val alpha = fixture.labelRepository.addLabel(Label(name = "Alpha"))
        viewModel.submitLabel(zebra)
        viewModel.submitLabel(alpha)
        assertEquals(listOf("Alpha", "Zebra"), viewModel.labels.value.map(Label::name))
        viewModel.deleteLabel(zebra)
        assertEquals(listOf(alpha), viewModel.labels.value)

        viewModel.deleteRoll(added)
        assertFalse(viewModel.selectedRolls.value.any { it.id == added.id })
        assertEquals(null, fixture.rollRepository.getRoll(added.id))
    }

    private fun successRolls(viewModel: MainViewModel): List<Roll> =
        (viewModel.rolls.value as? LoadState.Success)?.data.orEmpty()

    private fun date(year: Int, month: Int, day: Int) = LocalDateTime.of(year, month, day, 9, 0)
}
