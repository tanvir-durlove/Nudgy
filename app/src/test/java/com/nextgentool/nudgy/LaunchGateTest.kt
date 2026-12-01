package com.nextgentool.nudgy

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Design fix 10 (SI-8) — the first-run launch order is Onboarding
 * BEFORE Sign in (the prototype order: scr-onboarding comes before
 * scr-signin). resolveLaunchGate is a pure function so the order is
 * pinned here without launching the Activity.
 */
class LaunchGateTest {

    private fun gate(
        showSplash: Boolean = false,
        appLockEnabled: Boolean = false,
        unlocked: Boolean = true,
        userSignedIn: Boolean = false,
        hasSeenOnboarding: Boolean = false
    ) = resolveLaunchGate(
        showSplash = showSplash,
        appLockEnabled = appLockEnabled,
        unlocked = unlocked,
        userSignedIn = userSignedIn,
        hasSeenOnboarding = hasSeenOnboarding
    )

    @Test
    fun `fresh install sees onboarding before sign-in`() {
        assertEquals(LaunchGate.ONBOARDING, gate())
    }

    @Test
    fun `onboarding seen and signed out goes straight to sign-in`() {
        assertEquals(
            LaunchGate.SIGN_IN,
            gate(hasSeenOnboarding = true, userSignedIn = false)
        )
    }

    @Test
    fun `onboarding seen and signed in goes straight to the app`() {
        assertEquals(
            LaunchGate.APP,
            gate(hasSeenOnboarding = true, userSignedIn = true)
        )
    }

    @Test
    fun `signed in but onboarding pending still shows onboarding first`() {
        // A first run interrupted after sign-in under the old order:
        // the tutorial is still owed before the app.
        assertEquals(
            LaunchGate.ONBOARDING,
            gate(hasSeenOnboarding = false, userSignedIn = true)
        )
    }

    @Test
    fun `splash sits above every gate`() {
        assertEquals(
            LaunchGate.SPLASH,
            gate(showSplash = true, appLockEnabled = true, unlocked = false)
        )
    }

    @Test
    fun `app lock sits above onboarding and sign-in`() {
        assertEquals(
            LaunchGate.APP_LOCK,
            gate(appLockEnabled = true, unlocked = false)
        )
        assertEquals(
            LaunchGate.ONBOARDING,
            gate(appLockEnabled = true, unlocked = true)
        )
    }
}
