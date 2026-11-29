package com.nextgentool.nudgy.ui.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.testing.TestNavHostController
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test

/**
 * Paparazzi পাইলট — NudgyBottomNav-এর আসল পিক্সেল স্ক্রিনশট।
 *
 * প্রমাণিত মিসম্যাচ (ডিজাইন অডিট): সিলেক্টেড pill প্রোটোটাইপে
 * teal-soft (#E6F4F1) + teal আইকন, কিন্তু অ্যাপের মেনু বার
 * Material3 ডিফল্ট রঙে চলে (থিমে secondaryContainer /
 * surfaceContainer সেট নেই) — CI-তে এই গোল্ডেনই সেটা ধরে।
 *
 * Robolectric নয় — Paparazzi নিজের layoutlib রানটাইমে রেন্ডার
 * করে; NavController-টা TestNavHostController (আসল NavHost নয়),
 * গ্রাফে শুধু বটম-নেভের ৫টা রুট, Today সিলেক্টেড।
 */
class BottomNavSnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun bottomNav_todaySelected() {
        val navController = TestNavHostController(paparazzi.context)
        navController.navigatorProvider.addNavigator(ComposeNavigator())
        navController.graph =
            navController.createGraph(startDestination = NudgyRoute.Today.route) {
                composable(NudgyRoute.Today.route) {}
                composable(NudgyRoute.Calendar.route) {}
                composable(NudgyRoute.Chat.route) {}
                composable(NudgyRoute.Groups.route) {}
                composable(NudgyRoute.Settings.route) {}
            }
        paparazzi.snapshot {
            NudgyTheme {
                // Paparazzi 2.x কনটেন্টকে wrapped size-এ মাপে — নেভ
                // বারটা নিচে বসাতে ফ্রেমটা পূর্ণ করতে হয়।
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    NudgyBottomNav(navController = navController)
                }
            }
        }
    }
}
