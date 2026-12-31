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

package com.tommihirvonen.exifnotes.screens.rolledit

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.FilmStock
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Roll
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RollEditContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderRollEdit(
        isNewRoll: Boolean = false,
        roll: Roll = Roll(id = 1, name = "Initial roll"),
        cameras: () -> List<Camera> = { emptyList() },
        pushPullValues: List<String> = listOf("-1", "0", "+1"),
        nameError: Boolean = false,
        onNameChange: (String) -> Unit = {},
        onDateChange: (LocalDateTime) -> Unit = {},
        onUnloadedChange: (LocalDateTime?) -> Unit = {},
        onDevelopedChange: (LocalDateTime?) -> Unit = {},
        onFilmStockChange: (FilmStock?) -> Unit = {},
        onCameraChange: (Camera?) -> Unit = {},
        onIsoChange: (String) -> Unit = {},
        onPushPullChange: (String) -> Unit = {},
        onFormatChange: (Format) -> Unit = {},
        onNoteChange: (String) -> Unit = {},
        onNavigateUp: () -> Unit = {},
        onEditFilmStock: (FilmStock?) -> Unit = {},
        onEditCamera: (Camera?) -> Unit = {},
        onSubmit: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                RollEditContent(
                    isNewRoll = isNewRoll,
                    roll = roll,
                    cameras = cameras(),
                    pushPullValues = pushPullValues,
                    nameError = nameError,
                    onNameChange = onNameChange,
                    onDateChange = onDateChange,
                    onUnloadedChange = onUnloadedChange,
                    onDevelopedChange = onDevelopedChange,
                    onFilmStockChange = onFilmStockChange,
                    onCameraChange = onCameraChange,
                    onIsoChange = onIsoChange,
                    onPushPullChange = onPushPullChange,
                    onFormatChange = onFormatChange,
                    onNoteChange = onNoteChange,
                    onNavigateUp = onNavigateUp,
                    onEditFilmStock = onEditFilmStock,
                    onEditCamera = onEditCamera,
                    onSubmit = onSubmit
                )
            }
        }
    }

    @Test
    fun rendersEditRoll_nameErrorShownWhenFlagged_andNameChangeInvokesCallback() {
        val nameChanges = mutableListOf<String>()
        var submitCount = 0
        renderRollEdit(
            isNewRoll = false,
            roll = Roll(id = 1, name = "Initial roll"),
            nameError = true,
            onNameChange = { nameChanges.add(it) },
            onSubmit = { submitCount++ }
        )

        composeTestRule.onNodeWithText(context.getString(R.string.EditRoll))
            .assertIsDisplayed()

        val nameField = composeTestRule.onNodeWithText("Initial roll")
        nameField.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        nameField.performTextReplacement("Updated roll")

        assertEquals(listOf("Updated roll"), nameChanges)

        composeTestRule.onNodeWithText(context.getString(R.string.Save)).performClick()
        assertEquals(1, submitCount)
    }

    @Test
    fun cameraDropdown_selectsCameraAndInvokesCallback() {
        val camera1 = Camera(
            id = 1,
            make = "Nikon",
            model = "F3",
            serialNumber = "1001"
        )
        val camera2 = Camera(
            id = 2,
            make = "Nikon",
            model = "F3",
            serialNumber = "2002"
        )
        val selectedCameras = mutableListOf<Camera?>()
        renderRollEdit(
            roll = Roll(id = 1, name = "Test roll", camera = camera1),
            cameras = { listOf(camera1, camera2) },
            onCameraChange = { selectedCameras.add(it) }
        )

        composeTestRule.onNodeWithText("Nikon F3 (1001)")
            .performScrollTo()
            .performClick()

        composeTestRule.onNodeWithText("Nikon F3 (2002)")
            .assertIsDisplayed()
            .performClick()

        assertEquals(listOf(camera2), selectedCameras)
    }

    @Test
    fun selectedCameraLabel_updatesWhenMatchingMakeAndModelIsAddedOrRemoved() {
        val camera = Camera(id = 1, make = "Nikon", model = "F3 HP", serialNumber = "1001")
        val sameDisplayName = Camera(id = 2, make = "Nikon F3", model = "HP")
        val duplicate = camera.copy(id = 3, serialNumber = null)
        val cameras = mutableStateOf(listOf(camera, sameDisplayName))
        renderRollEdit(
            roll = Roll(id = 1, name = "Test roll", camera = camera),
            cameras = { cameras.value }
        )

        composeTestRule.onNodeWithText("Nikon F3 HP").performScrollTo().assertIsDisplayed()

        composeTestRule.runOnIdle { cameras.value = cameras.value + duplicate }
        composeTestRule.onNodeWithText("Nikon F3 HP (1001)").assertIsDisplayed()

        composeTestRule.runOnIdle { cameras.value = listOf(camera, sameDisplayName) }
        composeTestRule.onNodeWithText("Nikon F3 HP").assertIsDisplayed()
    }
}
