package com.nextgentool.nudgy.ui.navigation

import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.testing.TestNavHostController
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 3-1 — Q7(a): the bottom nav hides while the keyboard is
 * open. The rule is a pure function ([shouldShowBottomNav]) so it is
 * unit-testable here; a live IME cannot be driven in Robolectric, so
 * the flip itself is a device-test item (spec §10.15).
 *
 * Design fix 26 (NV-2) — the Templates-back tests run under
 * Robolectric because TestNavHostController needs an Android Context;
 * the graph is a bare today -> tasks -> templates graph (no NavHost
 * composable — the back-stack ops are synchronous on the controller).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NudgyNavHostTest {

    @Test
    fun `bottom nav shows when keyboard is closed`() {
        assertTrue(shouldShowBottomNav(isImeVisible = false))
    }

    @Test
    fun `bottom nav hides when keyboard is open`() {
        assertFalse(shouldShowBottomNav(isImeVisible = true))
    }

    private fun testController(): TestNavHostController {
        val navController = TestNavHostController(ApplicationProvider.getApplicationContext())
        // The composable() graph DSL casts the provider's navigator to
        // ComposeNavigator — the test provider only ships the test
        // navigator, so register a real ComposeNavigator first.
        navController.navigatorProvider.addNavigator(ComposeNavigator())
        navController.graph = navController.createGraph(startDestination = NudgyRoute.Today.route) {
            composable(NudgyRoute.Today.route) { }
            composable(NudgyRoute.Tasks.route) { }
            composable(NudgyRoute.Templates.route) { }
        }
        return navController
    }

    // NavController.backQueue is private — read the stack through the
    // public currentBackStack StateFlow instead (navigation 2.7+).
    private fun routes(navController: TestNavHostController): List<String?> =
        navController.currentBackStack.value.map { it.destination.route }

    /**
     * Design fix 26 (NV-2) — Templates opened from Tasks: back pops
     * to that existing Tasks instance (no duplicate Tasks).
     */
    @Test
    fun `back from Templates opened from Tasks returns to the existing Tasks`() {
        val navController = testController()
        navController.navigate(NudgyRoute.Tasks.route)
        navController.navigate(NudgyRoute.Templates.route)
        assertEquals(NudgyRoute.Templates.route, navController.currentDestination?.route)

        navigateBackToTasks(navController)

        assertEquals(NudgyRoute.Tasks.route, navController.currentDestination?.route)
        assertEquals(
            listOf(NudgyRoute.Today.route, NudgyRoute.Tasks.route),
            routes(navController)
        )
        assertEquals(1, routes(navController).count { it == NudgyRoute.Tasks.route })
    }

    /**
     * Design fix 26 (NV-2) — Templates opened from Today: there is no
     * Tasks entry below, so back navigates to Tasks and the stack
     * becomes Today -> Tasks; Back from Tasks then returns to Today.
     */
    @Test
    fun `back from Templates opened from Today navigates to Tasks`() {
        val navController = testController()
        navController.navigate(NudgyRoute.Templates.route)
        assertEquals(NudgyRoute.Templates.route, navController.currentDestination?.route)

        navigateBackToTasks(navController)

        assertEquals(NudgyRoute.Tasks.route, navController.currentDestination?.route)
        assertEquals(
            listOf(NudgyRoute.Today.route, NudgyRoute.Tasks.route),
            routes(navController)
        )
        assertTrue(navController.popBackStack())
        assertEquals(NudgyRoute.Today.route, navController.currentDestination?.route)
    }
}
