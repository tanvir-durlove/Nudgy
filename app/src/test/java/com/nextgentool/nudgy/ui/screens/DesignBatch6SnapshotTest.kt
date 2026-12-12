package com.nextgentool.nudgy.ui.screens

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.ui.components.ChatInputBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonSize
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheetHandle
import com.nextgentool.nudgy.ui.sheets.QuickChatSheetContent
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.ui.viewmodel.ChatVoiceLanguage
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 6 goldens (brief §9): (a) chat thread specimen —
 * me/ai bubbles + who at 82%-of-column, confirm card with btn-sm
 * row, receipt card, Tip bubble, from the extracted internal
 * composables (the stateful ChatScreen is not statically
 * renderable); (b) Quick Chat sheet content direct (header +
 * expand pill + close, subtitle, recent bubbles, input bar) —
 * greeting bubble shares the ai ChatBubble proven in (a);
 * (c) input-bar states — empty / listening / thinking / বাংলা
 * voice chip, the 46dp field = mic/send circles proof.
 * Seeds are fixed strings; no today-dependence, zero coral.
 */
class DesignBatch6SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    // ChatInputBar registers a mic permission launcher; Paparazzi's
    // host provides no registry owner in composition, so supply a
    // no-op (the i18n-test pattern). Never launched here.
    private val noOpRegistryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    // Never launched in these specimens.
                }
            }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun chatSpecimen_thread() {
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // 82% of the content column (393 - 36 = 357).
                        val maxBubbleWidth = 357.dp * 0.82f
                        ChatBubble(
                            senderIsUser = false,
                            whoLabel = "NUDGY",
                            text = "Hi! What can I help you get done today?",
                            maxBubbleWidth = maxBubbleWidth
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            ChatBubble(
                                senderIsUser = true,
                                whoLabel = "YOU",
                                text = "Remind me to call Tasnim tomorrow at 5pm",
                                maxBubbleWidth = maxBubbleWidth
                            )
                        }
                        ChatConfirmCardShell(title = "Call Tasnim") {
                            Text(
                                text = "Tomorrow, Sat, Dec 13 · 5:00 PM · Priority: Medium · Reminder 2h before",
                                style = chatCardMetaStyle(),
                                color = NudgyMuted
                            )
                            Spacer(Modifier.height(12.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                NudgyPillButton(
                                    text = "Save",
                                    onClick = {},
                                    size = NudgyPillButtonSize.Small
                                )
                                NudgyPillButton(
                                    text = "Edit",
                                    onClick = {},
                                    variant = NudgyPillButtonVariant.Soft,
                                    size = NudgyPillButtonSize.Small
                                )
                                NudgyPillButton(
                                    text = "Discard",
                                    onClick = {},
                                    variant = NudgyPillButtonVariant.Ghost,
                                    size = NudgyPillButtonSize.Small
                                )
                            }
                        }
                        ChatReceiptCard(
                            icon = NudgyIcons.CheckCircle,
                            title = "Buy groceries",
                            meta = "Priority: Medium · 6:00 PM"
                        ) {
                            NudgyPillButton(
                                text = "View Task",
                                onClick = {},
                                modifier = Modifier.padding(start = 8.dp),
                                size = NudgyPillButtonSize.Small
                            )
                        }
                        ChatBubble(
                            senderIsUser = false,
                            whoLabel = "NUDGY",
                            text = "Tip: hold the mic and speak Bengali — simple requests are handled on-device, offline.",
                            maxBubbleWidth = maxBubbleWidth
                        )
                    }
                }
            }
        }
    }

    @Test
    fun quickChatSpecimen_content() {
        paparazzi.snapshot {
            NudgyTheme {
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides noOpRegistryOwner
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(NudgyBackground)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(NudgyCard)
                                .padding(start = 20.dp, end = 20.dp, bottom = 22.dp)
                        ) {
                            NudgySheetHandle()
                            QuickChatSheetContent(
                                messages = listOf(
                                    ChatMessage(
                                        id = "u1",
                                        senderIsUser = true,
                                        text = "Gym tomorrow at 7 AM"
                                    ),
                                    ChatMessage(
                                        id = "a1",
                                        senderIsUser = false,
                                        text = "Done — I will remind you before it starts."
                                    )
                                ),
                                isThinking = false,
                                isListening = false,
                                onSendMessage = {},
                                onExpandToFullChat = {},
                                onDismiss = {},
                                onStartVoice = {},
                                onStopVoice = {}
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun inputBarSpecimen_states() {
        paparazzi.snapshot {
            NudgyTheme {
                CompositionLocalProvider(
                    LocalActivityResultRegistryOwner provides noOpRegistryOwner
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(NudgyBackground)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ChatInputBar(
                            isThinking = false,
                            isListening = false,
                            onSendMessage = {},
                            onStartVoice = {},
                            onStopVoice = {}
                        )
                        ChatInputBar(
                            isThinking = false,
                            isListening = true,
                            onSendMessage = {},
                            onStartVoice = {},
                            onStopVoice = {}
                        )
                        ChatInputBar(
                            isThinking = true,
                            isListening = false,
                            onSendMessage = {},
                            onStartVoice = {},
                            onStopVoice = {}
                        )
                        ChatInputBar(
                            isThinking = false,
                            isListening = false,
                            onSendMessage = {},
                            onStartVoice = {},
                            onStopVoice = {},
                            voiceLanguage = ChatVoiceLanguage.BENGALI
                        )
                    }
                }
            }
        }
    }
}
