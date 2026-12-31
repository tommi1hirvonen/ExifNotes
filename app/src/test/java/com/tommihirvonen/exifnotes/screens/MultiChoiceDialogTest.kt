/*
 * Exif Notes
 * Copyright (C) 2026  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MultiChoiceDialogTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun updatesRowOrderWhenOnlyTheSortKeysChange() {
        val selected = mapOf(1 to false, 2 to true)
        val names = mutableStateOf(mapOf(1 to "Nikon F3 (2001)", 2 to "Nikon F3 (1001)"))
        composeTestRule.setContent {
            val currentNames = names.value
            MaterialTheme {
                MultiChoiceDialog(
                    initialItems = selected,
                    itemText = { currentNames.getValue(it) },
                    sortItemsBy = { currentNames.getValue(it) },
                    onDismiss = {},
                    onConfirm = {}
                )
            }
        }

        fun top(label: String) = composeTestRule.onNodeWithText(label).getUnclippedBoundsInRoot().top

        assertTrue(top("Nikon F3 (1001)") < top("Nikon F3 (2001)"))

        composeTestRule.runOnIdle {
            names.value = mapOf(1 to "Nikon F3 (2001)", 2 to "Nikon F3 (3001)")
        }

        assertTrue(top("Nikon F3 (2001)") < top("Nikon F3 (3001)"))
    }
}
