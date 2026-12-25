package com.tommihirvonen.exifnotes

import android.Manifest
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.tommihirvonen.exifnotes.data.Database
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        GrantPermissionRule.grant(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        GrantPermissionRule.grant(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    } else {
        GrantPermissionRule.grant(
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    }

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val createdRollNames = mutableListOf<String>()

    @After
    fun tearDown() {
        if (createdRollNames.isEmpty()) return
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Database(context)
        try {
            val db = database.writableDatabase
            createdRollNames.forEach { rollName ->
                db.delete(ROLLS_TABLE, "$ROLL_NAME_COLUMN = ?", arrayOf(rollName))
            }
        } finally {
            database.close()
        }
    }

    private fun dismissStartupDialogsIfShown() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val agreeText = context.getString(R.string.Agree)
        val cancelText = context.getString(R.string.Cancel)

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("main_menu_button")).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(agreeText).fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithText(cancelText).fetchSemanticsNodes().isNotEmpty()
        }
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
    fun createRollOpenFramesAndAddFrame() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val nameLabel = context.getString(R.string.Name)
        val okText = context.getString(R.string.OK)
        val saveText = context.getString(R.string.Save)
        val rollName = "Smoke Roll ${System.currentTimeMillis()}"
        createdRollNames += rollName

        dismissStartupDialogsIfShown()
        composeRule.onNodeWithTag("main_fab").performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(nameLabel).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(nameLabel).performTextInput(rollName)
        composeRule.onNodeWithText(saveText).performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(rollName).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(rollName).assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("frames_fab")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("frames_fab").assertIsDisplayed().performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(okText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(okText).performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(saveText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(saveText).performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("1").assertIsDisplayed()

        val db = Database(context)
        try {
            val cursor = db.readableDatabase.rawQuery(
                "SELECT COUNT(*) FROM $ROLLS_TABLE WHERE $ROLL_NAME_COLUMN = ?",
                arrayOf(rollName)
            )
            cursor.use {
                assertTrue(it.moveToFirst())
                assertTrue(it.getInt(0) == 1)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun openDrawerAndNavigateToGearAndLabels() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val gearText = context.getString(R.string.Gear)
        val manageLabelsText = context.getString(R.string.ManageLabels)
        val labelsText = context.getString(R.string.Labels)
        val camerasText = context.getString(R.string.CamerasNoCap)

        dismissStartupDialogsIfShown()

        composeRule.onNodeWithTag("main_menu_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(gearText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(gearText).performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(camerasText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(camerasText).assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodes(hasTestTag("main_menu_button"))
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("main_menu_button").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(manageLabelsText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(manageLabelsText).performClick()

        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(labelsText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(labelsText).assertIsDisplayed()
    }

    private companion object {
        const val ROLLS_TABLE = "rolls"
        const val ROLL_NAME_COLUMN = "rollname"
    }
}
