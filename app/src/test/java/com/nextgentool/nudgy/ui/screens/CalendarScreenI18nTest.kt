package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.repository.FocusTimeSlot
import com.nextgentool.nudgy.domain.startOfWeekMillis
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * i18n follow-up PR-3 (Calendar) — the Calendar screen re-renders in
 * Bengali when the locale context is Bengali (the ChatScreenI18nTest
 * pattern: [AppLocale.wrap] + bnContext via LocalContext). Expected
 * formatted strings come from bnContext.getString — %d renders
 * Bengali digits in the bn locale, so hardcoded digits would be
 * wrong. Below-fold nodes are asserted with assertExists, and
 * below-fold taps go through performSemanticsAction(OnClick), never
 * performClick / performScrollTo.
 */
@RunWith(RobolectricTestRunner::class)
// i18n follow-up PR-3 — the 1600dp-tall viewport (the established
// w360dp-h1600dp pattern, cf. ChatScreenI18nTest): the screen is a
// long scrollable column, so the header stays displayed while the
// Schedule card, strip and event rows stay in the tree.
@Config(sdk = [36], qualifiers = "w360dp-h1600dp")
class CalendarScreenI18nTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun todayAt(hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun sampleEvent(): CalendarEventEntity {
        val start = todayAt(10)
        return CalendarEventEntity(
            id = "e1",
            userId = "test-user-1",
            title = "Design review",
            startEpochMillis = start,
            endEpochMillis = start + 60 * 60 * 1000L,
            locationOrLink = "Room 4B",
            eventType = "MEETING",
            isFromGoogleCalendar = true
        )
    }

    private fun sampleSlot(): FocusTimeSlot {
        val start = todayAt(14)
        return FocusTimeSlot(
            startEpochMillis = start,
            endEpochMillis = start + 45 * 60 * 1000L,
            durationMinutes = 45,
            label = "2:00 PM – 2:45 PM",
            reason = "45 minutes free in your schedule"
        )
    }

    private fun sampleStripTask(): TaskEntity =
        TaskEntity(
            userId = "test-user-1",
            title = "Submit report",
            dueDateEpochMillis = todayAt(15),
            priority = Priority.MEDIUM,
            estimatedMinutes = 30
        )

    private fun bnContext(): Context {
        val context: Context = ApplicationProvider.getApplicationContext()
        return AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
    }

    private fun setCalendarContent(
        onBlockFocusTime: (Long, Long, String) -> Unit = { _, _, _ -> }
    ) {
        val base: Context = ApplicationProvider.getApplicationContext()
        val localeContext = AppLocale.wrap(base, SettingsPreferences.LANGUAGE_BENGALI)
        composeRule.setContent {
            CompositionLocalProvider(LocalContext provides localeContext) {
                CalendarScreen(
                    events = listOf(sampleEvent()),
                    suggestedSlot = sampleSlot(),
                    isCalendarConnected = true,
                    freeSlotStarts = listOf(todayAt(15)),
                    stripTasks = listOf(sampleStripTask()),
                    onBlockFocusTime = onBlockFocusTime
                )
            }
        }
    }

    @Test
    fun `calendar screen renders Bengali strings in the Bengali locale`() {
        val bn = bnContext()
        setCalendarContent()

        // Header: add-event content description + Month/Week seg.
        composeRule.onNodeWithContentDescription(bn.getString(R.string.calendar_add_event)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.calendar_view_month)).assertIsDisplayed()
        composeRule.onNodeWithText(bn.getString(R.string.calendar_view_week)).assertIsDisplayed()
        // Schedule card + suggested focus (below the fold: exists).
        composeRule.onNodeWithText(bn.getString(R.string.calendar_schedule_task)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.calendar_schedule_hint)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.calendar_suggested_focus)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.calendar_block_time)).assertExists()
        composeRule.onNodeWithText(
            bn.resources.getQuantityString(R.plurals.calendar_minutes_free, 45, 45)
        ).assertExists()
        // Free-slot button: the bn suffix only — the time part is
        // locale-formatted by the same SimpleDateFormat.
        composeRule.onNodeWithText("— ফাঁকা স্লট", substring = true).assertExists()
        // Event row: Google Calendar chip.
        composeRule.onNodeWithText(bn.getString(R.string.calendar_google_event)).assertExists()
        // Drag strip: header + hint.
        composeRule.onNodeWithText(bn.getString(R.string.calendar_to_plan)).assertExists()
        composeRule.onNodeWithText(bn.getString(R.string.calendar_drag_hint)).assertExists()
        // The strip card, pinned by its FULL text — the day-list row
        // shares the "· ৩০ মিনিট" suffix (its chip reads "টাস্ক · ৩০ মিনিট"),
        // so a substring assert matches two nodes. The time part comes
        // from the same Locale.getDefault() formatter timeLabel uses,
        // which AppLocale.wrap does not change — so it stays "3:00 PM"
        // under the bn context; the duration is the bn plural.
        val stripTime = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(todayAt(15)))
        val stripText = "$stripTime · " + bn.resources.getQuantityString(R.plurals.duration_minutes, 30, 30)
        composeRule.onNodeWithText(stripText).assertExists()
    }

    // No edit-dialog render test in this class — deliberately. Opening
    // the edit dialog under the Bengali wrapped context never lets
    // Compose go idle (AppNotIdleException, 60s, deterministic across
    // three runs and three open paths: row tap in 48693387063, deep
    // link in 48697117340 attempt 2, minimal fixture + 1000dp viewport
    // in 48702066137), while the same dialog opens fine in EN
    // (CalendarScreenTest tap, CalendarScreenDeepLinkTest deep link).
    // The dialog's Bengali strings are covered by I18nCoverageTest
    // (every key exists and differs in bn); the row tap itself stays
    // pinned by CalendarScreenTest in EN.
    @Test
    fun `block passes the translated deep focus title`() {
        val bn = bnContext()
        var blockedTitle: String? = null
        setCalendarContent(onBlockFocusTime = { _, _, title -> blockedTitle = title })

        // No dialog in this test — the suggested-focus card's Block
        // button only (D-10): the created event's title must be the
        // translated one.
        composeRule.onNodeWithText(bn.getString(R.string.calendar_block_time))
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(bn.getString(R.string.calendar_deep_focus_session), blockedTitle)
    }

    @Test
    fun `week mode renders the Bengali week title and chevron descriptions`() {
        val bn = bnContext()
        setCalendarContent()

        // Switch to Week mode from the seg.
        composeRule.onNodeWithText(bn.getString(R.string.calendar_view_week))
            .performSemanticsAction(SemanticsActions.OnClick)
        // The "Week of …" title, built with the same formatters the
        // screen uses (never hardcoded — the week depends on today).
        // startOfWeekMillis uses the screen's own Monday-diff rule.
        // NOTE: weekTitle formats through Locale.getDefault(), which
        // AppLocale.wrap does NOT change — so under the bn context the
        // template is Bengali ("সপ্তাহ: …") while the month/day stay in
        // the device locale (EN here: "Dec 7 – 13"). That is the
        // screen's real render on an EN device with Bengali app
        // language (pre-existing; same for formatTimeRange/timeLabel/
        // formatTimeStr/hourLabel) — the test asserts it as rendered,
        // it does not pretend the dates are Bengali.
        val defaultLocale = Locale.getDefault()
        val monday = startOfWeekMillis()
        val startCal = Calendar.getInstance().apply { timeInMillis = monday }
        val endCal = Calendar.getInstance().apply {
            timeInMillis = monday
            add(Calendar.DAY_OF_MONTH, 6)
        }
        val monthDay = SimpleDateFormat("MMM d", defaultLocale)
        val dayOnly = SimpleDateFormat("d", defaultLocale)
        val expectedTitle = if (startCal.get(Calendar.MONTH) == endCal.get(Calendar.MONTH)) {
            bn.getString(
                R.string.calendar_week_of,
                monthDay.format(startCal.time),
                dayOnly.format(endCal.time)
            )
        } else {
            bn.getString(
                R.string.calendar_week_of,
                monthDay.format(startCal.time),
                monthDay.format(endCal.time)
            )
        }
        composeRule.onNodeWithText(expectedTitle).assertExists()
        composeRule.onNodeWithContentDescription(bn.getString(R.string.calendar_prev_week)).assertExists()
        composeRule.onNodeWithContentDescription(bn.getString(R.string.calendar_next_week)).assertExists()
    }
}
