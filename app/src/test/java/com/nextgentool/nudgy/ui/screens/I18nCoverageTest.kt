package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * i18n PR-1 §6.2 test 8 (partial — this PR's keys only; PR-2 adds
 * the Groups keys): every new string / plural in this PR has a
 * Bengali translation that differs from the English text. Compared
 * raw (no format args), so digit shapes never matter. No allow-list
 * is needed for this PR's set — none of its keys is a proper noun or
 * a technical name (§3.1).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class I18nCoverageTest {

    private val stringKeys = listOf(
        // Shared labels
        R.string.common_back,
        R.string.common_cancel,
        R.string.common_delete,
        R.string.common_close,
        R.string.common_save,
        R.string.common_add_task,
        // Focus
        R.string.focus_title,
        R.string.focus_pill_focus,
        R.string.focus_pill_break,
        R.string.focus_focusing_on,
        R.string.focus_standalone,
        R.string.focus_complete,
        R.string.focus_break_over,
        R.string.focus_start_break,
        R.string.focus_start_instead,
        R.string.focus_dismiss,
        R.string.focus_start,
        R.string.focus_pause,
        R.string.focus_cancel_session,
        R.string.focus_resume,
        R.string.focus_statistics,
        R.string.focus_today_label,
        R.string.focus_week_label,
        R.string.focus_sessions_completed,
        R.string.focus_streak,
        R.string.focus_recent_sessions,
        R.string.focus_session_done,
        R.string.focus_session_stopped,
        R.string.focus_on,
        R.string.focus_no_task,
        // Habits
        R.string.habit_title,
        R.string.habit_intro,
        R.string.habit_new,
        R.string.habit_empty,
        R.string.habit_rename,
        R.string.habit_delete,
        R.string.habit_delete_confirm,
        R.string.habit_no_streak,
        R.string.habit_streak_chip,
        R.string.habit_status_done_today,
        R.string.habit_status_not_done,
        R.string.habit_status_no_streak,
        R.string.habit_best,
        R.string.habit_this_week,
        R.string.habit_week_done,
        R.string.habit_week_today,
        R.string.habit_week_not_done,
        // Matrix
        R.string.matrix_title,
        R.string.matrix_intro,
        // Plan
        R.string.plan_title,
        R.string.plan_not_planned,
        R.string.plan_start,
        R.string.plan_time_budget_of_max,
        R.string.plan_move_up,
        R.string.plan_move_down,
        R.string.plan_remove_from_draft,
        // Stats
        R.string.stats_loading,
        R.string.stats_completed_per_day,
        R.string.stats_streaks,
        R.string.stats_no_habits,
        // Templates
        R.string.templates_title,
        R.string.templates_added_today,
        R.string.templates_added_tomorrow,
        R.string.templates_added,
        R.string.templates_builtin,
        R.string.templates_edit,
        R.string.templates_delete,
        R.string.templates_use,
        R.string.templates_name_label,
        R.string.templates_task_number,
        R.string.templates_minutes,
        R.string.templates_priority_high,
        R.string.templates_priority_medium,
        R.string.templates_priority_low,
        R.string.templates_remove_task,
        // Groups member fallback (§4.3)
        R.string.group_member_fallback,
        // §2.8 (খ) — Bengali added for keys already resourced in EN
        R.string.plan_intro_body,
        R.string.plan_carry_banner_title,
        R.string.plan_carry_banner_sub,
        R.string.plan_time_budget_title,
        R.string.plan_time_budget_note,
        R.string.plan_draft_title,
        R.string.plan_start_note,
        R.string.templates_intro,
        R.string.templates_create_button,
        R.string.templates_create_title,
        R.string.templates_create_name_hint,
        R.string.templates_create_task_hint,
        R.string.templates_create_save
    )

    private val pluralKeys = listOf(
        R.plurals.duration_minutes,
        R.plurals.duration_minutes_compact,
        R.plurals.duration_hours_minutes,
        R.plurals.duration_hours,
        R.plurals.duration_hours_exact,
        R.plurals.streak_days
    )

    // i18n follow-up PR-1 (Today): every new string / plural in this
    // PR has a Bengali translation that differs from the English text.
    // `common_ok` and `common_done` share the bn value "ঠিক আছে" —
    // that is fine here, because the comparison is EN vs bn per key,
    // and their EN values differ.
    private val followUpPr1StringKeys = listOf(
        // Shared labels (created once for all follow-up batches)
        R.string.common_edit,
        R.string.common_done,
        R.string.common_ok,
        R.string.common_apply,
        R.string.common_add,
        R.string.common_reminder,
        R.string.common_clear,
        R.string.common_remove_item,
        R.string.common_mark_not_done,
        R.string.common_no_tasks_here,
        // Today screen
        R.string.today_hero_title,
        R.string.today_hero_date_line,
        R.string.today_plan_my_day,
        R.string.today_quick_add_label,
        R.string.today_quick_add_hint,
        R.string.today_carry_over_hint,
        R.string.today_carry_over_move_all,
        R.string.today_carry_over_choose_in_plan,
        R.string.today_carry_over_move,
        R.string.today_my_day_meta,
        R.string.today_plan_nudge_title,
        R.string.today_plan_nudge_open,
        R.string.today_timeline_title,
        R.string.today_timeline_meta,
        R.string.today_timeline_done_format,
        R.string.today_timeline_event_meta,
        R.string.today_now_line,
        R.string.today_done_this_week,
        R.string.today_missed,
        R.string.today_see_full_statistics,
        R.string.today_more_in_nudgy,
        R.string.today_more_focus_timer,
        R.string.today_more_focus_subtitle,
        R.string.today_more_habits_subtitle,
        R.string.today_more_matrix_subtitle,
        R.string.today_donut_of_my_day,
        R.string.today_timeline_no_estimate,
        R.string.today_weekly_review_intro,
        R.string.today_weekly_finished,
        R.string.today_weekly_nothing_finished,
        R.string.today_weekly_nothing_missed,
        R.string.today_weekly_slipped,
        R.string.today_weekly_nothing_slipped,
        R.string.today_weekly_current_streak,
        // The 1-key bn fix: EN existed, bn was missing
        R.string.today_tab_upcoming_7days,
        // Residual tail
        R.string.weekly_review_loading,
        R.string.privacy_last_updated,
        R.string.shell_soon,
        R.string.settings_delete_memory,
        R.string.quick_chat_title,
        // D-1: built-in template names
        R.string.templates_builtin_daily_routine,
        R.string.templates_builtin_study,
        R.string.templates_builtin_work
    )

    private val followUpPr1PluralKeys = listOf(
        R.plurals.weekly_review_summary
    )

    @Test
    fun `PR-1 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in stringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
        for (id in pluralKeys) {
            assertNotEquals(
                "plural ${context.resources.getResourceName(id)} has no Bengali translation",
                context.resources.getQuantityString(id, 1),
                bnContext.resources.getQuantityString(id, 1)
            )
        }
    }

    @Test
    fun `follow-up PR-1 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr1StringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
        for (id in followUpPr1PluralKeys) {
            assertNotEquals(
                "plural ${context.resources.getResourceName(id)} has no Bengali translation",
                context.resources.getQuantityString(id, 1),
                bnContext.resources.getQuantityString(id, 1)
            )
        }
    }
}
