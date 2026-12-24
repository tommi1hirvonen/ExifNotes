/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.tommihirvonen.exifnotes.di.location

import com.google.android.gms.maps.model.LatLng
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class TimeZoneServiceTest {
    private val httpClients = mutableListOf<HttpClient>()

    @After
    fun tearDown() {
        httpClients.forEach { it.close() }
        httpClients.clear()
    }
    @Test
    fun blankApiKey_returnsNullWithoutRequest() = runBlocking {
        var requests = 0
        val client = mockClient(okResponse) { requests++ }
        val service = TimeZoneService(client, " \t ")

        assertNull(service.getTimeZone(validLocation, date))
        assertEquals(0, requests)
    }

    @Test
    fun invalidCoordinates_returnNullWithoutRequest() = runBlocking {
        var requests = 0
        val client = mockClient(okResponse) { requests++ }
        val service = TimeZoneService(client, "test-key")

        assertNull(service.getTimeZone(LatLng(Double.NaN, 24.9384), date))
        assertEquals(0, requests)
    }

    @Test
    fun successfulResponse_returnsZoneAndSendsExpectedParameters() = runBlocking {
        var requestUrl: io.ktor.http.Url? = null
        val client = createClient(MockEngine { request ->
            requestUrl = request.url
            respondOk(okResponse)
        })
        val service = TimeZoneService(client, "sample-key")

        assertEquals("Europe/Helsinki", service.getTimeZone(validLocation, date))
        val url = requireNotNull(requestUrl)
        assertEquals("https://maps.googleapis.com/maps/api/timezone/json", url.toString().substringBefore('?'))
        assertEquals("60.1699,24.9384", url.parameters["location"])
        assertEquals(date.toEpochSecond(ZoneOffset.UTC).toString(), url.parameters["timestamp"])
        assertEquals("sample-key", url.parameters["key"])
    }

    @Test
    fun nonSuccessfulHttpResponse_returnsNull() = runBlocking {
        val client = mockClient("server error", HttpStatusCode.InternalServerError)
        val service = TimeZoneService(client, "test-key")

        assertNull(service.getTimeZone(validLocation, date))
    }

    @Test
    fun unsuccessfulApiStatus_returnsNull() = runBlocking {
        val client = mockClient("""{"status":"ZERO_RESULTS","timeZoneId":"Europe/Helsinki"}""")
        val service = TimeZoneService(client, "test-key")

        assertNull(service.getTimeZone(validLocation, date))
    }

    @Test
    fun malformedResponseOrUnknownZone_returnsNull() = runBlocking {
        listOf("not json", """{"timeZoneId":"Europe/Helsinki"}""", """{"status":"OK","timeZoneId":"Not/AZone"}""")
            .forEach { body ->
                val client = mockClient(body)
                val service = TimeZoneService(client, "test-key")

                assertNull(service.getTimeZone(validLocation, date))
            }
    }

    @Test
    fun requestTimingOut_returnsNull() = runBlocking {
        val client = createClient(MockEngine {
            delay(500)
            respondOk(okResponse)
        })
        val service = TimeZoneService(client, "test-key", timeout = 50.milliseconds)

        assertNull(service.getTimeZone(validLocation, date))
    }

    @Test
    fun cancellation_isPropagated() {
        val client = createClient(MockEngine { throw CancellationException("request cancelled") })
        val service = TimeZoneService(client, "test-key")

        assertThrows(CancellationException::class.java) {
            runBlocking { service.getTimeZone(validLocation, date) }
        }
    }

    private fun createClient(engine: io.ktor.client.engine.HttpClientEngine): HttpClient =
        HttpClient(engine).also { httpClients += it }

    private fun mockClient(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        onRequest: () -> Unit = {}
    ): HttpClient = createClient(MockEngine {
        onRequest()
        respond(
            content = body,
            status = status,
            headers = headersOf("Content-Type", ContentType.Application.Json.toString())
        )
    })

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondOk(body: String) = respond(
        content = body,
        status = HttpStatusCode.OK,
        headers = headersOf("Content-Type", ContentType.Application.Json.toString())
    )

    private companion object {
        val validLocation = LatLng(60.1699, 24.9384)
        val date = LocalDateTime.of(2024, 6, 7, 8, 9)
        const val okResponse = """{"status":"OK","timeZoneId":"Europe/Helsinki","rawOffset":7200}"""
    }
}
