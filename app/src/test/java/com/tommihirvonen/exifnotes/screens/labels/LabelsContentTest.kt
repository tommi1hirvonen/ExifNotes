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

package com.tommihirvonen.exifnotes.screens.labels

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LabelsContentTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context =
        InstrumentationRegistry.getInstrumentation().targetContext

    private fun renderLabels(
        labels: List<Label>,
        onDeleteLabel: (Label) -> Unit = {},
        onEditLabel: (Label?) -> Unit = {},
        onNavigateUp: () -> Unit = {}
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                LabelsContent(
                    labels = labels,
                    onDeleteLabel = onDeleteLabel,
                    onEditLabel = onEditLabel,
                    onNavigateUp = onNavigateUp
                )
            }
        }
    }

    @Test
    fun displaysLabelsWithRollCounts_andFabInvokesNewLabel() {
        val labelA = Label(id = 1, name = "label alpha", rollCount = 1)
        val labelB = Label(id = 2, name = "label beta", rollCount = 7)
        var editInvoked = false
        var editedLabel: Label? = Label(id = -1)
        renderLabels(
            labels = listOf(labelA, labelB),
            onEditLabel = { label ->
                editInvoked = true
                editedLabel = label
            }
        )

        composeTestRule.onNodeWithText(labelA.name).assertIsDisplayed()
        composeTestRule.onNodeWithText(labelB.name).assertIsDisplayed()
        // Roll counts are rendered via the RollsAmount plural resource.
        composeTestRule.onNodeWithText(
            context.resources.getQuantityString(R.plurals.RollsAmount, 1, 1)
        ).assertIsDisplayed()
        composeTestRule.onNodeWithText(
            context.resources.getQuantityString(R.plurals.RollsAmount, 7, 7)
        ).assertIsDisplayed()

        // The ExtendedFloatingActionButton's text child is not exposed in the merged tree,
        // so match it in the unmerged tree; the click still lands on the clickable FAB.
        composeTestRule.onNodeWithText(
            context.getString(R.string.NewLabel),
            useUnmergedTree = true
        ).performClick()

        assertTrue(editInvoked)
        assertNull(editedLabel)
    }

    @Test
    fun deleteFlow_cancelDoesNotDelete_confirmInvokesCallback() {
        val label = Label(id = 42, name = "delete me", rollCount = 3)
        val deleted = mutableListOf<Label>()
        renderLabels(
            labels = listOf(label),
            onDeleteLabel = { deleted.add(it) }
        )

        // Open the delete confirmation dialog via the icon-only delete button.
        composeTestRule.onAllNodes(hasTestTag("delete_label_button"))[0].performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.DeleteLabel))
            .assertIsDisplayed()

        // Cancel must not delete.
        composeTestRule.onNodeWithText(context.getString(R.string.Cancel)).performClick()
        assertTrue(deleted.isEmpty())

        // Reopen the dialog and confirm.
        composeTestRule.onAllNodes(hasTestTag("delete_label_button"))[0].performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.Yes)).performClick()

        assertEquals(listOf(label), deleted)
    }
}