package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.local.entity.NudgyMemoryEntity
import com.nextgentool.nudgy.settings.SettingsPreferences
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyError
import com.nextgentool.nudgy.ui.theme.NudgyFieldBorder
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTokens

/**
 * Sprint 6-1 — the Settings dialogs (spec §4–§5, v1 texts verbatim).
 *
 * These are the YourNudgySheet dialogs (origin/main) moved into the
 * Settings tab: the Memories dialog and the delete confirm dialog.
 * (The BYOK dialog is gone — design fix 11 made the Gemini key an
 * inline field, SE-8.) The sheet itself stays as-is (zero callers) — the
 * texts and behaviour are carried, not the sheet.
 *
 * HARD RULE (spec §2 Q11): the Memories empty state is the honest
 * v1 dialog text — NEVER the hardcoded fake example v1's "Nudgy
 * remembers" card showed with zero memories ("You prefer focus time
 * in the morning and studying at 7 PM."). That was a v1 bug.
 *
 * Design Fix Batch 4 — all four dialogs sit on the shared
 * [NudgyDialog] shell (white r24, pad 22, ghost/teal flex pill
 * pair; destructive red for delete; single Done full-width teal).
 */

/** The Privacy Policy link (v1 YourNudgySheet PRIVACY_POLICY_URL). */
const val PRIVACY_POLICY_URL = "https://tanvir-durlove.github.io/nudgy/privacy-policy.html"

/** The Terms of Service page, linked from the sign-in terms line. */
const val TERMS_OF_SERVICE_URL = "https://tanvir-durlove.github.io/nudgy/terms.html"

/** The Help & feedback address (PR #52's idea, built from scratch in S6-1). */
const val HELP_FEEDBACK_EMAIL = "nextgentoolbd@gmail.com"

/**
 * The Memories dialog (v1 "Nudgy Memories & Knowledge").
 * Add row + deletable list; the empty state is honest — no fake
 * example memory is ever shown.
 */
@Composable
fun MemoriesDialog(
    memories: List<NudgyMemoryEntity>,
    onAddMemory: (String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newMemoryInput by remember { mutableStateOf("") }
    NudgyDialog(
        modifier = Modifier.testTag("settings_memories_dialog"),
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_memories_title),
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.settings_memories_done),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        Text(
            text = stringResource(R.string.settings_memories_body),
            style = MaterialTheme.typography.bodyMedium,
            color = NudgyMuted
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                shape = NudgyTokens.fieldRadius,
                value = newMemoryInput,
                onValueChange = { newMemoryInput = it },
                textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                placeholder = {
                    Text(
                        stringResource(R.string.settings_memories_hint),
                        fontSize = 15.5.sp,
                        color = NudgyDim
                    )
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NudgyPrimary,
                    unfocusedBorderColor = NudgyFieldBorder
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_memory_input"),
                singleLine = true
            )
            NudgyPillButton(
                text = stringResource(R.string.settings_memories_add),
                onClick = {
                    if (newMemoryInput.isNotBlank()) {
                        onAddMemory(newMemoryInput.trim())
                        newMemoryInput = ""
                    }
                },
                enabled = newMemoryInput.isNotBlank()
            )
        }
        Spacer(Modifier.height(12.dp))
        // The shell caps at 88% and does not scroll — the list
        // scrolls in the space left between composer and Done.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (memories.isEmpty()) {
                Text(
                    text = stringResource(R.string.settings_memories_empty_dialog),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted,
                    modifier = Modifier
                        .padding(vertical = 8.dp)
                        .testTag("settings_memories_empty")
                )
            } else {
                memories.forEach { memory ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_memory_item"),
                        shape = RoundedCornerShape(12.dp),
                        color = NudgyBackground,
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
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = NudgyIcons.Trash,
                                    contentDescription = stringResource(R.string.settings_delete_memory),
                                    tint = NudgyError,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Step 2-2 — the Profile Edit dialog (name only, no photo).
 *
 * The field prefills with the current name and caps at 256
 * characters (the Firebase displayName limit). Save is disabled
 * while the field is blank or a rename is already running; the
 * dialog stays open on failure (the ViewModel toasts the error)
 * and closes only on [SettingsViewModel.renameCompleted].
 *
 * Design Fix Batch 4 (D5): placeholder-only field — the old
 * floating label is the placeholder, kept as the semantics
 * contentDescription so TalkBack still names the field.
 */
@Composable
fun ProfileEditDialog(
    initialName: String,
    isSaving: Boolean,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf(initialName) }
    val fieldLabel = stringResource(R.string.settings_profile_edit_label)
    NudgyDialog(
        modifier = Modifier.testTag("settings_profile_edit_dialog"),
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = stringResource(R.string.settings_profile_edit_title),
        dismissButton = {
            NudgyPillButton(
                text = stringResource(R.string.settings_delete_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isSaving,
                variant = NudgyPillButtonVariant.Ghost,
                testTag = "profile_edit_cancel"
            )
        },
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.settings_byok_save),
                onClick = { onSave(input.trim()) },
                modifier = Modifier.fillMaxWidth(),
                enabled = input.isNotBlank() && !isSaving,
                testTag = "profile_edit_save"
            )
        }
    ) {
        OutlinedTextField(
            shape = NudgyTokens.fieldRadius,
            value = input,
            onValueChange = { input = it.take(256) },
            textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
            placeholder = { Text(fieldLabel, fontSize = 15.5.sp, color = NudgyDim) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = NudgyPrimary,
                unfocusedBorderColor = NudgyFieldBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("profile_edit_field")
                .semantics { contentDescription = fieldLabel },
            singleLine = true
        )
    }
}

/**
 * The delete-account confirm dialog (v1 YourNudgySheet, C7).
 * It stays up while the deletion runs — it closes only on success
 * ([SettingsViewModel.deleteCompleted]) or an explicit Cancel — so
 * a failure is never hidden by a dismissed dialog.
 */
@Composable
fun DeleteAccountDialog(
    isDeleting: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    NudgyDialog(
        modifier = Modifier.testTag("settings_delete_dialog"),
        onDismissRequest = { if (!isDeleting) onDismiss() },
        title = stringResource(R.string.settings_delete_title),
        text = stringResource(R.string.settings_delete_body),
        dismissButton = {
            NudgyPillButton(
                text = stringResource(R.string.settings_delete_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isDeleting,
                variant = NudgyPillButtonVariant.Ghost
            )
        },
        confirmButton = {
            NudgyPillButton(
                text = if (isDeleting) stringResource(R.string.settings_delete_deleting)
                else stringResource(R.string.settings_delete_confirm),
                onClick = onConfirm,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isDeleting,
                variant = NudgyPillButtonVariant.Destructive
            )
        }
    )
}

/**
 * Sprint 6-2 — the Language dialog (spec §2 Q10=(a)).
 *
 * English / বাংলা. Selecting one writes the preference and the
 * NavHost restarts the Activity (AppLocale.applyAndRecreate), so
 * the whole app re-renders in the chosen language. Bengali
 * strings cover the Settings screen + the main screens
 * (Today/Tasks/navigation) this sprint; the rest follows later.
 */
@Composable
fun LanguageDialog(
    currentLanguage: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        SettingsPreferences.LANGUAGE_ENGLISH to stringResource(R.string.settings_language_english),
        SettingsPreferences.LANGUAGE_BENGALI to stringResource(R.string.settings_language_bengali)
    )
    NudgyDialog(
        modifier = Modifier.testTag("settings_language_dialog"),
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_section_language),
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.settings_memories_done),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        options.forEach { (code, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = currentLanguage == code,
                        onClick = { onSelect(code) },
                        role = Role.RadioButton
                    )
                    .testTag("settings_language_$code")
            ) {
                RadioButton(
                    selected = currentLanguage == code,
                    onClick = { onSelect(code) },
                    colors = RadioButtonDefaults.colors(selectedColor = NudgyPrimary)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = NudgyCharcoal,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}
