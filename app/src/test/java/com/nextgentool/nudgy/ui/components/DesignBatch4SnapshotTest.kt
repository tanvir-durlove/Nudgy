package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 4 goldens: (a) sheet chrome specimen — grab handle,
 * 19/700 header + 40dp close, chip row, save pill on white;
 * (b) dialog shell — white r24, ghost-left/teal-right equal pills;
 * (c) chip specimen — selected teal / unselected white+border.
 * ModalBottomSheet itself is not statically renderable, so (a)
 * renders the chrome pieces the wrapper composes.
 */
class DesignBatch4SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun sheetChrome_handleHeaderChipsSave() {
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
                            .background(NudgyCard)
                            .padding(start = 20.dp, end = 20.dp, bottom = 22.dp)
                    ) {
                        NudgySheetHandle()
                        NudgySheetHeader(
                            title = "New task",
                            onClose = {},
                            closeContentDescription = "Close"
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NudgyChip(label = "Today", selected = true, onClick = {})
                            NudgyChip(label = "Tomorrow", selected = false, onClick = {})
                            NudgyChip(label = "No date", selected = false, onClick = {})
                        }
                        Spacer(Modifier.height(20.dp))
                        NudgyPillButton(
                            text = "Save task",
                            onClick = {},
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }

    @Test
    fun dialogShell_ghostTealPair() {
        paparazzi.snapshot {
            NudgyTheme {
                NudgyDialog(
                    onDismissRequest = {},
                    title = "Delete task?",
                    text = "This cannot be undone.",
                    dismissButton = {
                        NudgyPillButton(
                            text = "Cancel",
                            onClick = {},
                            variant = NudgyPillButtonVariant.Ghost,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    confirmButton = {
                        NudgyPillButton(
                            text = "Delete",
                            onClick = {},
                            variant = NudgyPillButtonVariant.Destructive,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                )
            }
        }
    }

    @Test
    fun chipSpecimen_selectedUnselected() {
        paparazzi.snapshot {
            NudgyTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyCard)
                        .padding(20.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NudgyChip(label = "Low", selected = false, onClick = {})
                        NudgyChip(label = "Medium", selected = true, onClick = {})
                        NudgyChip(label = "High", selected = false, onClick = {})
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NudgyChip(
                            label = "Today",
                            selected = true,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                        NudgyChip(
                            label = "Tomorrow",
                            selected = false,
                            onClick = {},
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Chips: 36dp min, pill, 13.5/500, teal selected")
                }
            }
        }
    }
}
