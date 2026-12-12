package com.nextgentool.nudgy.ui.screens

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.settings.AppLocale
import com.nextgentool.nudgy.settings.SettingsPreferences
import org.junit.Assert.assertEquals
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

    // i18n follow-up PR-2 (Chat): every new string / plural in this
    // PR has a Bengali translation that differs from the English text.
    // `chat_chip_show_tasks_bn` is intentionally identical in both
    // locales (the Bengali chip, D-9) and lives in the allow-list
    // below instead — it is asserted identical there, so a missing
    // translation cannot hide behind the allow-list.
    private val followUpPr2StringKeys = listOf(
        R.string.chat_thinking,
        R.string.chat_intro,
        R.string.chat_sender_you,
        R.string.chat_sender_you_voice,
        R.string.chat_task_preview_meta,
        R.string.chat_view_task,
        R.string.chat_scheduled,
        R.string.chat_split_header,
        R.string.chat_conflict_warning,
        R.string.chat_discard,
        R.string.chat_draft_meta_priority,
        R.string.chat_draft_meta_reminder,
        R.string.chat_reminder_at_due,
        R.string.chat_reminder_hours_before,
        R.string.chat_reminder_minutes_before,
        R.string.chat_draft_meta_today,
        R.string.chat_draft_meta_tomorrow,
        R.string.chat_split_title,
        R.string.chat_brain_dump_title,
        R.string.chat_day_plan_title,
        R.string.chat_save_all,
        R.string.chat_focus_session_title,
        R.string.chat_focus_time,
        R.string.chat_block_time,
        R.string.chat_apply_order,
        R.string.chat_not_now,
        R.string.chat_listening_brain_dump,
        R.string.chat_listening,
        R.string.chat_rewarded_title,
        R.string.chat_rewarded_body,
        R.string.chat_rewarded_exhausted,
        R.string.chat_rewarded_watch,
        R.string.chat_rewarded_retry,
        R.string.chat_rewarded_loading,
        R.string.chat_footer_note,
        R.string.chat_edit_draft,
        R.string.common_title,
        R.string.chat_welcome,
        R.string.chat_welcome_named,
        R.string.chat_chip_show_tasks,
        R.string.chat_chip_free_time,
        R.string.chat_chip_block_focus,
        R.string.chat_chip_remember,
        R.string.chat_voice_input_cd,
        R.string.chat_listening_voice,
        R.string.chat_input_hint,
        R.string.chat_voice_language_cd,
        R.string.chat_send_cd,
        R.string.chat_priority_high,
        R.string.chat_priority_medium,
        R.string.chat_priority_low
    )

    private val followUpPr2PluralKeys = listOf(
        R.plurals.chat_task_count,
        R.plurals.chat_focus_block_count
    )

    // D-9: the Bengali suggestion chip stays Bengali in both locales.
    private val followUpPr2IdenticalKeys = listOf(
        R.string.chat_chip_show_tasks_bn
    )

    // i18n follow-up PR-3 (Calendar): every new string / plural in
    // this PR has a Bengali translation that differs from the English
    // text. No allow-list is needed — none of its keys is identical
    // in both locales.
    private val followUpPr3StringKeys = listOf(
        // Calendar screen
        R.string.calendar_add_event,
        R.string.calendar_prev_week,
        R.string.calendar_next_week,
        R.string.calendar_event_suffix,
        R.string.calendar_week_of,
        R.string.calendar_schedule_task,
        R.string.calendar_schedule_hint,
        R.string.calendar_free_slot,
        R.string.calendar_free_slots_note,
        R.string.calendar_suggested_focus,
        R.string.calendar_blocked_range,
        R.string.calendar_focus_added,
        R.string.calendar_deep_focus_session,
        R.string.calendar_blocked,
        R.string.calendar_block_time,
        R.string.calendar_delete_event_title,
        R.string.calendar_delete_series_body,
        R.string.calendar_delete_google_body,
        R.string.calendar_delete_body,
        R.string.calendar_edit_event,
        R.string.calendar_schedule_event,
        R.string.calendar_event_name,
        R.string.calendar_event_name_hint,
        R.string.calendar_location_link,
        R.string.calendar_location_hint,
        R.string.calendar_start_time,
        R.string.calendar_pick_time_cd,
        R.string.calendar_tap_to_pick,
        R.string.calendar_duration,
        R.string.calendar_slot_summary,
        R.string.calendar_type,
        R.string.calendar_type_meeting,
        R.string.calendar_type_focus_time,
        R.string.calendar_pick_start_time,
        R.string.calendar_view_month,
        R.string.calendar_view_week,
        R.string.calendar_task_label,
        R.string.calendar_task_minutes,
        R.string.calendar_select_task,
        R.string.calendar_google_event,
        R.string.calendar_delete_event_cd,
        // Calendar drag strip + busy-slot dialog
        R.string.calendar_to_plan,
        R.string.calendar_drag_hint,
        R.string.calendar_drag_empty,
        R.string.calendar_busy_title,
        R.string.calendar_busy_move,
        R.string.calendar_busy_no_slot,
        R.string.calendar_busy_something,
        R.string.calendar_busy_move_here
    )

    private val followUpPr3PluralKeys = listOf(
        R.plurals.calendar_minutes_free
    )

    // i18n follow-up PR-4 (Tasks + task-detail components): every
    // new string / plural in this PR has a Bengali translation that
    // differs from the English text. No allow-list is needed — none
    // of its keys is identical in both locales.
    private val followUpPr4StringKeys = listOf(
        R.string.tasks_save_view,
        R.string.tasks_no_tasks_yet,
        R.string.tasks_clear_filter,
        R.string.tasks_no_app_open_file,
        R.string.tasks_save_this_view,
        R.string.tasks_view_name,
        R.string.tasks_due_overdue,
        R.string.task_priority_high,
        R.string.task_priority_medium,
        R.string.task_priority_low,
        R.string.task_detail_priority_meta,
        R.string.task_detail_group_task_suffix,
        R.string.task_detail_due,
        R.string.task_detail_change_time,
        R.string.task_detail_status,
        R.string.task_detail_priority,
        R.string.task_detail_project,
        R.string.task_detail_no_project,
        R.string.task_detail_tags,
        R.string.task_detail_no_tags,
        R.string.task_detail_edit_tags,
        R.string.task_detail_subtasks,
        R.string.task_detail_break_down,
        R.string.task_detail_delete_subtask_cd,
        R.string.task_detail_add_subtask,
        R.string.task_detail_notes_hint,
        R.string.task_detail_set_due_for_reminder,
        R.string.task_detail_time_based_only,
        R.string.task_detail_estimate,
        R.string.task_detail_custom,
        R.string.task_detail_actual_time,
        R.string.task_detail_actual_time_hint,
        R.string.task_detail_actually_took,
        R.string.task_detail_attachments,
        R.string.task_detail_no_files,
        R.string.task_detail_stored_on_device,
        R.string.task_detail_open_file_cd,
        R.string.task_detail_delete_item_cd,
        R.string.task_detail_save_name_cd,
        R.string.task_detail_new_name,
        R.string.task_detail_reminder_off,
        R.string.task_detail_reminder_before,
        R.string.task_detail_reminder_at_due,
        R.string.task_detail_reminder_custom,
        R.string.task_detail_reminder_time_passed,
        R.string.task_detail_repeat_reminder,
        R.string.task_detail_reminder_every,
        R.string.task_detail_reminder_missed,
        R.string.task_detail_exact_alarms_off_missed,
        R.string.task_detail_turn_on,
        R.string.task_detail_exact_alarms_off_delayed,
        R.string.task_detail_repeat,
        R.string.task_detail_repeat_once,
        R.string.task_detail_repeat_daily_chip,
        R.string.task_detail_repeat_weekly_chip,
        R.string.task_detail_repeat_monthly_chip,
        R.string.task_detail_repeat_every_n_days_chip,
        R.string.task_detail_set_due_to_repeat,
        R.string.task_detail_day_of_month,
        R.string.task_detail_next_occurrence,
        R.string.quick_add_title,
        R.string.quick_add_saved,
        R.string.quick_add_set_due,
        R.string.quick_add_set_time,
        R.string.nudgy_logo_cd,
        R.string.nudgy_checked_cd,
        R.string.nudgy_progress_complete
    )

    private val followUpPr4PluralKeys = listOf(
        R.plurals.duration_hours_words
    )

    // i18n follow-up PR-5 (Sheets): every new string in this PR has
    // a Bengali translation that differs from the English text.
    // `your_nudgy_api_key_label` (D-7) and
    // `your_nudgy_gemini_byok_title` stay English in both locales
    // (technical terms, settings_section_gemini_key precedent) and
    // live in the allow-list below. `signin_privacy_policy` is
    // listed here too: D-4 gave it its Bengali value in this PR.
    private val followUpPr5StringKeys = listOf(
        R.string.common_change,
        R.string.common_more_options,
        R.string.common_hide_more_options,
        R.string.common_show_more_options,
        R.string.common_pick_time,
        R.string.common_pick_a_custom_time,
        R.string.common_pick_a_specific_date,
        R.string.common_custom_time_format,
        R.string.common_in_2_days,
        R.string.common_priority_label,
        R.string.common_category_label,
        R.string.common_delete_task,
        R.string.common_mark_as_done,
        // Design Batch 7 (D7) — task-row subtask meta label
        R.string.task_row_subtasks,
        R.string.common_assigned_to_name,
        R.string.common_past_time_roll_tomorrow,
        R.string.task_category_work,
        R.string.task_category_personal,
        R.string.task_category_habit,
        R.string.task_category_study,
        R.string.sheet_new_task,
        R.string.sheet_add_task,
        R.string.sheet_shared_from_another_app,
        R.string.create_task_title_hint,
        R.string.create_task_when_due,
        R.string.create_task_when_done,
        R.string.create_task_morning,
        R.string.create_task_afternoon,
        R.string.create_task_evening,
        R.string.create_task_pick_due_date_cd,
        R.string.create_task_due_date_format,
        R.string.create_task_pick_custom_time_cd,
        R.string.create_task_notes_hint,
        R.string.create_task_notification_nudge,
        R.string.create_task_no_notification,
        R.string.create_task_notifications_off,
        R.string.create_task_alert_before_due,
        R.string.create_task_reminders_wont_appear,
        R.string.create_task_open_settings,
        R.string.edit_task_toggle_status_cd,
        R.string.edit_task_completed,
        R.string.edit_task_title_label,
        R.string.edit_task_notes_label,
        R.string.edit_task_notes_hint,
        R.string.edit_task_edit_due_cd,
        R.string.edit_task_due_date_time,
        R.string.edit_task_pick_due_time,
        R.string.edit_task_past_time_roll,
        R.string.edit_task_past_date,
        R.string.edit_task_notification_reminder,
        R.string.edit_task_alarm_scheduled,
        R.string.edit_task_no_reminder,
        R.string.edit_task_save_changes,
        R.string.edit_task_delete_title,
        R.string.edit_task_delete_body,
        R.string.group_schedule_title,
        R.string.group_schedule_subtitle,
        R.string.group_schedule_title_hint,
        R.string.group_schedule_location_label,
        R.string.group_schedule_type_event,
        R.string.group_schedule_type_focus_time,
        R.string.group_schedule_day,
        R.string.group_schedule_pick_a_date_cd,
        R.string.group_schedule_date_format,
        R.string.group_schedule_post,
        R.string.shared_list_meta_format,
        R.string.shared_list_close_item_cd,
        R.string.shared_list_assigned_to,
        R.string.shared_list_not_assigned,
        R.string.shared_list_assign,
        R.string.shared_list_comments,
        R.string.shared_list_no_comments,
        R.string.shared_list_delete_comment_cd,
        R.string.shared_list_add_comment_hint,
        R.string.shared_list_post,
        R.string.shared_list_assign_item,
        R.string.shared_list_members_loading,
        R.string.shared_list_assigned_suffix,
        R.string.your_nudgy_title,
        R.string.your_nudgy_guest_mode,
        R.string.your_nudgy_signed_in_google,
        R.string.your_nudgy_google_logo_cd,
        R.string.your_nudgy_sign_in_sync,
        R.string.your_nudgy_notifications_reminders,
        R.string.your_nudgy_remembers,
        R.string.your_nudgy_no_memories_yet,
        R.string.your_nudgy_view_memories_cd,
        R.string.your_nudgy_notification_preferences,
        R.string.your_nudgy_morning_brief_alert,
        R.string.your_nudgy_morning_brief_sub,
        R.string.your_nudgy_sound_haptics,
        R.string.your_nudgy_sound_sub,
        R.string.your_nudgy_byok_body,
        R.string.your_nudgy_api_key_saved,
        R.string.your_nudgy_using_builtin_ai,
        R.string.your_nudgy_reset,
        R.string.group_task_reminder_set,
        R.string.quick_chat_open_full_cd,
        R.string.quick_chat_greeting,
        R.string.notifications_active_nudges,
        R.string.notifications_reminders_today,
        R.string.notifications_all_caught_up,
        R.string.notifications_empty_body,
        R.string.notifications_due_at,
        R.string.notifications_snooze,
        R.string.signin_privacy_policy
    )

    private val followUpPr5IdenticalKeys = listOf(
        R.string.your_nudgy_api_key_label,
        R.string.your_nudgy_gemini_byok_title
    )

    // Design Fix Batch 6 (Chat / Quick Chat): the three new
    // quick-chat keys have Bengali translations different from EN.
    private val designBatch6StringKeys = listOf(
        R.string.quick_chat_expand,
        R.string.quick_chat_subtitle,
        R.string.quick_chat_input_hint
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

    @Test
    fun `follow-up PR-2 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr2StringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
        for (id in followUpPr2PluralKeys) {
            assertNotEquals(
                "plural ${context.resources.getResourceName(id)} has no Bengali translation",
                context.resources.getQuantityString(id, 1),
                bnContext.resources.getQuantityString(id, 1)
            )
        }
    }

    @Test
    fun `follow-up PR-2 allow-listed keys are intentionally identical in both locales`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr2IdenticalKeys) {
            assertEquals(
                "string ${context.resources.getResourceName(id)} must stay identical in both locales",
                context.getString(id),
                bnContext.getString(id)
            )
        }
    }

    @Test
    fun `follow-up PR-3 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr3StringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
        for (id in followUpPr3PluralKeys) {
            assertNotEquals(
                "plural ${context.resources.getResourceName(id)} has no Bengali translation",
                context.resources.getQuantityString(id, 1),
                bnContext.resources.getQuantityString(id, 1)
            )
        }
    }

    @Test
    fun `follow-up PR-4 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr4StringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
        for (id in followUpPr4PluralKeys) {
            assertNotEquals(
                "plural ${context.resources.getResourceName(id)} has no Bengali translation",
                context.resources.getQuantityString(id, 1),
                bnContext.resources.getQuantityString(id, 1)
            )
        }
    }

    @Test
    fun `follow-up PR-5 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr5StringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
    }

    @Test
    fun `design batch 6 keys have a Bengali translation different from English`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in designBatch6StringKeys) {
            assertNotEquals(
                "string ${context.resources.getResourceName(id)} has no Bengali translation",
                context.getString(id),
                bnContext.getString(id)
            )
        }
    }

    @Test
    fun `follow-up PR-5 allow-listed keys are intentionally identical in both locales`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val bnContext = AppLocale.wrap(context, SettingsPreferences.LANGUAGE_BENGALI)
        for (id in followUpPr5IdenticalKeys) {
            assertEquals(
                "string ${context.resources.getResourceName(id)} must stay identical in both locales",
                context.getString(id),
                bnContext.getString(id)
            )
        }
    }
}
