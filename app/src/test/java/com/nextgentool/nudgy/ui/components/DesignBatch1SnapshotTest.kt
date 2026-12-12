package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 1 goldens: the dialog container must render white
 * (surfaceContainerHigh set in the scheme — previously M3 baseline
 * lavender-grey), and the priority selector's selected chip must be
 * teal for every priority (previously coral/amber/green full-fills).
 * Batch 4: the dialog golden now renders the shared NudgyDialog
 * shell (r24, pad22, ghost+red flex pair) instead of raw AlertDialog.
 */
class DesignBatch1SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun dialogContainer_white() {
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
    fun prioritySelector_highSelected_teal() {
        paparazzi.snapshot {
            NudgyTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp)
                ) {
                    PrioritySelector(selected = Priority.HIGH, onSelect = {})
                }
            }
        }
    }
}
