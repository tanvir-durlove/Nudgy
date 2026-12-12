package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.nextgentool.nudgy.auth.NudgyUser
import com.nextgentool.nudgy.data.local.entity.GroupEntity
import com.nextgentool.nudgy.data.repository.GroupResult
import com.nextgentool.nudgy.ui.theme.NudgyBackground
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test

/**
 * Design Batch 3 goldens: (a) Settings guest shell — profile card,
 * guest sign-in block pill, titled group cards with hairline
 * dividers, custom switch; (b) Groups list with two groups — rows,
 * role chips, join card. Group detail is in-screen state and not
 * statically renderable (brief §9).
 */
class DesignBatch3SnapshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5,
        theme = "android:Theme.Material.Light.NoActionBar"
    )

    @Test
    fun settingsShell_guest() {
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                ) {
                    SettingsShell()
                }
            }
        }
    }

    @Test
    fun groupsList_twoGroups() {
        val user = NudgyUser(uid = "user-1", displayName = "Tanvir", email = "")
        val groups = listOf(
            GroupEntity(
                groupId = "g1",
                name = "Family",
                code = "FAM-2481",
                creatorUid = "user-1"
            ),
            GroupEntity(
                groupId = "g2",
                name = "DIU Class Group",
                code = "DIU-7310",
                creatorUid = "user-2"
            )
        )
        paparazzi.snapshot {
            NudgyTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NudgyBackground)
                ) {
                    GroupsScreen(
                        user = user,
                        groups = groups,
                        allTasks = emptyList(),
                        allEvents = emptyList(),
                        onCreateGroup = { GroupResult.Ok(groups[0]) },
                        onJoinGroup = { GroupResult.Ok(groups[0]) },
                        onObserveMembers = { flowOf(emptyList()) },
                        onRefreshMembers = { emptyList() }
                    )
                }
            }
        }
    }
}
