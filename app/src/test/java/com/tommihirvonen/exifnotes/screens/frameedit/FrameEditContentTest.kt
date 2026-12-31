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

package com.tommihirvonen.exifnotes.screens.frameedit

import android.content.Context
import java.io.File
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.util.SnackbarMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FrameEditContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderFrameEdit(
        frame: Frame = Frame(rollId = 1, count = 7),
        lens: Lens? = null,
        lenses: List<Lens> = emptyList(),
        lensInventory: List<Lens> = lenses,
        apertureValues: List<String> = listOf("2.8", "4"),
        shutterValues: List<String> = listOf("1/60"),
        filters: List<Filter> = emptyList(),
        onSubmit: () -> Unit = {},
        onNoteChange: (String) -> Unit = {},
        onApertureChange: (String?) -> Unit = {},
        onShutterChange: (String?) -> Unit = {},
        onFocalLengthChange: (Int) -> Unit = {},
        onFiltersChange: (List<Filter>) -> Unit = {},
        isResolvingTimeZone: Boolean = false,
        onTimeZoneChange: (String?) -> Unit = {},
        onResolveTimeZone: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                FrameEditContent(
                    roll = Roll(),
                    frame = frame,
                    lens = lens,
                    apertureValues = apertureValues,
                    shutterValues = shutterValues,
                    lenses = lenses,
                    lensInventory = lensInventory,
                    filters = filters,
                    exposureCompValues = emptyList(),
                    isResolvingAddress = false,
                    isResolvingTimeZone = isResolvingTimeZone,
                    onTimeZoneChange = onTimeZoneChange,
                    onResolveTimeZone = onResolveTimeZone,
                    pictureBitmap = null,
                    pictureRotation = 0f,
                    pictureTempFileProvider = { File("") },
                    onPictureCaptureResult = {},
                    onPictureSelected = {},
                    onAddPictureToGallery = {},
                    onCountChange = {},
                    onDateChange = {},
                    onNoteChange = onNoteChange,
                    onApertureChange = onApertureChange,
                    onShutterChange = onShutterChange,
                    onLensChange = {},
                    onFiltersChange = onFiltersChange,
                    onExposureCompChange = {},
                    onNoOfExposuresChange = {},
                    onFlashChange = {},
                    onLightSourceChange = {},
                    onFocalLengthChange = onFocalLengthChange,
                    onLocationClick = {},
                    onLocationClear = {},
                    onPictureClear = {},
                    onPictureRotateRight = {},
                    onPictureRotateLeft = {},
                    onNavigateUp = {},
                    onAddFilter = {},
                    onAddAccessory = {},
                    onAddLens = {},
                    onSubmit = onSubmit,
                    snackbarMessage = SnackbarMessage()
                )
            }
        }
    }

    @Test
    fun lensPicker_showsSerialWhenTheDuplicateIsOutsideTheAvailableLenses() {
        val lens = Lens(id = 1, make = "Nikon", model = "50mm f/1.8", serialNumber = "1001")
        val duplicate = lens.copy(id = 2, serialNumber = "2002")
        renderFrameEdit(
            frame = Frame(rollId = 1, count = 7, lens = lens),
            lenses = listOf(lens),
            lensInventory = listOf(lens, duplicate)
        )

        val label = "Nikon 50mm f/1.8 (1001)"
        composeTestRule.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.onNode(hasText(label) and hasAnyAncestor(isPopup())).assertIsDisplayed()
        composeTestRule.onNodeWithText("Nikon 50mm f/1.8 (2002)").assertDoesNotExist()
    }

    @Test
    fun rendersPopulatedFrameFields_andSubmitInvokesCallback() {
        val lens = Lens(id = 3, make = "Canon", model = "XD 50mm")
        val frame = Frame(
            id = 11,
            rollId = 1,
            count = 7,
            aperture = "f/8",
            shutter = "1/125",
            note = "golden hour light",
            lens = lens
        )
        var submitCount = 0
        renderFrameEdit(
            frame = frame,
            lenses = listOf(lens),
            onSubmit = { submitCount++ }
        )

        composeTestRule.onNodeWithText("f/8").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("1/125").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("golden hour light").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Canon XD 50mm").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText(context.getString(R.string.Save)).performClick()

        assertEquals(1, submitCount)
    }

    @Test
    fun customApertureDialog_opensAndUpdatesAperture() {
        val apertures = mutableListOf<String?>()
        renderFrameEdit(
            onApertureChange = { apertures.add(it) }
        )

        composeTestRule.onNodeWithTag("edit_aperture_button").performScrollTo().performClick()
        // Confirm is disabled until a valid numeric value has been entered.
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).assertIsNotEnabled()

        composeTestRule.onNodeWithTag("custom_aperture_input")
            .performTextInput("2.8")
        composeTestRule.onNodeWithText(context.getString(R.string.OK))
            .assertIsEnabled()
            .performClick()

        assertEquals(listOf("2.8"), apertures)
    }

    @Test
    fun customShutterDialog_opensAndUpdatesShutter() {
        val shutters = mutableListOf<String?>()
        renderFrameEdit(
            onShutterChange = { shutters.add(it) }
        )

        composeTestRule.onNodeWithTag("edit_shutter_button")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("custom_shutter_input")
            .performTextInput("1/125")
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()

        assertEquals(listOf("1/125"), shutters)
    }

    @Test
    fun focalLengthDialog_opensAndUpdatesFocalLength() {
        val frame = Frame(rollId = 1, count = 7, focalLength = 50)
        val focalLengths = mutableListOf<Int>()
        renderFrameEdit(
            frame = frame,
            onFocalLengthChange = { focalLengths.add(it) }
        )

        composeTestRule.onNodeWithText("50").performScrollTo().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.ChooseFocalLength))
            .assertIsDisplayed()

        composeTestRule.onNodeWithText("+1").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()

        assertEquals(listOf(51), focalLengths)
    }

    @Test
    fun filtersMultiChoiceDialog_updatesSelectedFilters() {
        val selectedFilter = Filter(id = 1, make = "B+W", model = "UV")
        val unselectedFilter = Filter(id = 2, make = "Hoya", model = "ND8")
        val frame = Frame(rollId = 1, count = 7, filters = listOf(selectedFilter))
        val filterChanges = mutableListOf<List<Filter>>()
        renderFrameEdit(
            frame = frame,
            filters = listOf(selectedFilter, unselectedFilter),
            onFiltersChange = { filterChanges.add(it) }
        )

        // The optical filters dropdown button shows the currently selected filters.
        composeTestRule.onNodeWithText("-B+W UV").performScrollTo().performClick()
        // Toggle the unselected filter on.
        composeTestRule.onNodeWithText("Hoya ND8").performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()

        // onConfirm merges the (accessory-free) selection back into frame.filters.
        assertEquals(1, filterChanges.size)
        assertEquals(setOf(selectedFilter, unselectedFilter), filterChanges.single().toSet())
    }

    @Test
    fun noteInput_invokesOnNoteChange() {
        val notes = mutableListOf<String>()
        renderFrameEdit(
            frame = Frame(rollId = 1, count = 7, note = "old note"),
            onNoteChange = { notes.add(it) }
        )

        composeTestRule.onNodeWithText("old note")
            .performScrollTo()
            .performTextReplacement("new note")

        assertEquals(listOf("new note"), notes)
    }

    @Test
    fun saveButton_remainsEnabledWhileResolvingTimeZone() {
        renderFrameEdit(
            frame = Frame(rollId = 1, count = 7, timeZoneId = "UTC", utcOffsetSeconds = 0),
            isResolvingTimeZone = true
        )

        composeTestRule.onNodeWithText(context.getString(R.string.Save)).assertIsEnabled()
        composeTestRule.onNodeWithTag("resolve_timezone_button").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("clear_timezone_button").performScrollTo().assertIsEnabled()
    }

    @Test
    fun timeZonePicker_searchesAndSelectsZone() {
        val changes = mutableListOf<String?>()
        renderFrameEdit(
            frame = Frame(rollId = 1, count = 7, timeZoneId = "UTC", utcOffsetSeconds = 0),
            onTimeZoneChange = { changes.add(it) }
        )

        composeTestRule.onNodeWithTag("timezone_field").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("timezone_search_input").performTextInput("Helsinki")
        composeTestRule.onNodeWithText("Europe/Helsinki").performClick()

        assertEquals(listOf("Europe/Helsinki"), changes)
    }

    @Test
    fun clearTimeZoneButton_clearsTimeZone() {
        val changes = mutableListOf<String?>()
        renderFrameEdit(
            frame = Frame(rollId = 1, count = 7, timeZoneId = "UTC", utcOffsetSeconds = 0),
            onTimeZoneChange = { changes.add(it) }
        )

        composeTestRule.onNodeWithTag("clear_timezone_button").performScrollTo().performClick()

        assertEquals(listOf(null), changes)
    }
}
