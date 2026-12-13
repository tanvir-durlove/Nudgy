package com.nextgentool.nudgy.ui.navigation

import androidx.navigation.NavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Sprint 3-1 — Q7(a): the bottom nav hides while the keyboard is
 * open. The rule is a pure function ([shouldShowBottomNav]) so it is
 * unit-testable here; a live IME cannot be driven in Robolectric, so
 * the flip itself is a device-test item (spec §10.15).
 *
 * Design fix 26 (NV-2) — the Templates-back helper is tested against
 * a mocked NavController, NOT a real TestNavHostController. The real
 * controller was tried first (runs 1227–1229): driving it under
 * Robolectric poisoned the shared test JVM — every CalendarDragTest
 * after it failed with AppNotIdleException, each burning its 60s idle
 * timeout until the 10-minute step timeout killed the run — while the
 * same suite passed when the controller was never driven (run 1227,
 * compile failure). The helper's logic is pure back-stack branching,
 * so the mock proves exactly what matters: which pop/navigate calls
 * it makes in each case.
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

    /**
     * Design fix 26 (NV-2) — Templates opened from Tasks: Tasks is
     * already below, so back pops to that existing instance — no
     * navigate() call, no extra pop, no duplicate Tasks.
     */
    @Test
    fun `back from Templates opened from Tasks pops to the existing Tasks`() {
        val navController = Mockito.mock(NavController::class.java)
        Mockito.`when`(navController.popBackStack(NudgyRoute.Tasks.route, false))
            .thenReturn(true)

        navigateBackToTasks(navController)

        Mockito.verify(navController).popBackStack(NudgyRoute.Tasks.route, false)
        // navigate(route) has defaulted navOptions/extras params, so
        // the never() check needs a matcher for all three arguments —
        // one anyString() alone throws InvalidUseOfMatchersException.
        Mockito.verify(navController, Mockito.never()).navigate(
            Mockito.anyString(), Mockito.isNull(), Mockito.isNull()
        )
        Mockito.verify(navController, Mockito.never()).popBackStack()
    }

    /**
     * Design fix 26 (NV-2) — Templates opened from Today: there is no
     * Tasks entry below, so back drops Templates first and then
     * navigates to Tasks (in that order — a plain navigate() would
     * leave Templates under Tasks, and Back from Tasks would land on
     * Templates again).
     */
    @Test
    fun `back from Templates opened from Today navigates to Tasks`() {
        val navController = Mockito.mock(NavController::class.java)
        Mockito.`when`(navController.popBackStack(NudgyRoute.Tasks.route, false))
            .thenReturn(false)

        navigateBackToTasks(navController)

        val inOrder = Mockito.inOrder(navController)
        inOrder.verify(navController).popBackStack(NudgyRoute.Tasks.route, false)
        inOrder.verify(navController).popBackStack()
        inOrder.verify(navController).navigate(NudgyRoute.Tasks.route)
    }

    /**
     * Design Batch 8a (D3) — selected-tab mapping: prototype navMap
     * verbatim + WeeklyReview -> Today. Every route in
     * NudgyRoute.all maps to one of the four tabs (the centre Chat
     * entry is never a selected tab).
     */
    @Test
    fun `navSelectedRoute maps every route to its tab`() {
        val expected = mapOf(
            NudgyRoute.Today to NudgyRoute.Today,
            NudgyRoute.Plan to NudgyRoute.Today,
            NudgyRoute.Tasks to NudgyRoute.Today,
            NudgyRoute.Templates to NudgyRoute.Today,
            NudgyRoute.Stats to NudgyRoute.Today,
            NudgyRoute.Focus to NudgyRoute.Today,
            NudgyRoute.Matrix to NudgyRoute.Today,
            NudgyRoute.Search to NudgyRoute.Today,
            NudgyRoute.Widget to NudgyRoute.Today,
            NudgyRoute.Chat to NudgyRoute.Today,
            NudgyRoute.WeeklyReview to NudgyRoute.Today,
            NudgyRoute.Calendar to NudgyRoute.Calendar,
            NudgyRoute.Groups to NudgyRoute.Groups,
            NudgyRoute.Settings to NudgyRoute.Settings,
            NudgyRoute.PrivacyPolicy to NudgyRoute.Settings
        )
        expected.forEach { (route, tab) ->
            assertEquals("$route", tab, navSelectedRoute(route))
        }
        // No route in `all` is left unmapped, and Chat (the centre
        // FAB) is never the selected tab.
        NudgyRoute.all.forEach { route ->
            assertEquals(true, navSelectedRoute(route) != NudgyRoute.Chat)
        }
    }

    /**
     * Device findings 2026-12-13 (item 2) — Home tap from a route
     * that reads Today-selected (Plan here; Tasks/Stats/Chat/...
     * share the mapping) pops back to Today instead of no-oping.
     */
    @Test
    fun `home tap from Plan pops to Today`() {
        val navController = Mockito.mock(NavController::class.java)
        Mockito.`when`(navController.popBackStack(NudgyRoute.Today.route, false))
            .thenReturn(true)

        onTabClick(navController, NudgyRoute.Plan, NudgyRoute.Today)

        Mockito.verify(navController).popBackStack(NudgyRoute.Today.route, false)
        Mockito.verify(navController, Mockito.never()).navigate(
            Mockito.anyString(), Mockito.isNull(), Mockito.isNull()
        )
    }

    /** Item 2 — Privacy reads Settings-selected; Settings tap pops to it. */
    @Test
    fun `settings tap from Privacy pops to Settings`() {
        val navController = Mockito.mock(NavController::class.java)
        Mockito.`when`(navController.popBackStack(NudgyRoute.Settings.route, false))
            .thenReturn(true)

        onTabClick(navController, NudgyRoute.PrivacyPolicy, NudgyRoute.Settings)

        Mockito.verify(navController).popBackStack(NudgyRoute.Settings.route, false)
    }

    /** Item 2 — Groups reselection resets internal detail, no nav call. */
    @Test
    fun `groups tap while in Groups fires the reset signal only`() {
        val navController = Mockito.mock(NavController::class.java)
        var resets = 0

        onTabClick(navController, NudgyRoute.Groups, NudgyRoute.Groups) { resets++ }

        assertEquals(1, resets)
        // popBackStack(route, inclusive, saveState) — all three
        // arguments need matchers.
        Mockito.verify(navController, Mockito.never()).popBackStack(
            Mockito.anyString(), Mockito.anyBoolean(), Mockito.anyBoolean()
        )
        Mockito.verify(navController, Mockito.never()).navigate(
            Mockito.anyString(), Mockito.isNull(), Mockito.isNull()
        )
    }

    /** Item 2 — already rooted on the tapped tab: complete no-op. */
    @Test
    fun `home tap while on Today does nothing`() {
        val navController = Mockito.mock(NavController::class.java)

        onTabClick(navController, NudgyRoute.Today, NudgyRoute.Today)

        Mockito.verifyNoInteractions(navController)
    }
}
