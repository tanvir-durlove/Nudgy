package com.nextgentool.nudgy.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Remote Config freshness: the fetch interval is 5 minutes on every
 * build (device tests run the release APK, so a debug-only interval
 * would never apply where flag flips are verified), and a realtime
 * publish updates the running app's configState through the same
 * publishValues path the listener uses after activate().
 *
 * No FirebaseApp is initialized here, so construction exercises the
 * unavailable-Firebase path: defaults apply, fetchCompleted is true,
 * and nothing blocks on the network.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NudgyRemoteConfigTest {

    @Test
    fun `minimum fetch interval is 5 minutes`() {
        assertEquals(300L, NudgyRemoteConfig.MINIMUM_FETCH_INTERVAL_SECONDS)
    }

    @Test
    fun `defaults keep chat_engine_v2 and ads off`() {
        val remoteConfig = NudgyRemoteConfig()

        val values = remoteConfig.configState.value
        assertFalse(values.chatEngineV2)
        assertFalse(values.adsEnabled)
        assertFalse(values.llmCentralEnabled)
        assertTrue(remoteConfig.fetchCompleted.value)
    }

    @Test
    fun `default ad unit ids are empty - never Google test ids`() {
        // A pending/failed fetch must load nothing in production:
        // the defaults carry no unit id at all, so there is no
        // test-id fallback for the feeds to trip over. Debug builds
        // get the test ids from AdsDebugOverride instead.
        val values = RemoteConfigValues()
        assertEquals("", values.adInterstitialUnitId)
        assertEquals("", values.adRewardedUnitId)
    }

    @Test
    fun `realtime publish flips configState on and back off`() {
        val remoteConfig = NudgyRemoteConfig()
        assertFalse(remoteConfig.configState.value.chatEngineV2)

        // What the realtime listener does after activate() succeeds:
        // publish the freshly read values into configState.
        remoteConfig.publishValues(
            remoteConfig.configState.value.copy(chatEngineV2 = true)
        )
        assertTrue(remoteConfig.configState.value.chatEngineV2)

        // Rollback publish: the flag must turn back off in the same
        // running app, no restart involved.
        remoteConfig.publishValues(
            remoteConfig.configState.value.copy(chatEngineV2 = false)
        )
        assertFalse(remoteConfig.configState.value.chatEngineV2)
    }

    @Test
    fun `realtime publish propagates other parameters too`() {
        val remoteConfig = NudgyRemoteConfig()

        remoteConfig.publishValues(
            RemoteConfigValues(
                adsEnabled = true,
                adFrequencyTasks = 3L,
                chatFreeTurnsPerDay = 7L,
                chatEngineV2 = true,
                geminiModelVersion = "gemini-3.5-flash-lite"
            )
        )

        val values = remoteConfig.configState.value
        assertTrue(values.adsEnabled)
        assertEquals(3L, values.adFrequencyTasks)
        assertEquals(7L, values.chatFreeTurnsPerDay)
        assertTrue(values.chatEngineV2)
    }
}
