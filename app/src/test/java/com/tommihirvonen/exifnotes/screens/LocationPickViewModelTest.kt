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

import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.MapType
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.di.geocoder.GeocoderRequestBuilder
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.di.location.PlacesAutocompleteGateway
import com.google.android.libraries.places.api.model.AutocompletePrediction
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsRequest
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast
import android.os.Looper
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocationPickViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private val httpClients = mutableListOf<HttpClient>()

    @Before
    fun setUp() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(application)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        httpClients.forEach { it.close() }
        httpClients.clear()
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
            LocationService(application),
            FakePlacesGateway()
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384))

        assertEquals(LatLng(60.1699, 24.9384), viewModel.location.value)
        assertEquals("Helsinki, Finland", viewModel.address.value)
        assertNull(viewModel.errorText.value)
        assertFalse(viewModel.isLoadingAddress.value)
    }

    @Test
    fun notFoundResponseClearsOldAddressAndPublishesError() = runBlocking {
        val client = geocoderClient("""{"results":[]}""")
        val viewModel = LocationPickViewModel(
            Frame(rollId = 1, formattedAddress = "Old address"),
            application,
            GeocoderRequestBuilder(client, "key"),
            LocationService(application),
            FakePlacesGateway()
        )

        viewModel.setLocation(LatLng(0.0, 0.0))

        assertEquals(LatLng(0.0, 0.0), viewModel.location.value)
        assertNull(viewModel.address.value)
        assertEquals(application.getString(com.tommihirvonen.exifnotes.R.string.AddressNotFound),
            viewModel.errorText.value)
        assertFalse(viewModel.isLoadingAddress.value)
    }

    @Test
    fun setLocationHandlesGeocoderServerError() = runBlocking {
        val client = geocoderClient("Server Error", HttpStatusCode.InternalServerError)
        val viewModel = LocationPickViewModel(
            null,
            application,
            GeocoderRequestBuilder(client, "key"),
            LocationService(application),
            FakePlacesGateway()
        )

        viewModel.setLocation(LatLng(60.1699, 24.9384))

        assertEquals(LatLng(60.1699, 24.9384), viewModel.location.value)
        assertNull(viewModel.address.value)
        assertEquals(
            application.getString(com.tommihirvonen.exifnotes.R.string.ErrorGettingAddress),
            viewModel.errorText.value
        )
        assertFalse(viewModel.isLoadingAddress.value)
    }

    @Test
    fun mapAndSearchExpansionStateChangesStayLocal() {
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null,
            application,
            GeocoderRequestBuilder(client, "key"),
            LocationService(application),
            FakePlacesGateway()
        )

        viewModel.setMapType(MapType.TERRAIN)
        viewModel.onToggleExpanded()
        viewModel.onToggleExpanded()
        viewModel.onSearchTextChange("", null)

        assertEquals(MapType.TERRAIN, viewModel.mapType.value)
        assertFalse(viewModel.searchExpanded.value)
        assertEquals("", viewModel.searchText.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
    }

    @Test
    fun autocompleteQueryIsDebouncedAndPublishesGatewayResponse() {
        val gateway = FakePlacesGateway()
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null, application, GeocoderRequestBuilder(client, "key"),
            LocationService(application), gateway
        )

        viewModel.onSearchTextChange("Hels", null)
        viewModel.onSearchTextChange("Helsinki", null)
        shadowOf(Looper.getMainLooper()).idleFor(349, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(0, gateway.requests)
        shadowOf(Looper.getMainLooper()).idleFor(1, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(1, gateway.requests)
        assertEquals("Helsinki", viewModel.searchText.value)
        assertEquals("Helsinki", gateway.lastRequest?.query)
        assertNotNull(gateway.lastRequest?.sessionToken)

        val prediction = AutocompletePrediction.builder("helsinki-id")
            .setPrimaryText("Helsinki")
            .build()
        gateway.onSuccess!!(listOf(prediction))
        assertEquals(listOf(prediction), viewModel.suggestions.value)
        assertFalse(viewModel.isQueryingSuggestions.value)
    }

    @Test
    fun lateAutocompleteSuccessDoesNotOverwriteNewerQueryOrSuggestions() {
        val gateway = FakePlacesGateway()
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null, application, GeocoderRequestBuilder(client, "key"),
            LocationService(application), gateway
        )

        viewModel.onSearchTextChange("first", null)
        shadowOf(Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        val oldSuccess = gateway.onSuccess!!

        viewModel.onSearchTextChange("second", null)
        val firstPrediction = AutocompletePrediction.builder("first-id")
            .setPrimaryText("First Result")
            .build()
        oldSuccess(listOf(firstPrediction))

        assertTrue(viewModel.isQueryingSuggestions.value)
        assertEquals("second", viewModel.searchText.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
    }

    @Test
    fun clearingSearchTextCancelsPendingQueriesAndClearsSuggestions() {
        val gateway = FakePlacesGateway()
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null, application, GeocoderRequestBuilder(client, "key"),
            LocationService(application), gateway
        )

        viewModel.onSearchTextChange("query", null)
        shadowOf(Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        val oldSuccess = gateway.onSuccess!!

        viewModel.onSearchTextChange("", null)
        assertFalse(viewModel.isQueryingSuggestions.value)
        assertTrue(viewModel.suggestions.value.isEmpty())

        val prediction = AutocompletePrediction.builder("stale-id")
            .setPrimaryText("Stale")
            .build()
        oldSuccess(listOf(prediction))

        assertFalse(viewModel.isQueryingSuggestions.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
    }

    @Test
    fun autocompleteApiExceptionShowsToastWhereasGenericExceptionDoesNot() {
        ShadowToast.reset()
        val gateway = FakePlacesGateway()
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null, application, GeocoderRequestBuilder(client, "key"),
            LocationService(application), gateway
        )

        viewModel.onSearchTextChange("error_query", null)
        shadowOf(Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        val apiException = ApiException(Status(CommonStatusCodes.ERROR, "Not Found"))
        gateway.onFailure!!(apiException)

        assertFalse(viewModel.isQueryingSuggestions.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
        val toast = ShadowToast.getTextOfLatestToast()
        assertTrue("Toast should contain error status code", toast.contains("Place not found: 13"))

        ShadowToast.reset()
        viewModel.onSearchTextChange("generic_error", null)
        shadowOf(Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        gateway.onFailure!!(IOException("network error"))

        assertFalse(viewModel.isQueryingSuggestions.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
        assertNull("Non-ApiException should not show toast", ShadowToast.getLatestToast())
    }

    @Test
    fun lateAutocompleteFailureDoesNotClearLoadingForNewerQuery() {
        val gateway = FakePlacesGateway()
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null, application, GeocoderRequestBuilder(client, "key"),
            LocationService(application), gateway
        )

        viewModel.onSearchTextChange("first", null)
        shadowOf(Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        val oldFailure = gateway.onFailure!!
        viewModel.onSearchTextChange("second", null)
        oldFailure(IOException("old request failed"))

        assertTrue(viewModel.isQueryingSuggestions.value)
        assertEquals("second", viewModel.searchText.value)
    }

    @Test
    fun autocompleteFailureClearsLoadingAndSuggestions() {
        val gateway = FakePlacesGateway()
        val client = geocoderClient(successResponse)
        val viewModel = LocationPickViewModel(
            null, application, GeocoderRequestBuilder(client, "key"),
            LocationService(application), gateway
        )

        viewModel.onSearchTextChange("missing", null)
        shadowOf(Looper.getMainLooper()).idleFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)
        gateway.onFailure!!(IOException("service unavailable"))

        assertFalse(viewModel.isQueryingSuggestions.value)
        assertTrue(viewModel.suggestions.value.isEmpty())
    }

    private class FakePlacesGateway : PlacesAutocompleteGateway {
        var requests = 0
        var lastRequest: FindAutocompletePredictionsRequest? = null
        var onSuccess: ((List<AutocompletePrediction>) -> Unit)? = null
        var onFailure: ((Exception) -> Unit)? = null
        override fun find(
            request: FindAutocompletePredictionsRequest,
            onSuccess: (List<AutocompletePrediction>) -> Unit,
            onFailure: (Exception) -> Unit
        ) {
            requests++
            this.lastRequest = request
            this.onSuccess = onSuccess
            this.onFailure = onFailure
        }
    }

    private fun geocoderClient(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK
    ): HttpClient = HttpClient(MockEngine {
        respond(
            body,
            status,
            headersOf("Content-Type", ContentType.Application.Json.toString())
        )
    }).also { httpClients += it }

    private companion object {
        const val successResponse = """{"results":[{"formatted_address":"Helsinki, Finland","geometry":{"location":{"lat":60.1699,"lng":24.9384}}}]}"""
    }
}
