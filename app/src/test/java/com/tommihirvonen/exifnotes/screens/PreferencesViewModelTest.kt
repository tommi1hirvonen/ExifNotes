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

import androidx.preference.PreferenceManager
import com.google.maps.android.compose.MapType
import com.tommihirvonen.exifnotes.screens.framesmap.FramesMapViewModel
import com.tommihirvonen.exifnotes.screens.location.LocationPickViewModel
import com.tommihirvonen.exifnotes.screens.settings.SettingsViewModel
import com.tommihirvonen.exifnotes.testutil.AppDatabaseFixture
import com.tommihirvonen.exifnotes.theme.Theme
import com.tommihirvonen.exifnotes.theme.ThemeViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PreferencesViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private lateinit var fixture: AppDatabaseFixture
    private val preferences by lazy { PreferenceManager.getDefaultSharedPreferences(application) }

    @Before
    fun setUp() {
        application.databaseList().forEach(application::deleteDatabase)
        preferences.edit().clear().commit()
        fixture = AppDatabaseFixture(application)
    }

    @After
    fun tearDown() {
        fixture.close()
        preferences.edit().clear().commit()
        application.databaseList().forEach(application::deleteDatabase)
    }

    @Test
    fun settingsViewModel_readsAndPersistsPreferenceChanges() {
        preferences.edit()
            .putBoolean(SettingsViewModel.KEY_GPS_UPDATE, false)
            .putString(SettingsViewModel.KEY_ARTIST_NAME, "Initial artist")
            .putString(SettingsViewModel.KEY_FILE_ENDING, ".jpeg")
            .commit()
        val viewModel = SettingsViewModel(application, fixture.database, fixture.frameRepository)

        assertFalse(viewModel.locationUpdatesEnabled.value)
        assertEquals("Initial artist", viewModel.artistName.value)
        viewModel.setArtistName("Updated artist")
        viewModel.setCopyrightInfo("Copyright 2026")
        viewModel.setExiftoolPath("/usr/bin/")
        viewModel.setPathToPictures("/Pictures")
        viewModel.setFileEnding(".tif")
        viewModel.setIgnoreWarnings(true)
        viewModel.setLocationUpdatesEnabled(true)

        assertEquals("Updated artist", viewModel.artistName.value)
        assertEquals("Copyright 2026", viewModel.copyrightInfo.value)
        assertEquals("/usr/bin/", viewModel.exiftoolPath.value)
        assertEquals("/Pictures", viewModel.pathToPictures.value)
        assertEquals(".tif", viewModel.fileEnding.value)
        assertTrue(viewModel.ignoreWarnings.value)
        assertTrue(viewModel.locationUpdatesEnabled.value)
        assertEquals("Updated artist", preferences.getString(SettingsViewModel.KEY_ARTIST_NAME, null))
        assertEquals(".tif", preferences.getString(SettingsViewModel.KEY_FILE_ENDING, null))
        assertTrue(preferences.getBoolean(SettingsViewModel.KEY_IGNORE_WARNINGS, false))
    }

    @Test
    fun settingsViewModel_acceptsTermsAndReflectsState() {
        val viewModel = SettingsViewModel(application, fixture.database, fixture.frameRepository)

        assertFalse(viewModel.termsOfUseAccepted.value)
        viewModel.acceptTermsOfUse()

        assertTrue(viewModel.termsOfUseAccepted.value)
    }

    @Test
    fun themeViewModel_mapsUnknownPreferenceToAutoAndPersistsSelection() {
        preferences.edit().putString(ThemeViewModel.KEY_APP_THEME, "unrecognized").commit()
        val viewModel = ThemeViewModel(application)
        assertEquals(Theme.Auto, viewModel.theme.value)

        viewModel.setTheme(Theme.Dark)

        assertEquals(Theme.Dark, viewModel.theme.value)
        assertEquals("DARK", preferences.getString(ThemeViewModel.KEY_APP_THEME, null))
    }

    @Test
    fun framesMapViewModel_persistsMapTypeAndFallsBackForUnknownValue() {
        preferences.edit().putInt(LocationPickViewModel.KEY_MAP_TYPE, Int.MAX_VALUE).commit()
        val viewModel = FramesMapViewModel(application)
        assertEquals(MapType.NORMAL, viewModel.mapType.value)

        viewModel.setMapType(MapType.SATELLITE)

        assertEquals(MapType.SATELLITE, viewModel.mapType.value)
        assertEquals(MapType.SATELLITE.ordinal,
            preferences.getInt(LocationPickViewModel.KEY_MAP_TYPE, MapType.NORMAL.value))
    }
}
