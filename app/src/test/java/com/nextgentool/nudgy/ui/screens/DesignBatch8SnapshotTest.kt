package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonSize
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.widget.TodayWidgetItem
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 8a goldens (brief §9): (a) onboarding slide 1 —
 * the real screen at page 0 (hero logo 44x19, rhythm, dots gap 7,
 * PillButton Next/Skip). Since the Lottie slides (2026-12-13) the
 * animation slot renders as a static 220dp box under inspection
 * mode, so this golden pins the chrome deterministically and
 * never a frame of the animation; (b) the shared
 * NudgyBackBar plain + with trailing (40dp button at x=10, title
 * headlineLarge, trailing flush at the 18dp inset); (c) the
 * in-app Widget screen with a stateless seed (mock pad 18, logo
 * 18x8, dot 9, quick field, sizes kv dividers). Fixed seeds only,
 * no today-dependence (header title is a literal).
 */
class DesignBatch8SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun onboardingSlide1_heroCardButtons() {
        paparazzi.snapshot {
            NudgyTheme {
                OnboardingScreen(onFinish = {})
            }
        }
    }

    @Test
    fun backBarSpecimen_plainAndTrailing() {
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
                            .padding(horizontal = 18.dp, vertical = 18.dp)
                    ) {
                        // Plain (Matrix/Privacy form).
                        NudgyBackBar(title = "Priority matrix", onBack = {})
                        Spacer(modifier = Modifier.height(18.dp))
                        // Trailing + weighted title (group detail form).
                        NudgyBackBar(
                            title = "DIU CSE 42 — Section B study group",
                            onBack = {},
                            titleWeight = true
                        ) {
                            Text(
                                text = "Admin",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = NudgyMuted
                            )
                        }
                        Spacer(modifier = Modifier.height(18.dp))
                        // Trailing pill pushed right (Tasks form).
                        NudgyBackBar(title = "All tasks", onBack = {}) {
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "5",
                                fontSize = 13.5.sp,
                                color = NudgyMuted
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            NudgyPillButton(
                                text = "Templates",
                                onClick = {},
                                variant = NudgyPillButtonVariant.Soft,
                                size = NudgyPillButtonSize.Small
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun widgetScreenSpecimen_mockAndSizes() {
        paparazzi.snapshot {
            NudgyTheme {
                WidgetScreenContent(
                    items = listOf(
                        TodayWidgetItem(
                            id = "a",
                            title = "Buy groceries",
                            isCompleted = false,
                            timeLabel = "10:30 AM",
                            priority = Priority.HIGH
                        ),
                        TodayWidgetItem(
                            id = "b",
                            title = "Call the dentist",
                            isCompleted = true,
                            timeLabel = "12:00 PM",
                            priority = Priority.MEDIUM
                        ),
                        TodayWidgetItem(
                            id = "c",
                            title = "Read 10 pages",
                            isCompleted = false,
                            timeLabel = null,
                            priority = Priority.LOW
                        )
                    ),
                    doneCount = 1,
                    totalCount = 3,
                    headerTitle = "Today · Mon Nov 16",
                    onQuickAdd = {},
                    onBackClick = {}
                )
            }
        }
    }
}
