package com.nextgentool.nudgy.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyTealDark
import com.nextgentool.nudgy.ui.theme.NudgyTealSoft
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.viewmodel.ChatVoiceLanguage

/**
 * Sprint 3-1 — the single chat input bar, shared by the full
 * ChatScreen and the Quick Chat sheet, so both behave identically.
 *
 * Approved design (Sprint 7, prototype scr-chat): a cream mic
 * circle + a white pill field + a teal send circle. The draft
 * survives rotation (rememberSaveable — spec §10.15: rotating with
 * the keyboard open must not lose the draft).
 *
 * Voice is the v1 single utterance (continuous listening / brain dump
 * is S3-4). The send guard is here too: dead while a reply is pending,
 * so a second prompt can never start a second send run.
 *
 * Sprint 3-7 (Q6 = (a)) — the explicit EN/বাংলা voice toggle: a
 * small chip next to the mic shows the CURRENT language ("EN" /
 * "বাংলা"); tapping it flips [voiceLanguage] in the ViewModel (the
 * state lives there, so it survives rotation and is shared by the
 * sheet and the full chat). The mic then listens in that language.
 *
 * Design Fix Batch 6: the field is a BasicTextField at exactly
 * 46dp (aligned with the mic/send circles) with a 1.5dp border
 * that turns teal on focus and 15.5sp text/placeholder — M3
 * TextField could not hit the height (its min-height made the pill
 * taller than the circles). Semantics (hasSetTextAction), the
 * rememberSaveable draft, the send guard and the permission flow
 * are unchanged. [placeholderRes] lets the Quick Chat sheet pass
 * its example placeholder; the listening placeholder overrides both.
 */
@Composable
fun ChatInputBar(
    isThinking: Boolean,
    isListening: Boolean,
    onSendMessage: (String) -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    modifier: Modifier = Modifier,
    voiceLanguage: ChatVoiceLanguage = ChatVoiceLanguage.ENGLISH,
    onToggleVoiceLanguage: () -> Unit = {},
    @StringRes placeholderRes: Int = R.string.chat_input_hint
) {
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }
    val teal = colorResource(R.color.nudgy_teal)
    val cream = colorResource(R.color.nudgy_cream)
    val creamDark = colorResource(R.color.nudgy_cream_dark)
    val ink = colorResource(R.color.nudgy_ink)
    val muted = colorResource(R.color.nudgy_muted)
    val fieldInteraction = remember { MutableInteractionSource() }
    val fieldFocused by fieldInteraction.collectIsFocusedAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            onStartVoice()
        }
    }

    fun handleVoiceClick() {
        if (isListening) {
            onStopVoice()
            return
        }
        val permissionCheck = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
        if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
            onStartVoice()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Sprint 7 — the prototype chatbar (scr-chat): three separate
    // elements — a cream mic circle, a white pill field, a teal send
    // circle — instead of one pill holding everything. The EN/বাংলা
    // toggle (S3-7) stays, inside the field pill next to the text.
    // The bar is shared, so the Quick Chat sheet gets the same
    // restyle; every behaviour (send guard, draft survival,
    // permission flow) is untouched.
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Mic: cream circle (prototype micbtn), ink icon — teal
        // while listening, when it shows Stop instead. The content
        // description lives on the clickable box with merged
        // semantics + Role.Button (Batch 6 H9).
        val voiceInputCd = stringResource(R.string.chat_voice_input_cd)
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(cream)
                .border(BorderStroke(1.dp, creamDark), CircleShape)
                .semantics(mergeDescendants = true) {
                    contentDescription = voiceInputCd
                }
                .clickable(role = Role.Button) { handleVoiceClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isListening) NudgyIcons.Stop else NudgyIcons.Mic,
                contentDescription = null,
                tint = if (isListening) teal else ink,
                modifier = Modifier.size(22.dp)
            )
        }

        // Field: white pill, exactly 46dp tall (Batch 6 H4/H5),
        // holding the text field and the voice-language toggle chip.
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(46.dp),
            shape = RoundedCornerShape(100.dp),
            color = Color.White,
            border = BorderStroke(
                1.5.dp,
                if (fieldFocused) teal else NudgyCardBorder
            ),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    textStyle = TextStyle(color = ink, fontSize = 15.5.sp),
                    singleLine = true,
                    cursorBrush = SolidColor(teal),
                    interactionSource = fieldInteraction,
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxHeight(),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = if (isListening) {
                                        stringResource(R.string.chat_listening_voice)
                                    } else {
                                        stringResource(placeholderRes)
                                    },
                                    color = NudgyDim,
                                    fontSize = 15.5.sp,
                                    maxLines = 1
                                )
                            }
                            innerTextField()
                        }
                    }
                )

                // Sprint 3-7 — the voice-language toggle: shows the
                // CURRENT language; tapping flips it (the mic then
                // listens in the other language). Never auto-detects.
                // i18n follow-up PR-2 — resolved here, in @Composable
                // scope: stringResource cannot be called inside the
                // .semantics { } lambda below. The label itself
                // ("EN" / "বাংলা") is a language's own name and stays
                // untranslated.
                // Batch 6 H6: chip-token height (min 36), contrast
                // fixed — EN muted on track, বাংলা teal-dark on
                // teal-soft (was dim/teal, low contrast).
                val voiceLanguageCd = stringResource(
                    R.string.chat_voice_language_cd,
                    voiceLanguage.label
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(
                            if (voiceLanguage == ChatVoiceLanguage.BENGALI) {
                                NudgyTealSoft
                            } else {
                                NudgyTrack
                            }
                        )
                        .clickable(role = Role.Button) { onToggleVoiceLanguage() }
                        .semantics {
                            contentDescription = voiceLanguageCd
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = voiceLanguage.label,
                        color = if (voiceLanguage == ChatVoiceLanguage.BENGALI) {
                            NudgyTealDark
                        } else {
                            muted
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Send: teal circle with an up arrow (prototype sendbtn).
        val sendCd = stringResource(R.string.chat_send_cd)
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(teal)
                .semantics(mergeDescendants = true) {
                    contentDescription = sendCd
                }
                .clickable(role = Role.Button) {
                    // Dead while a reply is pending.
                    if (!isThinking && inputText.isNotBlank()) {
                        val textToSend = inputText.trim()
                        inputText = ""
                        onSendMessage(textToSend)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isThinking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = NudgyIcons.ArrowUp,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}
