package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens

/**
 * Sprint 6-1 — the real Settings rows (spec §4).
 *
 * One row per S6-0 section slug, same card styling as the stub
 * rows ([SettingsStubRow]) and the same `settings_row_<slug>`
 * testTag, so the S6-0 contract (one row per section) still holds.
 * The notifications/appearance/language rows stay stubs for S6-2.
 *
 * Profile (v1 YourNudgySheet): initials in a circle + name + email.
 * The circle is teal here, not v1's gold — the locked rebuild
 * design (2026-11-15) is teal/coral, and v1's gold belongs to the
 * old design. A guest shows no fake email — the row says "Guest
 * User" + "Sign in with Google to sync your data".
 *
 * Sprint 7 — Settings restyle (prototype scr-settings): every row
 * carries its prototype leading icon (muted, 24dp) + the prototype
 * type scale (title 15.5sp/500, subtitle 12.5sp) + a muted chevron
 * on tappable rows. The Appearance row is an inline Light/Dark/
 * System seg now (the S6-2 dialog is gone); Language keeps its
 * dialog (the prototype's select is the same choice). The
 * Statistics row is new (Sprint 7): it opens the Stats screen.
 */

/** The shared card shell for a Settings row (same as the S6-0 stub). */
@Composable
private fun SettingsRowCard(
    slug: String,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_$slug"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(16.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun RowScope.SettingsRowTexts(title: String, subtitle: String, titleColor: Color = NudgyCharcoal) {
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = title,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Medium,
            color = titleColor
        )
        Text(
            text = subtitle,
            fontSize = 12.5.sp,
            color = NudgyMuted
        )
    }
}

/** A prototype leading icon (muted, 24dp) for a Settings row. */
@Composable
private fun SettingsRowIcon(icon: ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = NudgyMuted,
        modifier = Modifier.size(24.dp)
    )
    Spacer(modifier = Modifier.width(12.dp))
}

/** A prototype chevron (muted) for a tappable Settings row. */
@Composable
private fun SettingsRowChevron() {
    Text(
        text = "›",
        fontSize = 20.sp,
        color = NudgyMuted
    )
}

/**
 * Profile row: initials circle + name + email (guest: no fake email).
 *
 * Step 2-2 — a signed-in user gets a soft "Edit" button at the row
 * end (the prototype's editProfileBtn); guests get none — there is
 * no Firebase user to rename ("Guest User" is a local label).
 */
@Composable
fun SettingsProfileRow(
    user: NudgyUser?,
    onEditNameClick: () -> Unit = {}
) {
    val isGuest = user == null || user.isGuest
    SettingsRowCard(slug = "profile") {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(colorResource(R.color.nudgy_teal_soft)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isGuest) "GU" else user!!.initials,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = colorResource(R.color.nudgy_teal_dark)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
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
            Button(
                onClick = onEditNameClick,
                modifier = Modifier.testTag("settings_profile_edit_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal_soft),
                    contentColor = colorResource(R.color.nudgy_teal_dark)
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_profile_edit),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Sign-in row: guest → "Sign in with Google" only.
 *
 * Design fix 11 (SE-13) — the signed-in "Sign out" row is gone:
 * sign-out is a full-width ghost button at the bottom of the screen
 * (SettingsShell), and a signed-in user has no sign_in section at
 * all (the shell skips it, header included).
 */
@Composable
fun SettingsSignInRow(
    isGuest: Boolean,
    onSignInClick: () -> Unit
) {
    if (!isGuest) return
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_sign_in"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Button(
            onClick = onSignInClick,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .testTag("settings_sign_in_button"),
            colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary)
        ) {
            Text(stringResource(R.string.settings_sign_in_button), color = Color.White)
        }
    }
}

/**
 * Design fix 11 (SE-7) — the prototype's Calendar row: title
 * "Google Calendar", subtitle "Two-way sync is on", value
 * "Connected" (teal-dark, 600) — no buttons. The row itself is the
 * sync trigger (tap → onSyncClick), so the manual "Sync now"
 * function survives with no extra UI; while syncing the value reads
 * "Syncing…". Disconnected has no prototype state: title +
 * "Connect" value (teal-dark), tap → onConnectClick (the permission
 * flow the old Connect button ran).
 */
@Composable
fun SettingsCalendarRow(
    connected: Boolean,
    isSyncing: Boolean,
    onConnectClick: () -> Unit,
    onSyncClick: () -> Unit
) {
    SettingsRowCard(
        slug = "calendar",
        onClick = {
            if (connected) {
                if (!isSyncing) onSyncClick()
            } else {
                onConnectClick()
            }
        }
    ) {
        SettingsRowIcon(Icons.Filled.CalendarMonth)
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
            fontWeight = FontWeight.SemiBold,
            color = colorResource(R.color.nudgy_teal_dark)
        )
    }
}

/** A tappable row with title + subtitle (Statistics, BYOK, Privacy, Help, Memories, Delete). */
@Composable
fun SettingsActionRow(
    slug: String,
    title: String,
    subtitle: String,
    titleColor: Color = NudgyCharcoal,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    SettingsRowCard(slug = slug, onClick = onClick) {
        if (icon != null) SettingsRowIcon(icon)
        SettingsRowTexts(title = title, subtitle = subtitle, titleColor = titleColor)
        SettingsRowChevron()
    }
}

/**
 * Design fix 11 (SE-5) — the notifications card, prototype order:
 * Task reminders, Repeat until done, Morning plan nudge, then
 * Sound & Haptics (kept as the 4th row — the prototype has no
 * sound row, but removing it would silently turn sound back on for
 * users who switched it off; behaviour wins over design here).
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
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_notifications"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            NotificationToggleRow(
                icon = Icons.Filled.Notifications,
                title = stringResource(R.string.settings_task_reminders_title),
                subtitle = stringResource(R.string.settings_task_reminders_sub),
                checked = taskRemindersEnabled,
                onCheckedChange = onTaskRemindersChange,
                testTag = "settings_task_reminders_switch"
            )
            Spacer(modifier = Modifier.height(12.dp))
            NotificationToggleRow(
                icon = Icons.Filled.AccessTime,
                title = stringResource(R.string.settings_repeat_until_done_title),
                subtitle = stringResource(R.string.settings_repeat_until_done_sub),
                checked = repeatUntilDoneEnabled,
                onCheckedChange = onRepeatUntilDoneChange,
                testTag = "settings_repeat_until_done_switch"
            )
            Spacer(modifier = Modifier.height(12.dp))
            NotificationToggleRow(
                icon = Icons.Filled.WbSunny,
                title = stringResource(R.string.settings_morning_plan_title),
                subtitle = stringResource(R.string.settings_morning_plan_sub),
                checked = morningBriefEnabled,
                onCheckedChange = onMorningBriefChange,
                testTag = "settings_morning_plan_switch"
            )
            Spacer(modifier = Modifier.height(12.dp))
            NotificationToggleRow(
                icon = Icons.Filled.VolumeUp,
                title = stringResource(R.string.settings_sound_title),
                subtitle = stringResource(R.string.settings_sound_sub),
                checked = soundEnabled,
                onCheckedChange = onSoundChange,
                testTag = "settings_sound_switch"
            )
        }
    }
}

/** One toggle row inside the notifications card (icon + texts + Switch). */
@Composable
private fun NotificationToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SettingsRowIcon(icon)
        SettingsRowTexts(title = title, subtitle = subtitle)
        Switch(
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
 */
@Composable
fun SettingsGeminiKeyRow(
    byokKey: String,
    onSaveByokKey: (String) -> Unit,
    onResetByokKey: () -> Unit
) {
    var input by remember(byokKey) { mutableStateOf(byokKey) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_gemini_key"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.settings_gemini_key_title),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal
            )
            Text(
                text = stringResource(R.string.settings_gemini_key_body),
                fontSize = 12.5.sp,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(12.dp))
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
                            color = NudgyMuted
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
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
                    modifier = Modifier.testTag("settings_gemini_key_save"),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorResource(R.color.nudgy_teal_soft),
                        contentColor = colorResource(R.color.nudgy_teal_dark)
                    )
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
}

/**
 * Sprint 6-2 — the Appearance row (spec §2 Q9=(a)).
 * Sprint 7 — the prototype's inline Light/Dark/System seg (the
 * S6-2 AppearanceDialog is gone: same preference write, no dialog
 * in between — the Templates/Groups inline precedent). The subtitle
 * is the prototype's static line; the selected pill shows the
 * current mode. Pill testTags keep the dialog rows' names
 * (`settings_theme_<mode>`) so the contract carries over.
 */
@Composable
fun SettingsAppearanceRow(
    themeMode: String,
    onThemeModeChange: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_appearance"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.settings_section_appearance),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                color = NudgyCharcoal
            )
            Text(
                text = stringResource(R.string.settings_appearance_hint),
                fontSize = 12.5.sp,
                color = NudgyMuted
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = colorResource(R.color.nudgy_track),
                        shape = CircleShape
                    )
                    .padding(4.dp)
            ) {
                for ((mode, labelRes) in listOf(
                    SettingsPreferences.THEME_LIGHT to R.string.settings_theme_light,
                    SettingsPreferences.THEME_DARK to R.string.settings_theme_dark,
                    SettingsPreferences.THEME_SYSTEM to R.string.settings_theme_system_short
                )) {
                    val selected = themeMode == mode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .then(
                                if (selected) Modifier.shadow(1.dp, CircleShape) else Modifier
                            )
                            .background(
                                color = if (selected) Color.White else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { onThemeModeChange(mode) }
                            .testTag("settings_theme_$mode")
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) NudgyCharcoal else NudgyMuted
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sprint 6-2 — the Language row (spec §2 Q10=(a)).
 *
 * Shows the current UI language; tapping opens the Language
 * dialog (English / বাংলা). Bengali strings cover the Settings
 * screen + the main screens (Today/Tasks/navigation) this sprint;
 * the rest of the app follows later.
 */
@Composable
fun SettingsLanguageRow(
    language: String,
    onClick: () -> Unit
) {
    SettingsRowCard(slug = "language", onClick = onClick) {
        SettingsRowIcon(Icons.Filled.Language)
        SettingsRowTexts(
            title = stringResource(R.string.settings_section_language),
            subtitle = if (language == SettingsPreferences.LANGUAGE_BENGALI) {
                stringResource(R.string.settings_language_bengali)
            } else {
                stringResource(R.string.settings_language_english)
            }
        )
        SettingsRowChevron()
    }
}

/**
 * Sprint 6-6 (step 4d) — the App lock row (spec §2 Q6=(a), §8).
 *
 * One Switch on the `appLockEnabled` preference (step 4a key,
 * default OFF). The Switch is the only control: the enable-time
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
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_app_lock"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            SettingsRowIcon(Icons.Filled.Lock)
            SettingsRowTexts(
                title = stringResource(R.string.settings_section_app_lock),
                subtitle = if (appLockEnabled) {
                    stringResource(R.string.settings_app_lock_on_sub)
                } else {
                    stringResource(R.string.settings_app_lock_off_sub)
                }
            )
            Switch(
                checked = appLockEnabled,
                onCheckedChange = onAppLockChange,
                modifier = Modifier.testTag("settings_app_lock_switch")
            )
        }
    }
}

/**
 * Sprint 6-6 (step 4d) — the Backup & restore row (spec §2 Q7=(a),
 * §8).
 *
 * One card, two tappable rows (the notifications card's shape):
 * Export writes the versioned JSON document to a file the user
 * picks (step 4b), Restore merges one back with id-merge, no
 * duplicates (step 4c). Each inner row carries its own clickable
 * + testTag ON the clickable row itself (the clickable-merging
 * rule) — the outer card has no onClick. The SAF pickers are
 * device-gated; the rows only report the tap.
 */
@Composable
fun SettingsDataRow(
    onExportClick: () -> Unit,
    onRestoreClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_data"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onExportClick() }
                    .testTag("settings_export_row")
            ) {
                SettingsRowIcon(Icons.Filled.Download)
                SettingsRowTexts(
                    title = stringResource(R.string.settings_export_title),
                    subtitle = stringResource(R.string.settings_export_sub)
                )
                SettingsRowChevron()
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onRestoreClick() }
                    .testTag("settings_restore_row")
            ) {
                SettingsRowIcon(Icons.Filled.Restore)
                SettingsRowTexts(
                    title = stringResource(R.string.settings_restore_title),
                    subtitle = stringResource(R.string.settings_restore_sub)
                )
                SettingsRowChevron()
            }
        }
    }
}
