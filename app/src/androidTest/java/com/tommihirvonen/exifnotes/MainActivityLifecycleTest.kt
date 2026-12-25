package com.tommihirvonen.exifnotes

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tommihirvonen.exifnotes.di.location.LocationService
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Lifecycle and permission-denied smoke tests for [MainActivity].
 *
 * Intentionally does NOT apply `GrantPermissionRule` so the permission-denied path can be
 * exercised when location permissions are revoked or not yet granted.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLifecycleTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun hasLocationPermission(): Boolean {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    private fun dismissSystemPermissionDialogIfShown() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val agreeText = context.getString(R.string.Agree)
        val cancelText = context.getString(R.string.Cancel)

        if (!hasLocationPermission()) {
            // Give the system permission dialog a brief moment to appear on top of MainActivity,
            // then dismiss it as denied.
            Thread.sleep(1_000)
            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK").close()
            composeRule.waitForIdle()
        }

        // Wait for either the main screen or an in-app startup dialog. If a second permission
        // dialog (e.g. POST_NOTIFICATIONS) is still on top, wait will handle it once dismissed.
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("main_menu_button")).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(agreeText).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(cancelText).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun dismissStartupDialogsIfShown() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val agreeText = context.getString(R.string.Agree)
        val cancelText = context.getString(R.string.Cancel)

        dismissSystemPermissionDialogIfShown()

        if (composeRule.onAllNodesWithText(agreeText).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText(agreeText).performClick()
            composeRule.waitForIdle()
        }
        if (composeRule.onAllNodesWithText(cancelText).fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText(cancelText).performClick()
            composeRule.waitForIdle()
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("main_fab")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun recreateMainActivityPreservesMainScreen() {
        dismissStartupDialogsIfShown()

        composeRule.onNodeWithTag("main_menu_button").assertIsDisplayed()
        composeRule.onNodeWithTag("main_fab").assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("main_fab")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("main_menu_button").assertIsDisplayed()
        composeRule.onNodeWithTag("main_fab").assertIsDisplayed()
    }

    @Test
    fun openMapAndLocationServiceFailGracefullyWithoutCrash() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val mapText = context.getString(R.string.Map)
        val locationDenied = !hasLocationPermission()

        dismissStartupDialogsIfShown()

        // Verify LocationService does not throw SecurityException when called directly.
        val locationService = LocationService(context)
        locationService.startLocationUpdates()
        val latch = CountDownLatch(1)
        var receivedLocation: android.location.Location? = null
        locationService.requestLastLocationUpdate { location ->
            receivedLocation = location
            latch.countDown()
        }
        if (locationDenied) {
            assertTrue("Expected requestLastLocationUpdate callback", latch.await(5, TimeUnit.SECONDS))
            assertNull("Expected null location when permissions are denied", receivedLocation)
        }
        locationService.stopLocationUpdates()

        // Navigate to the map screen from the drawer and verify no SecurityException crash.
        composeRule.onNodeWithTag("main_menu_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(mapText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(mapText).performClick()

        // Verify MainActivity remains alive and responsive after entering the map screen.
        composeRule.waitForIdle()
        assertTrue(!composeRule.activity.isFinishing && !composeRule.activity.isDestroyed)
    }
}
