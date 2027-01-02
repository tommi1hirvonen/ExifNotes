package com.tommihirvonen.exifnotes

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OrphanedFrameEditorNavigationTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun recoveryKeepsFramesWhenBackAlreadyDismissedOrphan() {
        val navController = openOrphanedEditor(dismissBeforeRecovery = true)

        composeRule.runOnIdle {
            assertEquals("frames", navController.currentDestination?.route)
        }
    }

    @Test
    fun recoveryDismissesOrphanWhenItIsStillCurrent() {
        val navController = openOrphanedEditor(dismissBeforeRecovery = false)

        composeRule.runOnIdle {
            assertEquals("frames", navController.currentDestination?.route)
        }
    }

    private fun openOrphanedEditor(dismissBeforeRecovery: Boolean): NavHostController {
        lateinit var navController: NavHostController
        composeRule.setContent {
            navController = rememberNavController()
            NavHost(navController, startDestination = "main") {
                composable("main") {}
                composable("frames") {}
                composable("frameLensEdit") { entry ->
                    DismissOrphanedEditor(navController, entry)
                    if (dismissBeforeRecovery) {
                        SideEffect {
                            // Simulate Back after composition queues the recovery.
                            if (navController.currentBackStackEntry === entry) {
                                navController.popBackStack()
                            }
                        }
                    }
                }
            }
        }
        composeRule.runOnIdle { navController.navigate("frames") }
        composeRule.runOnIdle { navController.navigate("frameLensEdit") }
        return navController
    }
}
