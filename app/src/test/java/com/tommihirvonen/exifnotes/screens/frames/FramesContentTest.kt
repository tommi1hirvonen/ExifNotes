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

package com.tommihirvonen.exifnotes.screens.frames

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.FrameSortMode
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.util.LoadState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FramesContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderFrames(
        roll: Roll = Roll(name = "Test roll"),
        frames: LoadState<List<Frame>> = LoadState.Success(emptyList()),
        selectedFrames: HashSet<Frame> = hashSetOf(),
        sortMode: FrameSortMode = FrameSortMode.FrameCount,
        onFrameClick: (Frame) -> Unit = {},
        onFabClick: () -> Unit = {},
        toggleFrameSelection: (Frame) -> Unit = {},
        toggleFrameSelectionAll: () -> Unit = {},
        toggleFrameSelectionNone: () -> Unit = {},
        onDelete: () -> Unit = {},
        onEdit: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                FramesContent(
                    roll = roll,
                    frames = frames,
                    selectedFrames = selectedFrames,
                    sortMode = sortMode,
                    onFrameClick = onFrameClick,
                    onFabClick = onFabClick,
                    toggleFrameSelection = toggleFrameSelection,
                    toggleFrameSelectionAll = toggleFrameSelectionAll,
                    toggleFrameSelectionNone = toggleFrameSelectionNone,
                    onSortModeChange = {},
                    onRollShare = {},
                    onRollExport = {},
                    onNavigateToMap = {},
                    onEditRoll = {},
                    onNavigateUp = {},
                    onToggleFavorite = {},
                    onEditLabels = {},
                    onDelete = onDelete,
                    onEdit = onEdit,
                    onCopy = {},
                    snackbarHostState = SnackbarHostState()
                )
            }
        }
    }

    @Test
    fun emptyListState_rendersWithoutCrashing_andFabCallsCallback() {
        var fabClicks = 0
        renderFrames(
            frames = LoadState.Success(emptyList()),
            onFabClick = { fabClicks++ }
        )

        composeTestRule.onNodeWithText(context.getString(R.string.NoFrames))
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("frames_fab").performClick()

        assertEquals(1, fabClicks)
    }

    @Test
    fun loadingState_rendersProgressIndicator() {
        renderFrames(frames = LoadState.InProgress())

        composeTestRule.onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        ).assertIsDisplayed()
    }

    @Test
    fun populatedList_displaysFrames_andClickCallsOnFrameClick() {
        val frame1 = Frame(
            rollId = 1,
            id = 10,
            count = 1,
            shutter = "1/250",
            aperture = "2.8",
            note = "morning light",
            lens = Lens(make = "Canon", model = "FD 28mm")
        )
        val frame2 = Frame(
            rollId = 1,
            id = 20,
            count = 2,
            shutter = "1/1000",
            aperture = "1.8",
            note = "street portrait",
            lens = Lens(make = "Nikon", model = "50mm")
        )
        val clickedFrames = mutableListOf<Frame>()
        renderFrames(
            frames = LoadState.Success(listOf(frame1, frame2)),
            onFrameClick = { clickedFrames.add(it) }
        )

        composeTestRule.onNodeWithText("Canon FD 28mm").assertIsDisplayed()
        composeTestRule.onNodeWithText("Nikon 50mm").assertIsDisplayed()
        composeTestRule.onAllNodesWithContentDescription(context.getString(R.string.FrameActions))
            .assertCountEquals(2)

        composeTestRule.onNodeWithText("street portrait").performClick()

        assertEquals(listOf(frame2), clickedFrames)
    }

    @Test
    fun actionMode_whenFramesSelected_showsSelectionCount_andClearCallsToggleNone() {
        val frame1 = Frame(rollId = 1, id = 10, count = 1, note = "first")
        val frame2 = Frame(rollId = 1, id = 20, count = 2, note = "second")
        var clearCount = 0
        renderFrames(
            frames = LoadState.Success(listOf(frame1, frame2)),
            selectedFrames = hashSetOf(frame1),
            toggleFrameSelectionNone = { clearCount++ }
        )

        composeTestRule.onNodeWithText("1/2").assertIsDisplayed()
        composeTestRule.onAllNodesWithContentDescription(context.getString(R.string.FrameActions))
            .assertCountEquals(0)

        composeTestRule.onNodeWithTag("action_mode_close_button").performClick()

        assertEquals(1, clearCount)
    }

    @Test
    fun actionMode_editAndDeleteFlow_invokesCallbacks() {
        val frame1 = Frame(rollId = 1, id = 10, count = 1, note = "first")
        val frame2 = Frame(rollId = 1, id = 20, count = 2, note = "second")
        var editCount = 0
        var deleteCount = 0
        renderFrames(
            frames = LoadState.Success(listOf(frame1, frame2)),
            selectedFrames = hashSetOf(frame1),
            onEdit = { editCount++ },
            onDelete = { deleteCount++ }
        )

        // Edit triggers callback directly.
        composeTestRule.onNodeWithTag("action_mode_edit_button").performClick()
        assertEquals(1, editCount)

        // Delete opens confirmation dialog; cancel must not delete.
        composeTestRule.onNodeWithTag("action_mode_delete_button").performClick()
        composeTestRule.onNodeWithText(
            context.resources.getQuantityString(R.plurals.ConfirmFramesDelete, 1, 1)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        assertEquals(0, deleteCount)

        // Reopen and confirm delete.
        composeTestRule.onNodeWithTag("action_mode_delete_button").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()
        assertEquals(1, deleteCount)
    }
}
