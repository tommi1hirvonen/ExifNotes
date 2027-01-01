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

package com.tommihirvonen.exifnotes.screens.main

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Label
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.RollFilterMode
import com.tommihirvonen.exifnotes.core.entities.RollSortMode
import com.tommihirvonen.exifnotes.data.repositories.RollCounts
import com.tommihirvonen.exifnotes.util.LoadState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderMain(
        rollCounts: RollCounts = RollCounts(active = 2, archived = 1, favorites = 1),
        labels: List<Label> = emptyList(),
        rollFilterMode: RollFilterMode = RollFilterMode.Active,
        onRollFilterModeSet: (RollFilterMode) -> Unit = {},
        subtitle: String = "Active rolls",
        rolls: LoadState<List<Roll>> = LoadState.Success(emptyList()),
        selectedRolls: HashSet<Roll> = hashSetOf(),
        rollSortMode: RollSortMode = RollSortMode.Date,
        onRollClick: (Roll) -> Unit = {},
        onDelete: () -> Unit = {},
        onArchive: () -> Unit = {},
        onUnarchive: () -> Unit = {},
        onFavorite: () -> Unit = {},
        onUnfavorite: () -> Unit = {},
        onRollAction: ((Roll, RollAction) -> Unit)? = null
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                MainContent(
                    snackbarHostState = SnackbarHostState(),
                    rollCounts = rollCounts,
                    labels = labels,
                    rollFilterMode = rollFilterMode,
                    onRollFilterModeSet = onRollFilterModeSet,
                    onNavigateToMap = {},
                    onNavigateToGear = {},
                    onNavigateToLabels = {},
                    onNavigateToSettings = {},
                    subtitle = subtitle,
                    rolls = rolls,
                    selectedRolls = selectedRolls,
                    rollSortMode = rollSortMode,
                    onRollSortModeSet = {},
                    onFabClick = {},
                    onRollClick = onRollClick,
                    onRollAction = onRollAction,
                    toggleRollSelection = {},
                    toggleRollSelectionAll = {},
                    toggleRollSelectionNone = {},
                    onEdit = {},
                    onDelete = onDelete,
                    onArchive = onArchive,
                    onUnarchive = onUnarchive,
                    onFavorite = onFavorite,
                    onUnfavorite = onUnfavorite,
                    onAddLabels = {},
                    onRemoveLabels = {}
                )
            }
        }
    }

    @Test
    fun populatedRolls_displaysRollNames_andClickCallsOnRollClick() {
        val roll1 = Roll(id = 1, name = "Portra 400 Trip")
        val roll2 = Roll(id = 2, name = "HP5 Street")
        val clickedRolls = mutableListOf<Roll>()
        renderMain(
            rolls = LoadState.Success(listOf(roll1, roll2)),
            onRollClick = { clickedRolls.add(it) }
        )

        composeTestRule.onNodeWithText("Portra 400 Trip").assertIsDisplayed()
        composeTestRule.onNodeWithText("HP5 Street").assertIsDisplayed()

        composeTestRule.onNodeWithText("HP5 Street").performClick()

        assertEquals(listOf(roll2), clickedRolls)
    }

    @Test
    fun emptyListState_displaysNoRollsMessage() {
        renderMain(rolls = LoadState.Success(emptyList()))

        composeTestRule.onNodeWithText(context.getString(R.string.NoRolls))
            .assertIsDisplayed()
    }

    @Test
    fun loadingState_rendersProgressIndicator() {
        renderMain(rolls = LoadState.InProgress())

        composeTestRule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        ).assertIsDisplayed()
    }

    @Test
    fun drawerFilterSelection_invokesOnRollFilterModeSet() {
        val selectedModes = mutableListOf<RollFilterMode>()
        renderMain(
            rollFilterMode = RollFilterMode.Active,
            onRollFilterModeSet = { selectedModes.add(it) }
        )

        composeTestRule.onNodeWithTag("main_menu_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(context.getString(R.string.Archived)).performClick()

        assertEquals(listOf(RollFilterMode.Archived), selectedModes)
    }

    @Test
    fun drawerLabelFilterSelection_invokesOnRollFilterModeSetWithLabel() {
        val travelLabel = Label(id = 7, name = "Travel", rollCount = 3)
        val selectedModes = mutableListOf<RollFilterMode>()
        renderMain(
            labels = listOf(travelLabel),
            rollFilterMode = RollFilterMode.Active,
            onRollFilterModeSet = { selectedModes.add(it) }
        )

        composeTestRule.onNodeWithTag("main_menu_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Travel").performScrollTo().assertIsDisplayed().performClick()

        assertEquals(1, selectedModes.size)
        val mode = selectedModes.single() as RollFilterMode.HasLabel
        assertEquals(travelLabel, mode.label)
    }

    @Test
    fun rollOverflowUsesTheTappedRollsStateAndDispatchesItsAction() {
        val active = Roll(id = 1, name = "Active roll")
        val favorite = Roll(id = 2, name = "Archived favorite", archived = true, favorite = true)
        val actions = mutableListOf<Pair<Roll, RollAction>>()
        renderMain(
            rolls = LoadState.Success(listOf(active, favorite)),
            onRollClick = { error("Opening the overflow must not open the roll") },
            onRollAction = { roll, action -> actions.add(roll to action) }
        )
        val menu = hasContentDescription(context.getString(R.string.RollActions))

        composeTestRule.onAllNodes(menu)[1].performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.Unarchive)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.RemoveFromFavorites)).performClick()
        assertEquals(listOf(favorite to RollAction.ToggleFavorite), actions)

        composeTestRule.onAllNodes(menu)[0].performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.AddToFavorites)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.Archive)).performClick()
        assertEquals(listOf(favorite to RollAction.ToggleFavorite, active to RollAction.ToggleArchive), actions)
    }

    @Test
    fun actionMode_whenRollsSelected_triggersActionCallbacks() {
        val roll1 = Roll(id = 1, name = "Portra 400 Trip")
        val roll2 = Roll(id = 2, name = "HP5 Street")
        var deleteCount = 0
        renderMain(
            rolls = LoadState.Success(listOf(roll1, roll2)),
            selectedRolls = hashSetOf(roll1),
            onDelete = { deleteCount++ },
            onRollAction = { _, _ -> error("Roll actions are unavailable in selection mode") }
        )

        composeTestRule.onNodeWithText("1/2").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(context.getString(R.string.RollActions)).assertDoesNotExist()

        // Delete opens confirmation dialog; cancel must not delete.
        composeTestRule.onNodeWithTag("action_mode_delete_button").performClick()

        val dialogTitle = context.resources.getQuantityString(R.plurals.ConfirmRollsDelete, 1, 1)
        composeTestRule.onNodeWithText(dialogTitle).assertIsDisplayed()

        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        assertEquals(0, deleteCount)

        // Reopen and confirm delete.
        composeTestRule.onNodeWithTag("action_mode_delete_button").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()

        assertEquals(1, deleteCount)
    }

    @Test
    fun actionMode_whenOnlyFavoritesSelected_showsOnlyRemoveFromFavorites_andInvokesCallback() {
        val favorite = Roll(id = 1, name = "Favorite Roll", favorite = true)
        var unfavoriteCount = 0
        renderMain(
            rollFilterMode = RollFilterMode.Favorites,
            rolls = LoadState.Success(listOf(favorite)),
            selectedRolls = hashSetOf(favorite),
            onUnfavorite = { unfavoriteCount++ }
        )

        composeTestRule.onNodeWithTag("action_mode_more_button").performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.AddToFavorites))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.RemoveFromFavorites))
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, unfavoriteCount)
    }

    @Test
    fun actionMode_whenOnlyNonFavoritesSelected_showsOnlyAddToFavorites_andInvokesCallback() {
        val regular = Roll(id = 1, name = "Regular Roll", favorite = false)
        var favoriteCount = 0
        renderMain(
            rolls = LoadState.Success(listOf(regular)),
            selectedRolls = hashSetOf(regular),
            onFavorite = { favoriteCount++ }
        )

        composeTestRule.onNodeWithTag("action_mode_more_button").performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.RemoveFromFavorites))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.AddToFavorites))
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, favoriteCount)
    }

    @Test
    fun actionMode_whenMixedFavoriteSelection_showsBothFavoriteActions() {
        val favorite = Roll(id = 1, name = "Favorite Roll", favorite = true)
        val regular = Roll(id = 2, name = "Regular Roll", favorite = false)
        renderMain(
            rolls = LoadState.Success(listOf(favorite, regular)),
            selectedRolls = hashSetOf(favorite, regular)
        )

        composeTestRule.onNodeWithTag("action_mode_more_button").performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.AddToFavorites))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.RemoveFromFavorites))
            .assertIsDisplayed()
    }

    @Test
    fun actionMode_whenOnlyActiveSelected_showsOnlyArchive_andInvokesCallback() {
        val active = Roll(id = 1, name = "Active Roll", archived = false)
        var archiveCount = 0
        renderMain(
            rolls = LoadState.Success(listOf(active)),
            selectedRolls = hashSetOf(active),
            onArchive = { archiveCount++ }
        )

        composeTestRule.onNodeWithTag("action_mode_more_button").performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.Unarchive))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.Archive))
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, archiveCount)
    }

    @Test
    fun actionMode_whenOnlyArchivedSelected_showsOnlyUnarchive_andInvokesCallback() {
        val archived = Roll(id = 1, name = "Archived Roll", archived = true)
        var unarchiveCount = 0
        renderMain(
            rollFilterMode = RollFilterMode.Archived,
            rolls = LoadState.Success(listOf(archived)),
            selectedRolls = hashSetOf(archived),
            onUnarchive = { unarchiveCount++ }
        )

        composeTestRule.onNodeWithTag("action_mode_more_button").performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.Archive))
            .assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.Unarchive))
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, unarchiveCount)
    }

    @Test
    fun actionMode_whenMixedArchiveSelection_showsBothArchiveActions() {
        val active = Roll(id = 1, name = "Active Roll", archived = false)
        val archived = Roll(id = 2, name = "Archived Roll", archived = true)
        renderMain(
            rolls = LoadState.Success(listOf(active, archived)),
            selectedRolls = hashSetOf(active, archived)
        )

        composeTestRule.onNodeWithTag("action_mode_more_button").performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.Archive))
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.Unarchive))
            .assertIsDisplayed()
    }
}
