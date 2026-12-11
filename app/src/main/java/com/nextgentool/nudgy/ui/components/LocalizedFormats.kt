package com.nextgentool.nudgy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * i18n PR-1 — locale-aware display formats shared by the six
 * resourced screens (Focus / Habits / Matrix / Plan / Stats /
 * Templates).
 *
 * The pure `formatMinutes` function is deliberately NOT touched —
 * DayDatesTest locks its EN shapes ("45 min" / "1h 30m"). These
 * same shapes through `<plurals>` resources, so a Bengali locale
 * gets "৪৫ মিনিট" / "১ ঘণ্টা ৩০ মিনিট" instead.
 *
 * Duration shapes (EN-locked by existing tests — keep both):
 * - [formatMinutesLocalized]: the standard `formatMinutes` shape —
 *   "45 min" / "1h 30m" / "2h 0m" (exact hours keep the trailing
 *   "0m" in EN, render as bare hours in Bengali).
 * - [formatMinutesCompactLocalized]: the compact
 *   `formatTotalMinutes` shape — "0m" / "30m" / "1h 50m" / "2h"
 *   (exact hours render as bare hours in both languages).
 *
 * Day names come from the Compose configuration locale (the locale
 * AppLocale.wrap sets) — NOT [Locale.getDefault], which
 * AppLocale.wrap does not change. Do not assert exact Bengali day
 * names in tests (JDK locale data varies).
 */

/** Standard duration shape ("45 min" / "1h 30m" / "2h 0m"). */
@Composable
fun formatMinutesLocalized(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    return when {
        safe < 60 -> pluralStringResource(R.plurals.duration_minutes, safe, safe)
        safe % 60 == 0 -> pluralStringResource(
            R.plurals.duration_hours_exact, safe / 60, safe / 60
        )
        else -> pluralStringResource(
            R.plurals.duration_hours_minutes, safe / 60, safe / 60, safe % 60
        )
    }
}

/** Compact duration shape ("0m" / "30m" / "1h 50m" / "2h"). */
@Composable
fun formatMinutesCompactLocalized(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    return when {
        safe < 60 -> pluralStringResource(
            R.plurals.duration_minutes_compact, safe, safe
        )
        safe % 60 == 0 -> pluralStringResource(
            R.plurals.duration_hours, safe / 60, safe / 60
        )
        else -> pluralStringResource(
            R.plurals.duration_hours_minutes, safe / 60, safe / 60, safe % 60
        )
    }
}

/** Priority word ("High" / "Medium" / "Low") for chips and metas. */
@Composable
fun priorityLabel(priority: Priority): String = stringResource(
    when (priority) {
        Priority.HIGH -> R.string.task_priority_high
        Priority.MEDIUM -> R.string.task_priority_medium
        Priority.LOW -> R.string.task_priority_low
    }
)

/** Category word ("Work" / "Personal" / "Habit" / "Study") for chips and metas. */
@Composable
fun categoryLabel(category: TaskCategory): String = stringResource(
    when (category) {
        TaskCategory.WORK -> R.string.task_category_work
        TaskCategory.PERSONAL -> R.string.task_category_personal
        TaskCategory.HABIT -> R.string.task_category_habit
        TaskCategory.STUDY -> R.string.task_category_study
    }
)

/** Shared streak label ("1 day" / "3 days") for Focus and Stats. */
@Composable
fun streakDaysLabel(days: Int): String =
    pluralStringResource(R.plurals.streak_days, days.coerceAtLeast(0), days.coerceAtLeast(0))

/**
 * Short day labels ("Mon".."Sun") for the Stats Completed-per-day
 * card, starting from [weekStartMillis] (a Monday).
 */
@Composable
fun localizedShortDayLabels(weekStartMillis: Long): List<String> {
    val locale = LocalContext.current.resources.configuration.locales.get(0)
    val format = SimpleDateFormat("EEE", locale)
    return (0..6).map { offset ->
        format.format(Date(weekStartMillis + offset * 24L * 60L * 60L * 1000L))
    }
}

/**
 * Full day names ("Monday".."Sunday") for the Habits week row,
 * starting from [monday].
 */
@Composable
fun localizedWeekdayNames(monday: LocalDate): List<String> {
    val locale = LocalContext.current.resources.configuration.locales.get(0)
    val format = SimpleDateFormat("EEEE", locale)
    return (0..6).map { offset ->
        val date = Date.from(
            monday.plusDays(offset.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant()
        )
        format.format(date)
    }
}

/**
 * Narrow day letters ("M"/"T"/"W"/"T"/"F"/"S"/"S") for the Habits
 * week dots, starting from [monday].
 */
@Composable
fun localizedWeekdayLetters(monday: LocalDate): List<String> {
    val locale = LocalContext.current.resources.configuration.locales.get(0)
    val format = SimpleDateFormat("EEEEE", locale)
    return (0..6).map { offset ->
        val date = Date.from(
            monday.plusDays(offset.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant()
        )
        format.format(date)
    }
}
