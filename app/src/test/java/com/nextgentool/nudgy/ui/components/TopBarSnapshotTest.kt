package com.nextgentool.nudgy.ui.components

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test

/**
 * Design fix 1 — the prototype's persistent app bar, pixel-verified.
 *
 * Proven mismatch (design audit): the prototype's app bar (logo +
 * "Nudgy" + "Synced" pill + search icon) existed on no screen in the
 * app. This golden pins the app bar in its default (online) state.
 *
 * Paparazzi, not Robolectric — it renders in Paparazzi's own layoutlib
 * runtime. The bar takes its online state as a plain parameter, so no
 * network observation is involved here.
 */
class TopBarSnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun topBar_online() {
        paparazzi.snapshot {
            NudgyTheme {
                NudgyTopBar(isOnline = true, onSearchClick = {})
            }
        }
    }
}
