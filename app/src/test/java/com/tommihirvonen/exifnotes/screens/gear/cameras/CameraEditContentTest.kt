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

package com.tommihirvonen.exifnotes.screens.gear.cameras

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.PartialIncrement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CameraEditContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderCameraEdit(
        isNewCamera: Boolean = false,
        camera: Camera = Camera(id = 1, make = "Canon", model = "A-1"),
        shutterValues: List<String> = emptyList(),
        fixedLensSummary: String = "",
        makeError: Boolean = false,
        modelError: Boolean = false,
        shutterRangeError: String = "",
        onMakeChange: (String) -> Unit = {},
        onModelChange: (String) -> Unit = {},
        onSerialNumberChange: (String) -> Unit = {},
        onShutterIncrementsChange: (Increment) -> Unit = {},
        onSetMaxShutter: (String) -> Unit = {},
        onSetMinShutter: (String) -> Unit = {},
        onClearShutterRange: () -> Unit = {},
        onSetExposureCompIncrements: (PartialIncrement) -> Unit = {},
        onSetFormat: (Format) -> Unit = {},
        onNavigateUp: () -> Unit = {},
        onEditFixedLens: () -> Unit = {},
        onClearFixedLens: () -> Unit = {},
        onSubmit: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                CameraEditContent(
                    isNewCamera = isNewCamera,
                    camera = camera,
                    shutterValues = shutterValues,
                    fixedLensSummary = fixedLensSummary,
                    makeError = makeError,
                    modelError = modelError,
                    shutterRangeError = shutterRangeError,
                    onMakeChange = onMakeChange,
                    onModelChange = onModelChange,
                    onSerialNumberChange = onSerialNumberChange,
                    onShutterIncrementsChange = onShutterIncrementsChange,
                    onSetMaxShutter = onSetMaxShutter,
                    onSetMinShutter = onSetMinShutter,
                    onClearShutterRange = onClearShutterRange,
                    onSetExposureCompIncrements = onSetExposureCompIncrements,
                    onSetFormat = onSetFormat,
                    onNavigateUp = onNavigateUp,
                    onEditFixedLens = onEditFixedLens,
                    onClearFixedLens = onClearFixedLens,
                    onSubmit = onSubmit
                )
            }
        }
    }

    @Test
    fun makeAndModelInputs_validationErrors_andSubmit() {
        val makeChanges = mutableListOf<String>()
        val modelChanges = mutableListOf<String>()
        var submitCount = 0
        renderCameraEdit(
            isNewCamera = false,
            camera = Camera(id = 1, make = "Canon", model = "A-1"),
            makeError = true,
            modelError = true,
            onMakeChange = { makeChanges.add(it) },
            onModelChange = { modelChanges.add(it) },
            onSubmit = { submitCount++ }
        )

        composeTestRule.onNodeWithText(context.getString(R.string.EditCamera))
            .assertIsDisplayed()

        val makeField = composeTestRule.onNodeWithText("Canon")
        makeField.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        makeField.performTextReplacement("Nikon")
        assertEquals(listOf("Nikon"), makeChanges)

        val modelField = composeTestRule.onNodeWithText("A-1")
        modelField.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        modelField.performTextReplacement("F3")
        assertEquals(listOf("F3"), modelChanges)

        composeTestRule.onNodeWithText(context.getString(R.string.Save)).performClick()
        assertEquals(1, submitCount)
    }

    @Test
    fun fixedLensSection_editAndClearCallbacks() {
        var editCount = 0
        var clearCount = 0
        val summary = "35mm f/2.8"
        renderCameraEdit(
            camera = Camera(id = 1, make = "Olympus", model = "XA"),
            fixedLensSummary = summary,
            onEditFixedLens = { editCount++ },
            onClearFixedLens = { clearCount++ }
        )

        composeTestRule.onNodeWithText(summary)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        composeTestRule.onNodeWithTag("clear_fixed_lens_button")
            .performScrollTo()
            .performClick()

        assertEquals(1, editCount)
        assertEquals(1, clearCount)
    }
}
