package com.nextgentool.nudgy.ui.components

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * i18n PR-1 — locks the shared locale-aware formats to the EN
 * shapes the existing screen tests pin ("45 min" / "1h 30m" /
 * "2h 0m" standard, "0m" / "30m" / "1h 50m" / "2h" compact).
 * The values are captured into plain vars so a failure prints the
 * actual rendered strings, not just "node not found".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalizedFormatsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `standard durations match the locked EN shapes`() {
        var results: List<String> = emptyList()
        composeRule.setContent {
            results = listOf(
                formatMinutesLocalized(0),
                formatMinutesLocalized(25),
                formatMinutesLocalized(45),
                formatMinutesLocalized(50),
                formatMinutesLocalized(60),
                formatMinutesLocalized(90),
                formatMinutesLocalized(110),
                formatMinutesLocalized(120),
                formatMinutesLocalized(180),
                formatMinutesLocalized(380),
                formatMinutesLocalized(680)
            )
        }
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                "0 min", "25 min", "45 min", "50 min", "1h 0m", "1h 30m",
                "1h 50m", "2h 0m", "3h 0m", "6h 20m", "11h 20m"
            ),
            results
        )
    }

    @Test
    fun `compact durations match the locked EN shapes`() {
        var results: List<String> = emptyList()
        composeRule.setContent {
            results = listOf(
                formatMinutesCompactLocalized(0),
                formatMinutesCompactLocalized(30),
                formatMinutesCompactLocalized(60),
                formatMinutesCompactLocalized(110),
                formatMinutesCompactLocalized(120)
            )
        }
        composeRule.waitForIdle()
        assertEquals(
            listOf("0m", "30m", "1h", "1h 50m", "2h"),
            results
        )
    }

    @Test
    fun `streak labels match the locked EN shapes`() {
        var results: List<String> = emptyList()
        composeRule.setContent {
            results = listOf(
                streakDaysLabel(0),
                streakDaysLabel(1),
                streakDaysLabel(2),
                streakDaysLabel(12)
            )
        }
        composeRule.waitForIdle()
        assertEquals(listOf("0 days", "1 day", "2 days", "12 days"), results)
    }

    @Test
    fun `time-budget suffix keeps its leading space without literal quotes`() {
        // plan_time_budget_of_max is stored quoted (" of 8h max") so
        // aapt preserves the leading space; the quotes themselves
        // must not survive into the rendered string.
        val context: Context = ApplicationProvider.getApplicationContext()
        assertEquals(" of 8h max", context.getString(R.string.plan_time_budget_of_max))
    }
}
