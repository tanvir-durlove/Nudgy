package com.nextgentool.nudgy.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.NudgyMemoryEntity
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDeleteBorder
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import kotlinx.coroutines.flow.SharedFlow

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
                // Design Batch 7 (D8): skeleton radius follows the
                // task-row spec (18), not the card radius (22).
                shape = NudgyTokens.rowRadius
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
 * Design Batch 3 — Settings regrouped into the prototype's
 * structure: untitled profile card + six titled group cards
 * (General, Notifications, Language, Connected & AI, Security &
 * data, About), rows in prototype order, full-bleed hairline
 * dividers, then the Sign-out ghost block (signed-in only), the
 * Delete block and the footer. The card-per-row layout with 15
 * section headers is gone; every `settings_row_<slug>` testTag
 * and every callback is unchanged. Guest Sign-in is a block teal
 * pill under the profile card (D2); Weekly review sits in
 * General #4 with the bar-chart icon (D2); no Appearance row
 * (dark locked to light — an "Appearance & language" title would
 * lie, so the Language group is titled "Language").
 *
 * Group geometry (prototype `.sgroup` / `.sgroup-title`): white
 * card r22, padding 0 (rows own their 15x16 padding), elevation
 * 0 + 1dp border (Batch 1 rule); title 13sp/700 uppercase,
 * letter-spacing .05em, sub colour, inset 4dp. CSS margins
 * collapse, so the rendered gap previous-card -> title is 20dp
 * total and title -> card is 8dp — stated exactly here, never
 * 20 + 14.
 */
@Composable
private fun SettingsGroupTitle(title: String, slug: String) {
    Text(
        text = title.uppercase(),
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.65.sp,
        color = NudgyMuted,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_group_$slug")
            .padding(start = 4.dp, top = 20.dp, bottom = 8.dp)
    )
}

/** One prototype `.sgroup` card: white r22, pad 0, hairline rows inside. */
@Composable
private fun SettingsGroupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
fun SettingsShell(
    // Sprint 4-4 — the Settings entry to the weekly review screen
    // (spec §7, Q9=(a)). Defaults to no-op so older call sites keep
    // compiling.
    onWeeklyReviewClick: () -> Unit = {},
    // Sprint 7 — the Statistics row (prototype General group):
    // opens the Stats screen (NudgyRoute.Stats, PR #141).
    // Defaults to no-op so older call sites keep compiling.
    onStatisticsClick: () -> Unit = {},
    // Design fix 7 — the Widget row (prototype General group, after
    // Statistics): opens the Widget preview screen
    // (NudgyRoute.Widget). Defaults to no-op so older call sites
    // keep compiling.
    onWidgetClick: () -> Unit = {},
    // Sprint 6-1 — the wired rows (spec §4–§5). All defaulted so the
    // shell test (no params) still renders every group: with no
    // user the profile/sign-in rows render the guest state.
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
    // (spec §2 Q8/Q9/Q10). Defaults keep the shell test (no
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
    // restore taps (spec §2 Q6/Q7, §8). Defaults keep the shell
    // test (no params) rendering: lock OFF, taps no-op.
    appLockEnabled: Boolean = false,
    onAppLockChange: (Boolean) -> Unit = {},
    onExportClick: () -> Unit = {},
    onRestoreClick: () -> Unit = {},
    // Step 2-2 — Profile Edit (name only): the rename dialog state
    // + the rename flow (same shape as the delete dialog above).
    // Defaults keep the shell test (no params) rendering: the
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
    // gone in Sprint 7 — dark-lock removed the row entirely.)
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
    // Settings is a bottom-nav destination, so there is no
    // backbar — the prototype's title is the 21sp/800 "Settings"
    // heading, margin 4 0 14, profile card immediately below.
    // Scrollable: six group cards do not fit one screen. No
    // shimmer anywhere on this screen (S5 blink guard).
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            // Batch 9: prototype .screen top 6, sides 18; bottom
            // unchanged (Scaffold-cleared).
            .padding(
                start = NudgyTokens.screenPadding,
                end = NudgyTokens.screenPadding,
                top = 6.dp,
                bottom = NudgyTokens.screenPadding
            )
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            fontSize = 21.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            color = NudgyCharcoal,
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
        )
        // Profile card (untitled), then the guest sign-in pill.
        SettingsGroupCard {
            SettingsProfileRow(
                user = user,
                onEditNameClick = { showRenameDialog = true }
            )
        }
        if (isGuest) {
            Spacer(modifier = Modifier.height(14.dp))
            SettingsSignInRow(
                isGuest = isGuest,
                onSignInClick = onSignInClick
            )
        }
        // General: Statistics, Home-screen widget, Memories,
        // Weekly review (D2 — prototype-silent, General #4).
        SettingsGroupTitle(
            title = stringResource(R.string.settings_group_general),
            slug = "general"
        )
        SettingsGroupCard {
            SettingsActionRow(
                slug = "statistics",
                title = stringResource(R.string.settings_section_statistics),
                subtitle = stringResource(R.string.settings_section_statistics_sub),
                icon = NudgyIcons.BarChart,
                onClick = onStatisticsClick
            )
            SettingsRowDivider()
            SettingsActionRow(
                slug = "widget",
                title = stringResource(R.string.settings_section_widget),
                subtitle = stringResource(R.string.settings_section_widget_sub),
                icon = NudgyIcons.Widget,
                onClick = onWidgetClick
            )
            SettingsRowDivider()
            // Memories: app sub (learned facts — never the
            // prototype's "Days you completed everything") with
            // the "N saved" value slot (D9).
            SettingsActionRow(
                slug = "memories",
                title = stringResource(R.string.settings_section_memories),
                subtitle = stringResource(R.string.settings_section_memories_sub),
                icon = NudgyIcons.Heart,
                value = stringResource(R.string.settings_memories_saved_value, memories.size),
                onClick = { showMemoriesDialog = true }
            )
            SettingsRowDivider()
            SettingsActionRow(
                slug = "weekly_review",
                title = stringResource(R.string.settings_section_weekly_review),
                subtitle = stringResource(R.string.settings_weekly_review_sub),
                icon = NudgyIcons.BarChart,
                rowTestTag = "settings_weekly_review",
                onClick = onWeeklyReviewClick
            )
        }
        // Notifications: the four toggle rows (Sound & Haptics
        // kept — K4, removing it would silently re-enable sound).
        SettingsGroupTitle(
            title = stringResource(R.string.settings_section_notifications),
            slug = "notifications"
        )
        SettingsGroupCard {
            SettingsNotificationsRow(
                taskRemindersEnabled = taskRemindersEnabled,
                repeatUntilDoneEnabled = repeatUntilDoneEnabled,
                morningBriefEnabled = morningBriefEnabled,
                soundEnabled = soundEnabled,
                onTaskRemindersChange = onTaskRemindersChange,
                onRepeatUntilDoneChange = onRepeatUntilDoneChange,
                onMorningBriefChange = onMorningBriefChange,
                onSoundChange = onSoundChange
            )
        }
        // Language (title reuses the existing key, D2). Dark-lock
        // (2026-12-03): no Appearance row — the app is light-only,
        // so there is no theme to pick. themeMode/onThemeModeChange
        // params stay (inert) so the picker can return with a
        // designed dark theme without re-plumbing NavHost.
        SettingsGroupTitle(
            title = stringResource(R.string.settings_section_language),
            slug = "language"
        )
        SettingsGroupCard {
            SettingsLanguageRow(
                language = language,
                onClick = { showLanguageDialog = true }
            )
        }
        // Connected & AI: Google Calendar, Gemini key inline
        // (blank-Save = reset behaviour kept).
        SettingsGroupTitle(
            title = stringResource(R.string.settings_group_connected_ai),
            slug = "connected_ai"
        )
        SettingsGroupCard {
            SettingsCalendarRow(
                connected = calendarConnected,
                isSyncing = isCalendarSyncing,
                onConnectClick = onCalendarConnectClick,
                onSyncClick = onCalendarSyncClick
            )
            SettingsRowDivider()
            SettingsGeminiKeyRow(
                byokKey = byokKey,
                onSaveByokKey = onSaveByokKey,
                onResetByokKey = onResetByokKey
            )
        }
        // Security & data: App lock, Export, Restore.
        SettingsGroupTitle(
            title = stringResource(R.string.settings_group_security_data),
            slug = "security_data"
        )
        SettingsGroupCard {
            SettingsAppLockRow(
                appLockEnabled = appLockEnabled,
                onAppLockChange = onAppLockChange
            )
            SettingsRowDivider()
            SettingsDataRow(
                onExportClick = onExportClick,
                onRestoreClick = onRestoreClick
            )
        }
        // About: Privacy Policy (sub kept, D9), Help & feedback
        // (sub is the email, D9), Replay the tour.
        SettingsGroupTitle(
            title = stringResource(R.string.settings_group_about),
            slug = "about"
        )
        SettingsGroupCard {
            SettingsActionRow(
                slug = "privacy",
                title = stringResource(R.string.settings_section_privacy),
                subtitle = stringResource(R.string.settings_section_privacy_sub),
                icon = NudgyIcons.ShieldCheck,
                onClick = onPrivacyClick
            )
            SettingsRowDivider()
            SettingsActionRow(
                slug = "help_feedback",
                title = stringResource(R.string.settings_section_help_feedback),
                subtitle = stringResource(R.string.settings_section_help_feedback_sub),
                icon = NudgyIcons.Help,
                onClick = onHelpFeedbackClick
            )
            SettingsRowDivider()
            SettingsActionRow(
                slug = "onboarding",
                title = stringResource(R.string.settings_section_onboarding),
                subtitle = stringResource(R.string.settings_section_onboarding_sub),
                icon = NudgyIcons.Book,
                onClick = onShowOnboardingClick
            )
        }
        // Sign-out ghost block (signed-in only; no confirm modal —
        // D9 defers that behaviour change), then the Delete block:
        // red text on a white pill, 1.5dp #F3C2B8 border (D9).
        Spacer(modifier = Modifier.height(14.dp))
        if (!isGuest) {
            OutlinedButton(
                onClick = onSignOutClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .testTag("settings_sign_out_button"),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, NudgyCardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = NudgyCharcoal
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_sign_out),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        OutlinedButton(
            onClick = { showDeleteDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .testTag("settings_row_delete_account"),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.5.dp, NudgyDeleteBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = NudgyError
            ),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_section_delete_account),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
        }
        // Design fix 24 (SE-15) — the footer (prototype-verbatim
        // minus "Design prototype": the app is a real product in
        // closed test, so that phrase would be a lie). Copy
        // unchanged in Batch 3; geometry tiny 12sp centred mt14.
        Text(
            text = stringResource(R.string.settings_footer),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = NudgyMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp)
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
