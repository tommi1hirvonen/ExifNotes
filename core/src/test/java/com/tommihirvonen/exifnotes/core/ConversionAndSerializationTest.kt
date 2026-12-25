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

import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.FilmProcess
import com.tommihirvonen.exifnotes.core.entities.FilmStockFilterMode
import com.tommihirvonen.exifnotes.core.entities.FilmType
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.PartialIncrement
import com.tommihirvonen.exifnotes.core.serializers.LatLngSerializer
import com.tommihirvonen.exifnotes.core.serializers.LocalDateTimeSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversionAndSerializationTest {
    @Test
    fun persisted_enum_values_round_trip_and_unknown_values_use_documented_defaults() {
        Format.entries.forEach { assertEquals(it, Format.from(it.ordinal)) }
        FilmType.entries.forEach { assertEquals(it, FilmType.from(it.ordinal)) }
        FilmProcess.entries.forEach { assertEquals(it, FilmProcess.from(it.ordinal)) }
        LightSource.entries.forEach { assertEquals(it, LightSource.from(it.ordinal)) }
        AttachmentType.entries.forEach { assertEquals(it, AttachmentType.from(it.ordinal)) }
        Increment.entries.forEach { assertEquals(it, Increment.from(it.ordinal)) }
        PartialIncrement.entries.forEach { assertEquals(it, PartialIncrement.from(it.ordinal)) }
        FilmStockFilterMode.entries.forEach { assertEquals(it, FilmStockFilterMode.from(it.ordinal)) }

        assertEquals(Format.MM35, Format.from(-1))
        assertEquals(Format.MM35, Format.from(Format.entries.size))
        assertEquals(FilmType.Unknown, FilmType.from(99))
        assertEquals(FilmProcess.Unknown, FilmProcess.from(-1))
        assertEquals(LightSource.Unknown, LightSource.from(99))
        assertEquals(AttachmentType.Filter, AttachmentType.from(-1))
        assertEquals(Increment.Third, Increment.from(99))
        assertEquals(PartialIncrement.Third, PartialIncrement.from(-1))
        assertEquals(FilmStockFilterMode.All, FilmStockFilterMode.from(99))
    }

    @Test
    fun date_coordinate_and_decimal_helpers_handle_fixed_values_and_invalid_input() {
        val date = LocalDateTime.of(2024, 2, 3, 4, 5)
        assertEquals(date, localDateTimeOrNull("2024-02-03 04:05"))
        assertEquals(LocalDateTime.of(2024, 2, 3, 4, 5), localDateTimeOrNull("2024-2-3 4:05"))
        assertNull(localDateTimeOrNull("not a date"))
        assertEquals(LocalDateTime.of(1970, 1, 1, 0, 0), localDateTimeOrNull(0L))
        assertEquals("2024-02-03 04:05", date.sortableDateTime)

        assertEquals(LatLng(35.25, -120.5), latLngOrNull("35.25 -120.5"))
        assertEquals(LatLng(35.25, -120.5), latLngOrNull("35,25 -120,5"))
        assertNull(latLngOrNull("35.25"))
        assertNull(latLngOrNull("not-a-coordinate -120.5"))

        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val point = LatLng(35.25, -120.5)
            assertEquals("35.25 -120.5", point.decimalString)
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun date_and_coordinate_serializers_emit_stable_json_and_round_trip() {
        val date = LocalDateTime.of(2024, 2, 3, 4, 5, 6)
        val dateJson = Json.encodeToString(LocalDateTimeSerializer, date)
        assertEquals("\"2024-02-03T04:05:06\"", dateJson)
        assertEquals(date, Json.decodeFromString(LocalDateTimeSerializer, dateJson))

        val point = LatLng(35.25, -120.5)
        val pointJson = Json.encodeToString(LatLngSerializer, point)
        assertEquals("{\"latitude\":35.25,\"longitude\":-120.5}", pointJson)
        assertEquals(point, Json.decodeFromString(LatLngSerializer, pointJson))
    }

    @Test
    fun epoch_millis_conversion_is_utc_independent_of_local_timezone() {
        val expected = LocalDateTime.of(2024, 2, 3, 4, 5)
        assertEquals(expected, localDateTimeOrNull(Instant.parse("2024-02-03T04:05:00Z").toEpochMilli()))
    }
}
