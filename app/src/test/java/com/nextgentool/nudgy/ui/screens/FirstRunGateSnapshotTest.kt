package com.nextgentool.nudgy.ui.screens

import androidx.compose.runtime.rememberCoroutineScope
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.SignInScreen
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test

/**
 * PR-B (device findings item 7) host golden: the sign-in gate
 * rendered exactly as MainActivity renders it — inside
 * NudgyTheme. Before PR-B the gates sat outside the theme and
 * leaked M3 baseline colours/type on device (pink onboarding
 * card, Normal-weight sign-in title) while every specimen,
 * theme-wrapped by hand, stayed white. This specimen pins the
 * production host composition: centred group (P:81), 72dp logo
 * box, Black title. Onboarding slide 1 host golden already
 * exists (DesignBatch8SnapshotTest).
 */
class FirstRunGateSnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun signInGate_hostComposition() {
        val authManager = AuthManager(paparazzi.context)
        paparazzi.snapshot {
            NudgyTheme {
                SignInScreen(
                    authManager = authManager,
                    scope = rememberCoroutineScope(),
                    isLoading = false,
                    errorMessage = null,
                    onSignInSuccess = {}
                )
            }
        }
    }
}
