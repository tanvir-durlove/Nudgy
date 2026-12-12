package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
                AlertDialog(
                    tonalElevation = 0.dp,
                    onDismissRequest = {},
                    title = { Text("Delete task?") },
                    text = { Text("This cannot be undone.") },
                    confirmButton = {
                        TextButton(onClick = {}) { Text("Delete") }
                    },
                    dismissButton = {
                        TextButton(onClick = {}) { Text("Cancel") }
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
