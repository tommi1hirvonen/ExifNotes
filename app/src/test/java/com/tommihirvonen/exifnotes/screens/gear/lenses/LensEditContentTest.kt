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

package com.tommihirvonen.exifnotes.screens.gear.lenses

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.Lens
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LensEditContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderLensEdit(
        title: String = "Edit lens",
        isFixedLens: Boolean = false,
        lens: Lens = Lens(
            id = 1,
            make = "Canon",
            model = "FD 28mm f/2.8",
            serialNumber = "12345",
            minFocalLength = 28,
            maxFocalLength = 28,
            apertureIncrements = Increment.Third,
            minAperture = "22",
            maxAperture = "2.8"
        ),
        apertureValues: List<String> = emptyList(),
        makeError: Boolean = false,
        modelError: Boolean = false,
        apertureRangeError: String = "",
        minFocalLengthError: String = "",
        maxFocalLengthError: String = "",
        onMakeChange: (String) -> Unit = {},
        onModelChange: (String) -> Unit = {},
        onSerialNumberChange: (String) -> Unit = {},
        onThreadSizeChange: (Double?) -> Unit = {},
        onApertureIncrementsChange: (Increment) -> Unit = {},
        onSetMaxAperture: (String) -> Unit = {},
        onSetMinAperture: (String) -> Unit = {},
        onClearApertureRange: () -> Unit = {},
        onSetMinFocalLength: (String) -> Unit = {},
        onSetMaxFocalLength: (String) -> Unit = {},
        onSetCustomApertureValues: (List<Float>) -> Unit = {},
        onNavigateUp: () -> Unit = {},
        onSubmit: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                LensEditContent(
                    title = title,
                    isFixedLens = isFixedLens,
                    lens = lens,
                    apertureValues = apertureValues,
                    makeError = makeError,
                    modelError = modelError,
                    apertureRangeError = apertureRangeError,
                    minFocalLengthError = minFocalLengthError,
                    maxFocalLengthError = maxFocalLengthError,
                    onMakeChange = onMakeChange,
                    onModelChange = onModelChange,
                    onSerialNumberChange = onSerialNumberChange,
                    onThreadSizeChange = onThreadSizeChange,
                    onApertureIncrementsChange = onApertureIncrementsChange,
                    onSetMaxAperture = onSetMaxAperture,
                    onSetMinAperture = onSetMinAperture,
                    onClearApertureRange = onClearApertureRange,
                    onSetMinFocalLength = onSetMinFocalLength,
                    onSetMaxFocalLength = onSetMaxFocalLength,
                    onSetCustomApertureValues = onSetCustomApertureValues,
                    onNavigateUp = onNavigateUp,
                    onSubmit = onSubmit
                )
            }
        }
    }

    @Test
    fun validationErrorsAndSubmit_workAsExpected() {
        val makeChanges = mutableListOf<String>()
        val modelChanges = mutableListOf<String>()
        var submitCount = 0
        val rangeError = "Invalid aperture range"
        renderLensEdit(
            lens = Lens(
                id = 1,
                make = "Canon",
                model = "FD 50mm f/1.4",
                minFocalLength = 50,
                maxFocalLength = 50
            ),
            makeError = true,
            modelError = true,
            apertureRangeError = rangeError,
            onMakeChange = { makeChanges.add(it) },
            onModelChange = { modelChanges.add(it) },
            onSubmit = { submitCount++ }
        )

        val makeField = composeTestRule.onNodeWithText("Canon")
        makeField.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        makeField.performTextReplacement("Nikon")
        assertEquals(listOf("Nikon"), makeChanges)

        val modelField = composeTestRule.onNodeWithText("FD 50mm f/1.4")
        modelField.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        modelField.performTextReplacement("50mm f/1.8")
        assertEquals(listOf("50mm f/1.8"), modelChanges)

        composeTestRule.onNodeWithText(rangeError)
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithText(context.getString(R.string.Save))
            .performClick()
        assertEquals(1, submitCount)
    }

    @Test
    fun threadSize_acceptsFractionalMillimetersAndCanBeCleared() {
        val changes = mutableListOf<Double?>()
        renderLensEdit(lens = Lens(threadSize = 52.0), onThreadSizeChange = { changes.add(it) })

        val field = composeTestRule.onNodeWithText(context.getString(R.string.ThreadSize))
        field.performScrollTo().performTextReplacement("0")
        field.performTextReplacement("-52")
        field.performTextReplacement("40,5")
        field.performTextReplacement("")
        assertEquals(listOf(40.5, null), changes)
    }

    @Test
    fun selectMatchingThreadSizes_preservesManualLinksAndAllowsChangesBeforeConfirming() {
        val lens = Lens(threadSize = 40.5, filterIds = hashSetOf(1L))
        val filters = listOf(
            Filter(id = 1, make = "Hoya", model = "ND", threadSize = 52.0),
            Filter(id = 2, make = "Hoya", model = "ND", threadSize = 40.5),
            Filter(id = 3, make = "Hoya", model = "UV", threadSize = 40.5),
            Filter(id = 4, make = "Hoya", model = "Red"),
            Filter(id = 5, make = "Hoya", model = "UV", threadSize = 58.0),
            Filter(id = 6, make = "Nikon", model = "Hood", type = AttachmentType.Accessory, threadSize = 40.5)
        )
        var selected = emptyList<Filter>()
        composeTestRule.setContent {
            SelectCompatibleFiltersDialogContent(lens, filters, onDismiss = {}, onConfirm = { selected = it })
        }

        composeTestRule.onNodeWithText(context.getString(R.string.SelectMatchingThreadSizes)).performClick()
        assertEquals(emptyList<Filter>(), selected)
        composeTestRule.onNodeWithText("Hoya UV · Ø40.5 mm").performScrollTo().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.OK)).performClick()
        assertEquals(setOf(1L, 2L), selected.map(Filter::id).toSet())
    }

    @Test
    fun unknownThreadSizes_doNotMatch() {
        composeTestRule.setContent {
            SelectCompatibleFiltersDialogContent(Lens(), listOf(Filter()), onDismiss = {}, onConfirm = {})
        }

        composeTestRule.onNodeWithText(context.getString(R.string.SelectMatchingThreadSizes)).assertDoesNotExist()
    }

    @Test
    fun customApertureDialog_addsValueAndInvokesCallback() {
        var updatedValues: List<Float>? = null
        renderLensEdit(
            lens = Lens(
                id = 1,
                make = "Canon",
                model = "FD 28mm f/2.8",
                customApertureValues = listOf(2.8f)
            ),
            onSetCustomApertureValues = { updatedValues = it }
        )

        composeTestRule.onNodeWithTag("add_custom_aperture_value_button")
            .performScrollTo()
            .performClick()

        composeTestRule.onNodeWithText(context.getString(R.string.EnterCustomerApertureValue))
            .assertIsDisplayed()

        composeTestRule.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .performTextInput("4.5")

        composeTestRule.onNodeWithText(context.getString(R.string.Add))
            .assertIsEnabled()
            .performClick()

        assertEquals(listOf(2.8f, 4.5f), updatedValues)
    }

    @Test
    fun fixedLens_allowsOptionalMakeModelAndSerialNumber() {
        var serialNumber = ""
        renderLensEdit(
            title = context.getString(R.string.FixedLens),
            isFixedLens = true,
            lens = Lens(),
            onSerialNumberChange = { serialNumber = it }
        )

        composeTestRule.onNodeWithText(context.getString(R.string.Required)).assertDoesNotExist()
        composeTestRule.onNodeWithText(context.getString(R.string.FixedLensNameHint)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.Make)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.Model)).assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.SerialNumber)).performTextReplacement("12345")
        assertEquals("12345", serialNumber)
        composeTestRule.onNodeWithText(context.getString(R.string.ThreadSize)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText(context.getString(R.string.ApertureIncrements))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun interchangeableLens_stillRequiresMakeAndModel() {
        renderLensEdit()

        composeTestRule.onAllNodesWithText(context.getString(R.string.Required)).assertCountEquals(2)
        composeTestRule.onNodeWithText(context.getString(R.string.FixedLensNameHint)).assertDoesNotExist()
    }
}
