/*
 * Exif Notes
 * Copyright (C) 2026  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.util

import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Lens
import org.junit.Assert.assertEquals
import org.junit.Test

class GearDisplayNameTest {
    @Test
    fun cameraLabelIncludesSerialWhenTheDuplicateIsOutsideTheAvailableCameras() {
        val camera = Camera(id = 1, make = "Nikon", model = "F3", serialNumber = "1001")
        val duplicate = camera.copy(id = 2, serialNumber = "2001")

        assertEquals(
            listOf(camera to "Nikon F3 (1001)"),
            listOf(camera).mapNonUniqueToNameWithSerial(inventory = listOf(camera, duplicate))
        )
    }

    @Test
    fun duplicateCamerasOnlyShowNonBlankSerials() {
        val camera = Camera(id = 1, make = "Nikon", model = "F3", serialNumber = "1001")
        val cameras = listOf(camera, camera.copy(id = 2, serialNumber = " "), camera.copy(id = 3, serialNumber = null))

        assertEquals(
            listOf("Nikon F3 (1001)", "Nikon F3", "Nikon F3"),
            cameras.mapNonUniqueToNameWithSerial().map { it.second }
        )
    }

    @Test
    fun duplicateLensesOnlyShowNonBlankSerials() {
        val lens = Lens(id = 1, make = "Nikon", model = "50mm f/1.8", serialNumber = "2001")
        val lenses = listOf(lens, lens.copy(id = 2, serialNumber = " "), lens.copy(id = 3, serialNumber = null))

        assertEquals(
            listOf("Nikon 50mm f/1.8 (2001)", "Nikon 50mm f/1.8", "Nikon 50mm f/1.8"),
            lenses.mapNonUniqueToNameWithSerial().map { it.second }
        )
    }
}
