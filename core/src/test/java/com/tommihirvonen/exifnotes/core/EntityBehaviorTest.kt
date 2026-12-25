/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.core

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.FrameSortMode
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.RollSortMode
import com.tommihirvonen.exifnotes.core.entities.accessories
import com.tommihirvonen.exifnotes.core.entities.effectiveAperture
import com.tommihirvonen.exifnotes.core.entities.effectiveFocalLength
import com.tommihirvonen.exifnotes.core.entities.effectiveLensModel
import com.tommihirvonen.exifnotes.core.entities.opticalFilters
import com.tommihirvonen.exifnotes.core.entities.sorted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntityBehaviorTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun frame_combines_converter_and_extension_factors_and_handles_missing_values() {
        val uv = Filter(make = "Hoya", model = "UV")
        val teleconverter = Filter(type = AttachmentType.Teleconverter, factor = 2.0)
        val reducer = Filter(type = AttachmentType.FocalReducer, factor = 0.5)
        val tube = Filter(type = AttachmentType.ExtensionTube, factor = 25.0)
        val frame = Frame(
            rollId = 1,
            focalLength = 100,
            aperture = "2.0",
            lens = Lens(model = "Prime"),
            filters = listOf(uv, teleconverter, reducer, tube)
        )

        assertEquals(listOf(uv), frame.opticalFilters)
        assertEquals(listOf(teleconverter, reducer, tube), frame.accessories)
        assertEquals(100.0, frame.effectiveFocalLength, 0.000001)
        assertEquals(2.5, frame.effectiveAperture!!, 0.000001)
        assertEquals(0.0, frame.copy(focalLength = 0).effectiveFocalLength, 0.0)
        assertNull(frame.copy(aperture = "unknown").effectiveAperture)
        assertNull(frame.copy(focalLength = 0).effectiveAperture)
        assertNull(frame.copy(lens = null).effectiveLensModel)
    }

    @Test
    fun roll_sort_modes_handle_numeric_names_dates_cameras_and_ties() {
        val cameraA = Camera(make = "Canon", model = "A-1")
        val cameraB = Camera(make = "Nikon", model = "FM2")
        val base = LocalDateTime.of(2024, 1, 1, 12, 0)
        val rolls = listOf(
            Roll(id = 1, name = "2 second", date = base, camera = cameraB),
            Roll(id = 2, name = "10 first", date = base.minusDays(1), camera = cameraA),
            Roll(id = 3, name = "Alpha", date = base.plusDays(1), camera = cameraA),
            Roll(id = 4, name = "2 first", date = base, camera = cameraB),
            Roll(id = 5, name = null, date = base.minusDays(2))
        )

        assertEquals(listOf(3L, 1L, 4L, 2L, 5L), rolls.sorted(RollSortMode.Date).map { it.id })
        assertEquals(listOf(4L, 1L, 2L, 5L, 3L), rolls.sorted(RollSortMode.Name).map { it.id })
        assertEquals(listOf(5L, 3L, 2L, 1L, 4L), rolls.sorted(RollSortMode.Camera).map { it.id })
    }

    @Test
    fun frame_sort_modes_order_counts_dates_apertures_shutters_and_lenses() {
        val base = LocalDateTime.of(2024, 1, 1, 10, 0)
        val earlyInstant = Frame(id = 1, rollId = 1, count = 1, date = base.plusHours(1), utcOffsetSeconds = 7200)
        val laterInstant = Frame(id = 2, rollId = 1, count = 3, date = base, utcOffsetSeconds = 0)
        val middle = Frame(
            id = 3, rollId = 1, count = 2, date = base, utcOffsetSeconds = 0,
            aperture = "4.0", shutter = "1/125", lens = Lens(make = "Nikon", model = "50mm")
        )
        val fastAndWide = Frame(
            id = 4, rollId = 1, count = 4, date = base, utcOffsetSeconds = 0,
            aperture = "2.8", shutter = "1/500", lens = Lens(make = "Canon", model = "35mm")
        )
        val frames = listOf(middle, earlyInstant, fastAndWide, laterInstant)

        assertEquals(listOf(4L, 2L, 3L, 1L), frames.sorted(context, FrameSortMode.FrameCount).map { it.id })
        assertEquals(listOf(3L, 4L, 2L, 1L), frames.sorted(context, FrameSortMode.Date).map { it.id })
        assertEquals(listOf(1L, 2L, 4L, 3L), frames.sorted(context, FrameSortMode.FStop).map { it.id })
        assertEquals(listOf(4L, 3L, 1L, 2L), frames.sorted(context, FrameSortMode.ShutterSpeed).map { it.id })
        assertEquals(listOf(1L, 2L, 4L, 3L), frames.sorted(context, FrameSortMode.Lens).map { it.id })
    }

    @Test
    fun camera_and_lens_report_fixed_lens_and_sorted_custom_aperture_values() {
        val camera = Camera(lens = Lens(model = "Built-in"))
        val interchangeable = Camera()
        val lens = Lens(
            minAperture = "8",
            maxAperture = "2.8",
            customApertureValues = listOf(3.0f, 6.5f)
        )

        assertTrue(camera.isFixedLens)
        assertFalse(interchangeable.isFixedLens)
        assertTrue(interchangeable.isNotFixedLens)
        assertTrue(Camera(make = "Canon", model = "A-1").compareTo(Lens(make = "Nikon", model = "FM2")) < 0)
        val shutterChoices = Camera(minShutter = "1/1000", maxShutter = "1/60").shutterSpeedValues(context)
        assertTrue(shutterChoices.contains("1/1000"))
        assertTrue(shutterChoices.contains("1/60"))
        assertTrue(shutterChoices.contains("B"))
        assertFalse(shutterChoices.contains("30\""))
        val apertureValues = lens.apertureValues(context).toList()
        assertEquals(
            listOf("2.8", "3.0", "3.2", "3.5", "4.0", "4.5", "5.0", "5.6", "6.3", "6.5", "6.7", "7.1", "8"),
            apertureValues.filter { it.toFloatOrNull() != null }
        )
        assertNull(apertureValues.first().toFloatOrNull())
    }
}
