package com.nextgentool.nudgy.ui.sheets

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.auth.AuthManager
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.NudgyMemoryEntity
import com.nextgentool.nudgy.ui.components.NudgyInsightCard
import com.nextgentool.nudgy.ui.components.NudgyToast
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyAvatarGold
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPeach
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import kotlinx.coroutines.CoroutineScope

private const val PRIVACY_POLICY_URL = "https://tanvir-durlove.github.io/nudgy/privacy-policy.html"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YourNudgySheet(
    user: NudgyUser,
    authManager: AuthManager,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    memories: List<NudgyMemoryEntity> = emptyList(),
    onAddMemory: (String) -> Unit = {},
    onDeleteMemory: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    onNavigateCalendar: () -> Unit = {}
    // Dark-lock (2026-12-03): no themeMode / onThemeModeChange —
    // the Appearance picker is gone; the app is light-only.
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settingsPrefs = remember { context.getSharedPreferences("nudgy_settings", android.content.Context.MODE_PRIVATE) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var showNotificationsDialog by remember { mutableStateOf(false) }
    var showMemoriesDialog by remember { mutableStateOf(false) }
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var customApiKeyInput by remember { mutableStateOf(settingsPrefs.getString("custom_gemini_api_key", "") ?: "") }
    var newMemoryInput by remember { mutableStateOf("") }
    // C7: deletion progress — drives the Delete Forever button state
    // (progress label + disabled while the deletion runs).
    val isDeleting by authManager.isLoading.collectAsStateWithLifecycle()

    // i18n PR-5: toast texts resolved here — the sign-in / save
    // callbacks that show them are not composable scopes.
    val signedInToast = stringResource(R.string.your_nudgy_signed_in_google)
    val apiKeySavedToast = stringResource(R.string.your_nudgy_api_key_saved)
    val builtinAiToast = stringResource(R.string.your_nudgy_using_builtin_ai)

    var morningBriefEnabled by remember { mutableStateOf(true) }
    var reminderSoundEnabled by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NudgyCard,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header with Close Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.your_nudgy_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = NudgyCharcoal
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = NudgyCharcoal
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            if (user.isGuest) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFFFFF3E0),
                    border = androidx.compose.foundation.BorderStroke(1.2.dp, Color(0xFFFFB74D))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFFFE0B2)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "G",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        ),
                                        color = Color(0xFFE65100)
                                    )
                                }
                                Column {
                                    Text(
                                        text = stringResource(R.string.your_nudgy_guest_mode),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp
                                        ),
                                        color = NudgyCharcoal
                                    )
                                }
                            }

                            Switch(
                                checked = true,
                                onCheckedChange = { isChecked ->
                                    if (!isChecked) {
                                        val activity = context as? android.app.Activity
                                        if (activity != null) {
                                            authManager.signInWithGoogle(
                                                activity = activity,
                                                scope = scope,
                                                onSuccess = {
                                                    NudgyToast.show(signedInToast)
                                                }
                                            )
                                        }
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = NudgyPrimary
                                )
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        val activity = context as? android.app.Activity
                        Button(
                            onClick = {
                                if (activity != null) {
                                    authManager.signInWithGoogle(
                                        activity = activity,
                                        scope = scope,
                                        onSuccess = {
                                            NudgyToast.show(signedInToast)
                                        },
                                        onError = { error ->
                                            NudgyToast.show(error)
                                        }
                                    )
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary),
                            shape = RoundedCornerShape(100.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(id = com.nextgentool.nudgy.R.drawable.ic_google_logo),
                                contentDescription = stringResource(R.string.your_nudgy_google_logo_cd),
                                tint = Color.Unspecified,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.your_nudgy_sign_in_sync),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            )
                        }
                    }
                }
            } else {
                // Profile Card (Matches Figma Screenshot 1: pale yellow avatar circle + peach card)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = NudgyPeach
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(NudgyAvatarGold),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = user.initials,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                ),
                                color = NudgyCharcoal
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column {
                            Text(
                                text = user.displayName,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp
                                ),
                                color = NudgyCharcoal
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = user.email,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = NudgyMuted
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Menu Items List
            NudgyMenuItem(

                icon = Icons.Outlined.Notifications,
                title = stringResource(R.string.your_nudgy_notifications_reminders),
                onClick = { showNotificationsDialog = true }
            )
            HorizontalDivider(color = NudgyBorder.copy(alpha = 0.5f))

            NudgyMenuItem(
                icon = Icons.Outlined.CalendarMonth,
                title = stringResource(R.string.settings_section_calendar),
                onClick = {
                    onDismiss()
                    onNavigateCalendar()
                }
            )
            HorizontalDivider(color = NudgyBorder.copy(alpha = 0.5f))

            NudgyMenuItem(
                icon = Icons.Outlined.Key,
                title = stringResource(R.string.your_nudgy_gemini_byok_title),
                onClick = { showApiKeyDialog = true }
            )
            HorizontalDivider(color = NudgyBorder.copy(alpha = 0.5f))

            NudgyMenuItem(
                icon = Icons.Outlined.PrivacyTip,
                title = stringResource(R.string.signin_privacy_policy),
                onClick = {
                    onDismiss()
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL))
                    )
                }
            )

            Spacer(modifier = Modifier.height(22.dp))

            // "Nudgy remembers" Highlight Card
            NudgyInsightCard(
                title = stringResource(R.string.your_nudgy_remembers),
                subtitle = memories.firstOrNull()?.content ?: stringResource(R.string.your_nudgy_no_memories_yet),
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.settings_memories_facts, memories.size),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = NudgyAccent
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = stringResource(R.string.your_nudgy_view_memories_cd),
                            tint = NudgyPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                },
                onClick = { showMemoriesDialog = true }
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Account Actions (Sign Out & Delete Account)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        authManager.signOut(scope) {
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(100.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = NudgyCharcoal
                    )
                ) {
                    Text(stringResource(R.string.settings_sign_out))
                }

                TextButton(
                    onClick = { showDeleteConfirmDialog = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = Color(0xFFD32F2F)
                    )
                ) {
                    Text(stringResource(R.string.settings_section_delete_account))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showNotificationsDialog) {
        AlertDialog(
            onDismissRequest = { showNotificationsDialog = false },
            title = { Text(stringResource(R.string.your_nudgy_notification_preferences), fontWeight = FontWeight.Bold, color = NudgyCharcoal) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.your_nudgy_morning_brief_alert), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(stringResource(R.string.your_nudgy_morning_brief_sub), fontSize = 12.sp, color = NudgyMuted)
                        }
                        Switch(
                            checked = morningBriefEnabled,
                            onCheckedChange = { morningBriefEnabled = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = NudgyPrimary)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.your_nudgy_sound_haptics), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(stringResource(R.string.your_nudgy_sound_sub), fontSize = 12.sp, color = NudgyMuted)
                        }
                        Switch(
                            checked = reminderSoundEnabled,
                            onCheckedChange = { reminderSoundEnabled = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = NudgyPrimary)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showNotificationsDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary)
                ) {
                    Text(stringResource(R.string.common_done), color = Color.White)
                }
            }
        )
    }

    if (showMemoriesDialog) {
        AlertDialog(
            onDismissRequest = { showMemoriesDialog = false },
            title = {
                Text(stringResource(R.string.settings_memories_title), fontWeight = FontWeight.Bold, color = NudgyCharcoal)
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_memories_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = NudgyMuted
                    )

                    // Add new memory input
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            shape = NudgyTokens.fieldRadius,
                            value = newMemoryInput,
                            onValueChange = { newMemoryInput = it },
                            placeholder = { Text(stringResource(R.string.settings_memories_hint), fontSize = 12.sp) },
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        Button(
                            onClick = {
                                if (newMemoryInput.isNotBlank()) {
                                    onAddMemory(newMemoryInput.trim())
                                    newMemoryInput = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary),
                            enabled = newMemoryInput.isNotBlank()
                        ) {
                            Text(stringResource(R.string.common_add))
                        }
                    }

                    // List of memories
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (memories.isEmpty()) {
                            Text(
                                text = stringResource(R.string.settings_memories_empty_dialog),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NudgyMuted,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        } else {
                            memories.forEach { memory ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = NudgyPeach.copy(alpha = 0.5f),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, NudgyBorder)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = memory.content,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = NudgyCharcoal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = { onDeleteMemory(memory.id) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = stringResource(R.string.settings_delete_memory),
                                                tint = Color(0xFFD32F2F),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showMemoriesDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary)
                ) {
                    Text(stringResource(R.string.common_done), color = Color.White)
                }
            }
        )
    }

    if (showDeleteConfirmDialog) {
        AlertDialog(
            // C7: keep the dialog up while deletion runs — dismissing it
            // on tap used to hide a failure entirely. It closes only on
            // success (onComplete) or an explicit Cancel.
            onDismissRequest = { if (!isDeleting) showDeleteConfirmDialog = false },
            title = { Text(stringResource(R.string.settings_delete_title)) },
            text = { Text(stringResource(R.string.settings_delete_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        // No scope passed on purpose: the deletion runs in
                        // AuthManager's own scope, which survives sign-out.
                        authManager.deleteAccount(
                            onComplete = {
                                showDeleteConfirmDialog = false
                                onDismiss()
                            },
                            // C7: a failed deletion used to be completely
                            // silent (no onError passed, default is a
                            // no-op). Surface the message and keep the
                            // sheet open so the user can retry.
                            onError = { error ->
                                NudgyToast.show(error, long = true)
                            }
                        )
                    },
                    enabled = !isDeleting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) {
                    Text(if (isDeleting) stringResource(R.string.settings_delete_deleting) else stringResource(R.string.settings_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirmDialog = false },
                    enabled = !isDeleting
                ) {
                    Text(stringResource(R.string.common_cancel))
                }
            }
        )
    }

    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            title = { Text(stringResource(R.string.your_nudgy_gemini_byok_title), fontWeight = FontWeight.Bold, color = NudgyCharcoal) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.your_nudgy_byok_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = NudgyMuted
                    )
                    OutlinedTextField(
                        shape = NudgyTokens.fieldRadius,
                        value = customApiKeyInput,
                        onValueChange = { customApiKeyInput = it },
                        placeholder = { Text("AIzaSy...", color = NudgyMuted) },
                        label = { Text(stringResource(R.string.your_nudgy_api_key_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = customApiKeyInput.trim()
                        if (trimmed.isNotBlank()) {
                            settingsPrefs.edit().putString("custom_gemini_api_key", trimmed).apply()
                            NudgyToast.show(apiKeySavedToast)
                        } else {
                            settingsPrefs.edit().remove("custom_gemini_api_key").apply()
                            NudgyToast.show(builtinAiToast)
                        }
                        showApiKeyDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NudgyPrimary)
                ) {
                    Text(stringResource(R.string.common_save), color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        customApiKeyInput = ""
                        settingsPrefs.edit().remove("custom_gemini_api_key").apply()
                        NudgyToast.show(builtinAiToast)
                        showApiKeyDialog = false
                    }
                ) {
                    Text(stringResource(R.string.your_nudgy_reset))
                }
            }
        )
    }
}

@Composable
private fun NudgyMenuItem(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = NudgyCharcoal,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp
                ),
                color = NudgyCharcoal
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = NudgyMuted,
            modifier = Modifier.size(20.dp)
        )
    }
}
