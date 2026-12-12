package com.nextgentool.nudgy.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.NudgyMemoryEntity
import kotlinx.coroutines.flow.SharedFlow
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.theme.NudgyError

/**
 * Sprint 0 — shell screens for the scratch rebuild (v2).
 *
 * Placeholders only: each destination shows its title + skeleton
 * loading rows. Sprint 1+ fills each shell with the real screen.
 * Content must arrive in steps with skeleton/shimmer covering the
 * load — never pop in all at once (the feel rule).
 */

@Composable
private fun ShellScaffold(
    title: String,
    note: String,
    // Sprint 4-4 — a real row above the note (the Settings weekly
    // review entry). Null on the other shells: they stay placeholders.
    content: @Composable (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .padding(NudgyTokens.screenPadding),
        verticalArrangement = Arrangement.Top
    ) {
        Text(text = title, color = NudgyCharcoal)
        Spacer(modifier = Modifier.height(16.dp))
        NudgyStaticPlaceholderRow()
        Spacer(modifier = Modifier.height(12.dp))
        NudgyStaticPlaceholderRow()
        Spacer(modifier = Modifier.height(12.dp))
        NudgyStaticPlaceholderRow()
        Spacer(modifier = Modifier.height(16.dp))
        content?.invoke()
        Text(text = note, color = NudgyMuted)
    }
}

/** Shimmer placeholder: a pulsing rounded box (skeleton loading). */
@Composable
fun NudgySkeletonRow() {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .alpha(alpha)
            .background(
                color = NudgyTrack,
                shape = NudgyTokens.cardRadius
            )
    )
}

/**
 * Sprint 5 fix round — STATIC placeholder row for the shell screens
 * (device test on ci-792: the Settings placeholder's shimmer pulsed
 * dim/bright forever, which reads as a blinking light). The real
 * Settings screen lands in Sprint 6; until then the placeholder
 * stands still. [NudgySkeletonRow] keeps its shimmer for REAL
 * transient loading (Plan/Tasks/Today) — never use it for a
 * permanent screen.
 */
@Composable
fun NudgyStaticPlaceholderRow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(72.dp)
            .testTag("settings_placeholder_row")
            .alpha(0.6f)
            .background(
                color = NudgyTrack,
                shape = NudgyTokens.cardRadius
            )
    )
}

@Composable
fun CalendarShell() = ShellScaffold(
    title = "Calendar",
    note = "Sprint 2 fills this in: Google / Outlook sync, time blocking, drag to slot."
)

/**
 * Sprint 6-0 — the Settings sections (foundation shell, spec §4).
 *
 * One section per spec §4 entry, in the v1 sheet's order. S6-1
 * wired profile/sign-in, Memories, BYOK, Privacy, Help & feedback
 * and calendar; S6-2 wired notifications, Appearance and language
 * — no stub row remains on this screen (SettingsStubRow stays
 * only as the `else` fallback in the shell's `when`).
 * The section headers + rows are the contract the later sub-PRs
 * fill in — a later PR replaces a stub row's onClick/behaviour, it
 * never re-lays-out the screen.
 *
 * Sprint 6-2 — the titles/subtitles are string resources (the
 * language setting renders them in বাংলা when "bn" is chosen).
 */
private data class SettingsSection(
    val slug: String,
    val titleRes: Int,
    val subtitleRes: Int
)

private val SETTINGS_SECTIONS = listOf(
    SettingsSection("profile", R.string.settings_section_profile, R.string.settings_section_profile_sub),
    SettingsSection("sign_in", R.string.settings_section_sign_in, R.string.settings_section_sign_in_sub),
    // Sprint 7 — Statistics (prototype scr-settings, General group):
    // NEW in this task — no such row existed before (the brief's
    // "keep the current destination" assumed one; there was none).
    // It opens the Stats screen (PR #141), wired via
    // onStatisticsClick below.
    SettingsSection("statistics", R.string.settings_section_statistics, R.string.settings_section_statistics_sub),
    // Design fix 7 — Widget preview (prototype scr-settings, General
    // group, after Statistics): opens the Widget screen, wired via
    // onWidgetClick below.
    SettingsSection("widget", R.string.settings_section_widget, R.string.settings_section_widget_sub),
    SettingsSection("notifications", R.string.settings_section_notifications, R.string.settings_section_notifications_sub),
    SettingsSection("language", R.string.settings_section_language, R.string.settings_section_language_sub),
    // Sprint 6-6 (step 4d) — the app lock + backup & restore rows
    // (spec §2 Q6/Q7, §8): same section pattern, after language.
    SettingsSection("app_lock", R.string.settings_section_app_lock, R.string.settings_section_app_lock_sub),
    SettingsSection("data", R.string.settings_section_data, R.string.settings_section_data_sub),
    SettingsSection("calendar", R.string.settings_section_calendar, R.string.settings_section_calendar_sub),
    SettingsSection("gemini_key", R.string.settings_section_gemini_key, R.string.settings_section_gemini_key_sub),
    SettingsSection("privacy", R.string.settings_section_privacy, R.string.settings_section_privacy_sub),
    SettingsSection("help_feedback", R.string.settings_section_help_feedback, R.string.settings_section_help_feedback_sub),
    // Sprint 6-3 — the tutorial re-view (spec §6): its own row right
    // after Help & feedback (the help area), same section pattern.
    SettingsSection("onboarding", R.string.settings_section_onboarding, R.string.settings_section_onboarding_sub),
    SettingsSection("memories", R.string.settings_section_memories, R.string.settings_section_memories_sub),
    SettingsSection("delete_account", R.string.settings_section_delete_account, R.string.settings_section_delete_account_sub)
)

@Composable
private fun SettingsSectionHeader(title: String, slug: String) {
    // Sprint 7 — the prototype's group title: 13sp/700, uppercase,
    // tracked, muted (was labelLarge, 16dp top padding).
    Text(
        text = title.uppercase(),
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        color = NudgyMuted,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_section_$slug")
            .padding(start = 4.dp, top = 20.dp, bottom = 8.dp)
    )
}

/** Inert stub row — S6-1/S6-2 replace it with the real row. No onClick: it does nothing. */
@Composable
private fun SettingsStubRow(section: SettingsSection) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_row_${section.slug}"),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(section.titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = NudgyCharcoal
                )
                Text(
                    text = stringResource(section.subtitleRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = NudgyMuted
                )
            }
            Text(
                text = stringResource(R.string.shell_soon),
                style = MaterialTheme.typography.bodySmall,
                color = NudgyMuted
            )
        }
    }
}

@Composable
fun SettingsShell(
    // Sprint 4-4 — the Settings entry to the weekly review screen
    // (spec §7, Q9=(a)). Defaults to no-op so older call sites keep
    // compiling.
    onWeeklyReviewClick: () -> Unit = {},
    // Sprint 7 — the Statistics row (new section, prototype General
    // group): opens the Stats screen (NudgyRoute.Stats, PR #141).
    // Defaults to no-op so older call sites keep compiling.
    onStatisticsClick: () -> Unit = {},
    // Design fix 7 — the Widget row (prototype General group, after
    // Statistics): opens the Widget preview screen
    // (NudgyRoute.Widget). Defaults to no-op so older call sites
    // keep compiling.
    onWidgetClick: () -> Unit = {},
    // Sprint 6-1 — the wired rows (spec §4–§5). All defaulted so the
    // S6-0 shell test (no params) still renders one row per section:
    // with no user the profile/sign-in rows render the guest state.
    user: NudgyUser? = null,
    memories: List<NudgyMemoryEntity> = emptyList(),
    byokKey: String = "",
    calendarConnected: Boolean = false,
    isCalendarSyncing: Boolean = false,
    isDeleting: Boolean = false,
    deleteCompleted: SharedFlow<Unit>? = null,
    onSignInClick: () -> Unit = {},
    onSignOutClick: () -> Unit = {},
    onDeleteAccountClick: () -> Unit = {},
    onCalendarConnectClick: () -> Unit = {},
    onCalendarSyncClick: () -> Unit = {},
    onSaveByokKey: (String) -> Unit = {},
    onResetByokKey: () -> Unit = {},
    onPrivacyClick: () -> Unit = {},
    onHelpFeedbackClick: () -> Unit = {},
    onAddMemory: (String) -> Unit = {},
    onDeleteMemory: (String) -> Unit = {},
    // Sprint 6-2 — the notifications / appearance / language state
    // (spec §2 Q8/Q9/Q10). Defaults keep the S6-0 shell test (no
    // params) rendering: all toggles ON, light theme (dark-locked),
    // English.
    // Design fix 11 (SE-5) — the two new notification toggles.
    taskRemindersEnabled: Boolean = true,
    repeatUntilDoneEnabled: Boolean = true,
    morningBriefEnabled: Boolean = true,
    soundEnabled: Boolean = true,
    themeMode: String = SettingsPreferences.THEME_SYSTEM,
    language: String = SettingsPreferences.LANGUAGE_ENGLISH,
    onTaskRemindersChange: (Boolean) -> Unit = {},
    onRepeatUntilDoneChange: (Boolean) -> Unit = {},
    onMorningBriefChange: (Boolean) -> Unit = {},
    onSoundChange: (Boolean) -> Unit = {},
    onThemeModeChange: (String) -> Unit = {},
    onLanguageChange: (String) -> Unit = {},
    // Sprint 6-6 (step 4d) — the app lock toggle + the backup &
    // restore taps (spec §2 Q6/Q7, §8). Defaults keep the S6-0
    // shell test (no params) rendering: lock OFF, taps no-op.
    appLockEnabled: Boolean = false,
    onAppLockChange: (Boolean) -> Unit = {},
    onExportClick: () -> Unit = {},
    onRestoreClick: () -> Unit = {},
    // Step 2-2 — Profile Edit (name only): the rename dialog state
    // + the rename flow (same shape as the delete dialog above).
    // Defaults keep the S6-0 shell test (no params) rendering: the
    // Edit button is a no-op and no dialog opens.
    isRenaming: Boolean = false,
    renameCompleted: SharedFlow<Unit>? = null,
    onEditDisplayName: (String) -> Unit = {},
    // Sprint 6-3 — the tutorial re-view (spec §6): opens the same
    // OnboardingScreen over the app; the row is inert in tests that
    // render the shell with no params (default no-op).
    onShowOnboardingClick: () -> Unit = {}
) {
    // Sprint 6-1 — dialog state lives in the shell; the dialogs
    // themselves are in SettingsDialogs.kt (v1 texts verbatim).
    // (No BYOK dialog any more — design fix 11 made the Gemini key
    // an inline field, SE-8.)
    var showMemoriesDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    // Step 2-2 — the Profile Edit dialog.
    var showRenameDialog by remember { mutableStateOf(false) }
    // Sprint 6-2 — the Language dialog. (The Appearance dialog is
    // gone in Sprint 7 — the row is an inline seg now.)
    var showLanguageDialog by remember { mutableStateOf(false) }
    // The delete dialog closes on success (v1 C7: it stays up while
    // the deletion runs, and a failure keeps it open for a retry).
    LaunchedEffect(deleteCompleted) {
        deleteCompleted?.collect { showDeleteDialog = false }
    }
    // Step 2-2 — same shape: the rename dialog closes only on
    // success; a failure keeps it open for a retry.
    LaunchedEffect(renameCompleted) {
        renameCompleted?.collect { showRenameDialog = false }
    }
    val isGuest = user == null || user.isGuest
    // Sprint 6-0 — the real Settings structure (spec §4): the
    // static placeholder rows are gone (the S5 fix-round blink
    // guard stays relevant — no shimmer anywhere on this screen).
    // Scrollable: fifteen sections + the Weekly review row do not
    // fit one screen. The Weekly review row is unchanged from
    // Sprint 4-4 (same testTag, same behaviour). Settings is a
    // bottom-nav destination, so there is no backbar — the
    // prototype's title is the 21sp/800 "Settings" heading.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .padding(NudgyTokens.screenPadding)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold,
            color = NudgyCharcoal,
            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
        )
        for (section in SETTINGS_SECTIONS) {
            // Design fix 11 (SE-13) — a signed-in user has no sign_in
            // section at all (header included): sign-out lives in the
            // ghost button at the bottom instead.
            if (section.slug == "sign_in" && !isGuest) continue
            SettingsSectionHeader(title = stringResource(section.titleRes), slug = section.slug)
            // Sprint 6-1 — the wired sections replace their stub row
            // with the real row (same `settings_row_<slug>` testTag).
            // Sprint 6-2 — notifications/appearance/language are wired
            // now; no stub row remains on this screen.
            when (section.slug) {
                "profile" -> SettingsProfileRow(
                    user = user,
                    onEditNameClick = { showRenameDialog = true }
                )
                "sign_in" -> SettingsSignInRow(
                    isGuest = isGuest,
                    onSignInClick = onSignInClick
                )
                // Sprint 7 — Statistics (new section): opens the Stats
                // screen via onStatisticsClick (NavHost wires it to
                // NudgyRoute.Stats).
                "statistics" -> SettingsActionRow(
                    slug = "statistics",
                    title = stringResource(R.string.settings_section_statistics),
                    subtitle = stringResource(R.string.settings_section_statistics_sub),
                    icon = Icons.Filled.BarChart,
                    onClick = onStatisticsClick
                )
                // Design fix 7 — Widget preview (new section): opens
                // the Widget screen via onWidgetClick (NavHost wires
                // it to NudgyRoute.Widget).
                "widget" -> SettingsActionRow(
                    slug = "widget",
                    title = stringResource(R.string.settings_section_widget),
                    subtitle = stringResource(R.string.settings_section_widget_sub),
                    icon = Icons.Filled.Widgets,
                    onClick = onWidgetClick
                )
                "notifications" -> SettingsNotificationsRow(
                    taskRemindersEnabled = taskRemindersEnabled,
                    repeatUntilDoneEnabled = repeatUntilDoneEnabled,
                    morningBriefEnabled = morningBriefEnabled,
                    soundEnabled = soundEnabled,
                    onTaskRemindersChange = onTaskRemindersChange,
                    onRepeatUntilDoneChange = onRepeatUntilDoneChange,
                    onMorningBriefChange = onMorningBriefChange,
                    onSoundChange = onSoundChange
                )
                // Dark-lock (2026-12-03): the Appearance picker is gone —
                // the app is light-only, so there is no theme to pick.
                // The "appearance" section itself was removed from the
                // sections list above; themeMode/onThemeModeChange params
                // stay (inert) so the picker can return with a designed
                // dark theme without re-plumbing NavHost.
                "language" -> SettingsLanguageRow(
                    language = language,
                    onClick = { showLanguageDialog = true }
                )
                "app_lock" -> SettingsAppLockRow(
                    appLockEnabled = appLockEnabled,
                    onAppLockChange = onAppLockChange
                )
                "data" -> SettingsDataRow(
                    onExportClick = onExportClick,
                    onRestoreClick = onRestoreClick
                )
                "calendar" -> SettingsCalendarRow(
                    connected = calendarConnected,
                    isSyncing = isCalendarSyncing,
                    onConnectClick = onCalendarConnectClick,
                    onSyncClick = onCalendarSyncClick
                )
                // Design fix 11 (SE-8) — the Gemini key is an inline
                // field now (no dialog): the row carries the key.
                "gemini_key" -> SettingsGeminiKeyRow(
                    byokKey = byokKey,
                    onSaveByokKey = onSaveByokKey,
                    onResetByokKey = onResetByokKey
                )
                "privacy" -> SettingsActionRow(
                    slug = "privacy",
                    title = stringResource(R.string.settings_section_privacy),
                    subtitle = stringResource(R.string.settings_section_privacy_sub),
                    icon = Icons.Filled.Shield,
                    onClick = onPrivacyClick
                )
                "help_feedback" -> SettingsActionRow(
                    slug = "help_feedback",
                    title = stringResource(R.string.settings_section_help_feedback),
                    subtitle = stringResource(R.string.settings_section_help_feedback_sub),
                    icon = Icons.Filled.Help,
                    onClick = onHelpFeedbackClick
                )
                "onboarding" -> SettingsActionRow(
                    slug = "onboarding",
                    title = stringResource(R.string.settings_section_onboarding),
                    subtitle = stringResource(R.string.settings_section_onboarding_sub),
                    icon = Icons.Filled.MenuBook,
                    onClick = onShowOnboardingClick
                )
                "memories" -> SettingsActionRow(
                    slug = "memories",
                    title = stringResource(R.string.settings_section_memories),
                    subtitle = if (memories.isEmpty()) stringResource(R.string.settings_memories_empty)
                    else stringResource(R.string.settings_memories_facts, memories.size),
                    icon = Icons.Filled.Favorite,
                    onClick = { showMemoriesDialog = true }
                )
                "delete_account" -> SettingsActionRow(
                    slug = "delete_account",
                    title = stringResource(R.string.settings_section_delete_account),
                    subtitle = stringResource(R.string.settings_section_delete_account_sub),
                    titleColor = NudgyError,
                    onClick = { showDeleteDialog = true }
                )
                else -> SettingsStubRow(section = section)
            }
            // Design fix 11 (SE-13) — the full-width ghost Sign out
            // button: after Memories, before Delete account (the
            // prototype's order). Signed-in only; guests never see it.
            if (section.slug == "memories" && !isGuest) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onSignOutClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .testTag("settings_sign_out_button"),
                    shape = RoundedCornerShape(100.dp),
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = NudgyCharcoal
                    )
                ) {
                    Text(
                        text = stringResource(R.string.settings_sign_out),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
        SettingsSectionHeader(title = stringResource(R.string.settings_section_weekly_review), slug = "weekly_review")
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_weekly_review"),
            shape = NudgyTokens.cardRadius,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = NudgyTokens.cardElevation,
            border = BorderStroke(1.dp, NudgyCardBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onWeeklyReviewClick() }
                    .padding(16.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_section_weekly_review),
                        style = MaterialTheme.typography.titleMedium,
                        color = NudgyCharcoal
                    )
                    Text(
                        text = stringResource(R.string.settings_weekly_review_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = NudgyMuted
                    )
                }
                Text(
                    text = "›",
                    fontSize = 20.sp,
                    color = NudgyMuted
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        // Design fix 24 (SE-15) — the footer (prototype-verbatim
        // minus "Design prototype": the app is a real product in
        // closed test, so that phrase would be a lie).
        Text(
            text = stringResource(R.string.settings_footer),
            fontSize = 12.sp,
            color = NudgyMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_footer")
        )
    }
    // Sprint 6-1 — the dialogs (v1 texts verbatim, SettingsDialogs.kt).
    if (showMemoriesDialog) {
        MemoriesDialog(
            memories = memories,
            onAddMemory = onAddMemory,
            onDeleteMemory = onDeleteMemory,
            onDismiss = { showMemoriesDialog = false }
        )
    }
    if (showDeleteDialog) {
        DeleteAccountDialog(
            isDeleting = isDeleting,
            onConfirm = onDeleteAccountClick,
            onDismiss = { showDeleteDialog = false }
        )
    }
    // Step 2-2 — the Profile Edit dialog (name only, no photo).
    if (showRenameDialog) {
        ProfileEditDialog(
            initialName = user?.displayName ?: "",
            isSaving = isRenaming,
            onSave = { name -> onEditDisplayName(name) },
            onDismiss = { showRenameDialog = false }
        )
    }
    // Sprint 6-2 — the Language dialog (SettingsDialogs.kt).
    // (No Appearance dialog any more — Sprint 7 inline seg.)
    if (showLanguageDialog) {
        LanguageDialog(
            currentLanguage = language,
            onSelect = { code ->
                onLanguageChange(code)
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false }
        )
    }
}
