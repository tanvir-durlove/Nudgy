package com.nextgentool.nudgy.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyPrimary
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 2 goldens: (a) icon specimen — every NudgyIcons glyph
 * at 22dp in teal and ink; this is the stroked-vector tint proof and
 * the PO eyeball artefact for the in-style drawings (D3). (b) type
 * specimen — all 15 roles plus a Bengali line at the new scale.
 */
class DesignBatch2SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun iconSpecimen_tealAndInk() {
        paparazzi.snapshot {
            NudgyTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        NudgyIcons.all.forEach { icon ->
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = NudgyPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        NudgyIcons.all.forEach { icon ->
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = NudgyCharcoal,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun typeSpecimen_rolesAndBengali() {
        paparazzi.snapshot {
            NudgyTheme {
                val t = MaterialTheme.typography
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.White)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SpecimenLine("displayLarge 26/900", t.displayLarge)
                    SpecimenLine("displayMedium 24/900", t.displayMedium)
                    SpecimenLine("displaySmall 22/900", t.displaySmall)
                    SpecimenLine("headlineLarge 21/800", t.headlineLarge)
                    SpecimenLine("headlineMedium 19/700", t.headlineMedium)
                    SpecimenLine("headlineSmall 17/700", t.headlineSmall)
                    SpecimenLine("titleLarge 18/700", t.titleLarge)
                    SpecimenLine("titleMedium 15.5/500 task title", t.titleMedium)
                    SpecimenLine("titleSmall 14.5/500 bubble title", t.titleSmall)
                    SpecimenLine("bodyLarge 14.5/400 bubble body", t.bodyLarge)
                    SpecimenLine("bodyMedium 13.5/400 slot text", t.bodyMedium)
                    SpecimenLine("bodySmall 12.5/400 meta text", t.bodySmall)
                    SpecimenLine("labelLarge 15/500 button", t.labelLarge)
                    SpecimenLine("labelMedium 12/500 nav", t.labelMedium)
                    SpecimenLine("LABELSMALL 12/700 OVERLINE", t.labelSmall)
                    SpecimenLine("বাংলা শিরোনাম ১৫.৫ — কাজের তালিকা", t.titleMedium)
                    SpecimenLine("বাংলা মেটা ১২.৫ — আগামীকাল সকাল ৯টা", t.bodySmall)
                }
            }
        }
    }

    @Composable
    private fun SpecimenLine(text: String, style: TextStyle) {
        Text(text = text, style = style)
    }
}
