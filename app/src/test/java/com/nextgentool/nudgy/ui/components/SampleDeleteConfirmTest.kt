package com.nextgentool.nudgy.ui.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Device test 2026-12-22 — the sample row's trash asks first, like
 * every other task delete. Centralised in [SampleDeleteButton], so
 * this one component test covers Tasks / Today / Board / Plan.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SampleDeleteConfirmTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `sample trash asks first, cancel keeps, confirm deletes`() {
        val task = TaskEntity(
            id = "sample1",
            userId = "u1",
            title = "Morning walk",
            dueDateEpochMillis = System.currentTimeMillis() + 3_600_000L,
            isSample = true
        )
        var deletes = 0
        composeRule.setContent {
            NudgyTheme {
                SampleDeleteButton(task = task, onDeleteSample = { deletes++ })
            }
        }
        composeRule.onNodeWithTag("sample_delete_sample1").performClick()
        composeRule.onNodeWithText("Delete Task?").assertIsDisplayed()
        assertEquals(0, deletes)
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText("Delete Task?")
                .fetchSemanticsNodes().isEmpty()
        }
        assertEquals(0, deletes)
        composeRule.onNodeWithTag("sample_delete_sample1").performClick()
        composeRule.onNodeWithText("Delete").performClick()
        assertEquals(1, deletes)
    }
}
