package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgySwitch
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens

/**
 * Sprint 6-1 — the real Settings rows (spec §4), regrouped in
 * Design Batch 3 into the prototype's titled group cards
 * (ShellScreens owns the cards; rows here are bare `.srow`s).
 *
 * Row geometry (prototype CSS `.srow`): padding 15x16, gap 13,
 * centre-aligned, no fixed height; label 15.5sp/500 (line-height
 * pinned 21sp), sub 12.5sp muted with 1dp top margin (line-height
 * pinned 17sp) — label-only row 51dp, two-line row 69dp. Leading
 * icon is a bare 22dp line glyph in the sub colour (no icon tile);
 * the chevron is [NudgyIcons.ChevronRight] at 18dp. Dividers are
 * full-bleed 1dp hairlines between rows ([SettingsRowDivider]),
 * never above a group's first row. Every `settings_row_<slug>`
 * testTag is unchanged from the card-per-row layout.
 *
 * Profile (v1 YourNudgySheet): 1-letter avatar (Batch 3 D10) +
 * name + email. A guest shows no fake email — the row says "Guest
 * User" + "Sign in with Google to sync your data", and the
 * sign-in pill sits under the profile card (Batch 3 D2).
 */

/** Full-bleed hairline between two rows of a group card. */
@Composable
fun SettingsRowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(NudgyCardBorder)
    )
}

/** One prototype `.srow`: 15x16 padding, gap 13, centre-aligned. */
@Composable
private fun SettingsSRow(
    testTag: String,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 15.dp)
    ) {
        content()
    }
}

@Composable
private fun RowScope.SettingsRowTexts(
    title: String,
    subtitle: String,
    titleColor: Color = NudgyCharcoal
) {
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = title,
            fontSize = 15.5.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = titleColor
        )
        Text(
            text = subtitle,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            color = NudgyMuted,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

/** A bare prototype leading icon (sub colour, 22dp, no tile). */
@Composable
private fun SettingsRowIcon(icon: ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = NudgyMuted,
        modifier = Modifier.size(22.dp)
    )
}

/** The prototype chevron: 18dp line glyph in the sub colour. */
@Composable
private fun SettingsRowChevron() {
    Icon(
        imageVector = NudgyIcons.ChevronRight,
        contentDescription = null,
        tint = NudgyMuted,
        modifier = Modifier.size(18.dp)
    )
}

/** A row value (13.5sp sub) + chevron, gap 4 — the prototype `.val`. */
@Composable
private fun SettingsRowValue(value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = value,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            color = NudgyMuted
        )
        SettingsRowChevron()
    }
}

/**
 * Profile row: 52dp 1-letter avatar + name + email (guest: no
 * fake email). Step 2-2 — a signed-in user gets a soft "Edit"
 * pill at the row end (prototype btn-soft btn-sm: h38, padding
 * 7x14, 14sp/500); guests get none — there is no Firebase user to
 * rename (Batch 9 E6: guest copy is the prototype "Guest — data
 * stays on this device", split title/subtitle).
 */
@Composable
fun SettingsProfileRow(
    user: NudgyUser?,
    onEditNameClick: () -> Unit = {}
) {
    val isGuest = user == null || user.isGuest
    SettingsSRow(testTag = "settings_row_profile") {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(colorResource(R.color.nudgy_teal_soft)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isGuest) "G" else user!!.initials.take(1),
                fontSize = 19.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Bold,
                color = colorResource(R.color.nudgy_teal_dark)
            )
        }
        if (isGuest) {
            SettingsRowTexts(
                title = stringResource(R.string.settings_guest_user),
                subtitle = stringResource(R.string.settings_guest_subtitle)
            )
        } else {
            SettingsRowTexts(
                title = user!!.displayName.ifBlank { user.email },
                subtitle = stringResource(R.string.settings_profile_signed_in_sub, user.email)
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colorResource(R.color.nudgy_teal_soft))
                    .clickable { onEditNameClick() }
                    .testTag("settings_profile_edit_button")
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.settings_profile_edit),
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorResource(R.color.nudgy_teal_dark)
                )
            }
        }
    }
}

/**
 * Guest sign-in: a block teal pill (h44) under the profile card
 * (Batch 3 D2). Design fix 11 (SE-13) — a signed-in user has no
 * sign-in affordance here at all: sign-out is the full-width
 * ghost button at the bottom of the screen (SettingsShell).
 */
@Composable
fun SettingsSignInRow(
    isGuest: Boolean,
    onSignInClick: () -> Unit
) {
    if (!isGuest) return
    Box(modifier = Modifier.fillMaxWidth().testTag("settings_row_sign_in")) {
        Button(
            onClick = onSignInClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .testTag("settings_sign_in_button"),
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_sign_in_button),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}

/**
 * Design fix 11 (SE-7) — the prototype's Calendar row: title
 * "Google Calendar", subtitle "Two-way sync is on", value
 * "Connected" (teal-dark, 600 → Bold per Batch 2 D4) — no
 * buttons. The row itself is the sync trigger (tap →
 * onSyncClick), so the manual "Sync now" function survives with
 * no extra UI; while syncing the value reads "Syncing…".
 * Disconnected has no prototype state: title + "Connect" value
 * (teal-dark), tap → onConnectClick (the permission flow the old
 * Connect button ran).
 */
@Composable
fun SettingsCalendarRow(
    connected: Boolean,
    isSyncing: Boolean,
    onConnectClick: () -> Unit,
    onSyncClick: () -> Unit
) {
    SettingsSRow(
        testTag = "settings_row_calendar",
        onClick = {
            if (connected) {
                if (!isSyncing) onSyncClick()
            } else {
                onConnectClick()
            }
        }
    ) {
        SettingsRowIcon(NudgyIcons.Calendar)
        SettingsRowTexts(
            title = stringResource(R.string.settings_calendar_title),
            subtitle = if (connected) stringResource(R.string.settings_calendar_connected_sub)
            else stringResource(R.string.settings_calendar_connect_sub)
        )
        Text(
            text = if (connected) {
                if (isSyncing) stringResource(R.string.settings_calendar_syncing)
                else stringResource(R.string.settings_calendar_connected_value)
            } else {
                stringResource(R.string.settings_calendar_connect_value)
            },
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            color = colorResource(R.color.nudgy_teal_dark)
        )
    }
}

/**
 * A tappable row with title + subtitle (Statistics, Widget,
 * Memories, Weekly review, Privacy, Help, Replay the introduction + app tour).
 * [value] fills the prototype `.val` slot before the chevron
 * (Memories "N saved", Batch 3 D9). [rowTestTag] defaults to
 * `settings_row_<slug>`; Weekly review keeps its historical
 * `settings_weekly_review` tag.
 */
@Composable
fun SettingsActionRow(
    slug: String,
    title: String,
    subtitle: String,
    titleColor: Color = NudgyCharcoal,
    icon: ImageVector? = null,
    value: String? = null,
    rowTestTag: String = "settings_row_$slug",
    onClick: () -> Unit
) {
    SettingsSRow(testTag = rowTestTag, onClick = onClick) {
        if (icon != null) SettingsRowIcon(icon)
        SettingsRowTexts(title = title, subtitle = subtitle, titleColor = titleColor)
        if (value != null) SettingsRowValue(value) else SettingsRowChevron()
    }
}

/**
 * Design fix 11 (SE-5) — the Notifications group rows, prototype
 * order: Task reminders, Repeat until done, Morning plan nudge,
 * then Sound & Haptics (kept as the 4th row — the prototype has
 * no sound row, but removing it would silently turn sound back
 * on for users who switched it off; behaviour wins over design
 * here). Hairline dividers between rows (Batch 3).
 *
 * Morning plan nudge IS the old Morning Brief toggle, renamed:
 * same preference, same 8:00 AM worker. Its subtitle says "opens
 * Today" — the brief notification opens MainActivity → Today,
 * not Plan (verified). Same `settings_row_notifications` testTag
 * as the S6-0 stub, so the shell contract holds; the old
 * `settings_morning_brief_switch` tag is renamed
 * `settings_morning_plan_switch` with the label.
 */
@Composable
fun SettingsNotificationsRow(
    taskRemindersEnabled: Boolean = true,
    repeatUntilDoneEnabled: Boolean = true,
    morningBriefEnabled: Boolean,
    soundEnabled: Boolean,
    onTaskRemindersChange: (Boolean) -> Unit = {},
    onRepeatUntilDoneChange: (Boolean) -> Unit = {},
    onMorningBriefChange: (Boolean) -> Unit,
    onSoundChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_notifications")
    ) {
        NotificationToggleRow(
            icon = NudgyIcons.Bell,
            title = stringResource(R.string.settings_task_reminders_title),
            subtitle = stringResource(R.string.settings_task_reminders_sub),
            checked = taskRemindersEnabled,
            onCheckedChange = onTaskRemindersChange,
            testTag = "settings_task_reminders_switch"
        )
        SettingsRowDivider()
        NotificationToggleRow(
            icon = NudgyIcons.Clock,
            title = stringResource(R.string.settings_repeat_until_done_title),
            subtitle = stringResource(R.string.settings_repeat_until_done_sub),
            checked = repeatUntilDoneEnabled,
            onCheckedChange = onRepeatUntilDoneChange,
            testTag = "settings_repeat_until_done_switch"
        )
        SettingsRowDivider()
        NotificationToggleRow(
            icon = NudgyIcons.Sun,
            title = stringResource(R.string.settings_morning_plan_title),
            subtitle = stringResource(R.string.settings_morning_plan_sub),
            checked = morningBriefEnabled,
            onCheckedChange = onMorningBriefChange,
            testTag = "settings_morning_plan_switch"
        )
        SettingsRowDivider()
        NotificationToggleRow(
            icon = NudgyIcons.Volume,
            title = stringResource(R.string.settings_sound_title),
            subtitle = stringResource(R.string.settings_sound_sub),
            checked = soundEnabled,
            onCheckedChange = onSoundChange,
            testTag = "settings_sound_switch"
        )
    }
}

/** One toggle srow inside the Notifications group (icon + texts + switch). */
@Composable
private fun NotificationToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 15.dp)
    ) {
        SettingsRowIcon(icon)
        SettingsRowTexts(title = title, subtitle = subtitle)
        NudgySwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

/**
 * Design fix 11 (SE-8) — the Gemini key inline (prototype
 * Connected & AI group): title + explainer + a password field +
 * a soft Save button. No dialog any more. The field shows the
 * saved key masked (that IS the status — the old "Custom key
 * saved" / "Using Nudgy's built-in AI" subtitle is gone); Save
 * with a blank field removes the key (the dialog's Reset
 * behaviour, via onResetByokKey). The field follows the incoming
 * key when it changes, so a save elsewhere re-seeds it.
 * Batch 3 geometry: srow padding 15x16, column gap 10, Save
 * h44, placeholder in [NudgyDim].
 */
@Composable
fun SettingsGeminiKeyRow(
    byokKey: String,
    onSaveByokKey: (String) -> Unit,
    onResetByokKey: () -> Unit
) {
    var input by remember(byokKey) { mutableStateOf(byokKey) }
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_gemini_key")
            .padding(horizontal = 16.dp, vertical = 15.dp)
    ) {
        Column {
            Text(
                text = stringResource(R.string.settings_gemini_key_title),
                fontSize = 15.5.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal
            )
            Text(
                text = stringResource(R.string.settings_gemini_key_body),
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                color = NudgyMuted,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.settings_gemini_key_hint),
                        fontSize = 15.5.sp,
                        color = NudgyDim
                    )
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                shape = NudgyTokens.fieldRadius,
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_gemini_key_input")
            )
            Button(
                onClick = {
                    val trimmed = input.trim()
                    if (trimmed.isBlank()) onResetByokKey() else onSaveByokKey(trimmed)
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("settings_gemini_key_save"),
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal_soft),
                    contentColor = colorResource(R.color.nudgy_teal_dark)
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_byok_save),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Sprint 6-2 — the Language row (spec §2 Q10=(a)).
 *
 * Shows the current UI language in the value slot; tapping opens
 * the Language dialog (English / বাংলা) — the prototype's inline
 * select is the same choice, dialog form approved. This is the
 * app UI language, not the voice/speech language.
 */
@Composable
fun SettingsLanguageRow(
    language: String,
    onClick: () -> Unit
) {
    SettingsSRow(testTag = "settings_row_language", onClick = onClick) {
        SettingsRowIcon(NudgyIcons.Globe)
        SettingsRowTexts(
            title = stringResource(R.string.settings_section_language),
            subtitle = stringResource(R.string.settings_section_language_sub)
        )
        SettingsRowValue(
            value = if (language == SettingsPreferences.LANGUAGE_BENGALI) {
                stringResource(R.string.settings_language_bengali)
            } else {
                stringResource(R.string.settings_language_english)
            }
        )
    }
}

/**
 * Sprint 6-6 (step 4d) — the App lock row (spec §2 Q6=(a), §8).
 *
 * One switch on the `appLockEnabled` preference (step 4a key,
 * default OFF). The switch is the only control: the enable-time
 * biometric/PIN prompt lives in the Settings route — the row only
 * reports the flip, and the row's state always follows the stored
 * preference, so a cancelled prompt leaves the switch OFF.
 * OFF needs no prompt: the user is already inside an unlocked
 * session, and the lock gates entry, not its own removal.
 */
@Composable
fun SettingsAppLockRow(
    appLockEnabled: Boolean,
    onAppLockChange: (Boolean) -> Unit
) {
    SettingsSRow(testTag = "settings_row_app_lock") {
        SettingsRowIcon(NudgyIcons.Lock)
        SettingsRowTexts(
            title = stringResource(R.string.settings_section_app_lock),
            subtitle = if (appLockEnabled) {
                stringResource(R.string.settings_app_lock_on_sub)
            } else {
                stringResource(R.string.settings_app_lock_off_sub)
            }
        )
        NudgySwitch(
            checked = appLockEnabled,
            onCheckedChange = onAppLockChange,
            modifier = Modifier.testTag("settings_app_lock_switch")
        )
    }
}

/**
 * Sprint 6-6 (step 4d) — the Export / Restore rows (spec §2
 * Q7=(a), §8), in the Security & data group under App lock.
 *
 * Two tappable srows with a hairline divider: Export writes the
 * versioned JSON document to a file the user picks (step 4b),
 * Restore merges one back with id-merge, no duplicates (step
 * 4c). Each inner row carries its own clickable + testTag ON the
 * clickable row itself (the clickable-merging rule). The SAF
 * pickers are device-gated; the rows only report the tap. Copy
 * is the app's honest export scope — never the prototype's
 * "tasks, habits and settings" overclaim (Batch 3 §7).
 */
@Composable
fun SettingsDataRow(
    onExportClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_data")
    ) {
        SettingsSRow(testTag = "settings_export_row", onClick = onExportClick) {
            SettingsRowIcon(NudgyIcons.Download)
            SettingsRowTexts(
                title = stringResource(R.string.settings_export_title),
                subtitle = stringResource(R.string.settings_export_sub)
            )
            SettingsRowChevron()
        }
        SettingsRowDivider()
        SettingsSRow(testTag = "settings_restore_row", onClick = onRestoreClick) {
            SettingsRowIcon(NudgyIcons.Refresh)
            SettingsRowTexts(
                title = stringResource(R.string.settings_restore_title),
                subtitle = stringResource(R.string.settings_restore_sub)
            )
            SettingsRowChevron()
        }
    }
}
