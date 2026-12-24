/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.screens

import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.MapType
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.di.geocoder.GeocoderRequestBuilder
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.screens.location.LocationPickViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocationPickViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    @Before
    fun setUp() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
            .edit().clear().commit()
    }

    @Test
    fun setLocationUpdatesAddressAndLocationFromGeocoderResponse() = runBlocking {
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null,
            application,
            GeocoderRequestBuilder(client, "key"),
            LocationService(application)
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384))

        assertEquals(LatLng(60.1699, 24.9384), viewModel.location.value)
        assertEquals("Helsinki, Finland", viewModel.address.value)
        assertNull(viewModel.errorText.value)
        assertFalse(viewModel.isLoadingAddress.value)
        client.close()
    }

    @Test
    fun notFoundResponseClearsOldAddressAndPublishesError() = runBlocking {
        val client = geocoderClient("""{"results":[]}""")
        val viewModel = LocationPickViewModel(
            Frame(rollId = 1, formattedAddress = "Old address"),
            application,
            GeocoderRequestBuilder(client, "key"),
            LocationService(application)
        )

        viewModel.setLocation(LatLng(0.0, 0.0))

        assertEquals(LatLng(0.0, 0.0), viewModel.location.value)
        assertNull(viewModel.address.value)
        assertEquals(application.getString(com.tommihirvonen.exifnotes.R.string.AddressNotFound),
            viewModel.errorText.value)
        assertFalse(viewModel.isLoadingAddress.value)
        client.close()
    }

    @Test
    fun mapAndSearchExpansionStateChangesStayLocal() {
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null,
            application,
            GeocoderRequestBuilder(client, "key"),
            LocationService(application)
        )

        viewModel.setMapType(MapType.TERRAIN)
        viewModel.onToggleExpanded()
        viewModel.onToggleExpanded()
        viewModel.onSearchTextChange("", null)

        assertEquals(MapType.TERRAIN, viewModel.mapType.value)
        assertFalse(viewModel.searchExpanded.value)
        assertEquals("", viewModel.searchText.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
        client.close()
    }

    private fun geocoderClient(body: String) = HttpClient(MockEngine {
        respond(
            body,
            HttpStatusCode.OK,
            headersOf("Content-Type", ContentType.Application.Json.toString())
        )
    })

    private companion object {
        const val successResponse = """{"results":[{"formatted_address":"Helsinki, Finland","geometry":{"location":{"lat":60.1699,"lng":24.9384}}}]}"""
    }
}
