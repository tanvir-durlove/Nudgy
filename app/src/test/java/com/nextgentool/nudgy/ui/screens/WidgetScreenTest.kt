package com.nextgentool.nudgy.ui.screens

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.ui.navigation.NudgyRoute
import com.nextgentool.nudgy.ui.theme.NudgyTheme
import com.nextgentool.nudgy.widget.TodayWidgetItem
import com.nextgentool.nudgy.widget.widgetHeaderDateLabel
import com.nextgentool.nudgy.widget.widgetHeaderTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Design fix 7 — Widget in-app screen test (prototype scr-widget).
 *
 * The screen is a thin wrapper over TodayViewModel's My Day list +
 * TasksViewModel.createTaskForToday, so what is pinned here is the
 * WRAPPER: the backbar + intro, the preview mock (logo, date header,
 * done count, the first 3 agenda rows with pdots, quick-add), the
 * empty-day line, and the sizes card. The agenda rule itself
 * (top-level, planned today, planned-start order) stays covered by
 * TodayWidgetAgendaTest / the My Day tests; the create path stays
 * covered by TasksViewModel tests. Compose 1.7 member rules apply:
 * assertExists / assertDoesNotExist / fetchSemanticsNode are
 * members, never top-level imports (FocusScreenTest pattern).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val headerTitle = widgetHeaderTitle(
        "Today",
        widgetHeaderDateLabel(System.currentTimeMillis()),
        showDate = true
    )

    /** 4 items: the 4th must never render (the mock caps at 3). */
    private val items = listOf(
        TodayWidgetItem(
            id = "1", title = "Buy groceries", isCompleted = false,
            timeLabel = "10:30 AM", priority = Priority.MEDIUM
        ),
        TodayWidgetItem(
            id = "2", title = "Call Tasnim at 5 PM", isCompleted = true,
            timeLabel = "5:00 PM", priority = Priority.HIGH
        ),
        TodayWidgetItem(
            id = "3", title = "Submit assignment", isCompleted = false,
            timeLabel = "8:00 PM", priority = Priority.HIGH
        ),
        TodayWidgetItem(
            id = "4", title = "Water the plants", isCompleted = false,
            timeLabel = null, priority = Priority.LOW
        )
    )

    private fun setWidgetContent(
        items: List<TodayWidgetItem> = this.items,
        doneCount: Int = 2,
        totalCount: Int = 5,
        onQuickAdd: (String) -> Unit = {}
    ) {
        composeRule.setContent {
            NudgyTheme {
                WidgetScreenContent(
                    items = items,
                    doneCount = doneCount,
                    totalCount = totalCount,
                    headerTitle = headerTitle,
                    onQuickAdd = onQuickAdd,
                    onBackClick = {}
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `preview renders header, first three agenda rows, quick-add and sizes card`() {
        setWidgetContent()
        // Backbar + intro (prototype copy, verbatim).
        composeRule.onNodeWithTag("widget_backbar").assertExists()
        composeRule.onNodeWithText("Home-screen widget").assertExists()
        composeRule.onNodeWithText(
            "This is how Nudgy looks on the Android home screen — " +
                "today's agenda at a glance, with quick-add without opening the app."
        ).assertExists()
        // Preview mock: logo + date header + done count.
        composeRule.onNodeWithTag("widget_preview_mock").assertExists()
        composeRule.onNodeWithContentDescription("Nudgy logo").assertExists()
        composeRule.onNodeWithText(headerTitle).assertExists()
        composeRule.onNodeWithText("2 of 5 done").assertExists()
        // The first three rows, pdot + "time · title"; the 4th never renders.
        composeRule.onNodeWithTag("widget_preview_row_0").assertExists()
        composeRule.onNodeWithText("10:30 AM · Buy groceries").assertExists()
        composeRule.onNodeWithTag("widget_preview_row_1").assertExists()
        composeRule.onNodeWithText("5:00 PM · Call Tasnim at 5 PM").assertExists()
        composeRule.onNodeWithTag("widget_preview_row_2").assertExists()
        composeRule.onNodeWithText("8:00 PM · Submit assignment").assertExists()
        composeRule.onNodeWithTag("widget_preview_row_3").assertDoesNotExist()
        composeRule.onNodeWithText("Water the plants").assertDoesNotExist()
        // Quick-add: pill field + teal Add.
        composeRule.onNodeWithTag("widget_quick_add_field").assertExists()
        composeRule.onNodeWithText("Quick add for today…").assertExists()
        composeRule.onNodeWithTag("widget_quick_add_button").assertExists()
        composeRule.onNodeWithText("Add").assertExists()
        // Sizes card: the prototype's three lines, verbatim.
        composeRule.onNodeWithTag("widget_sizes_card").assertExists()
        composeRule.onNodeWithText("Widget sizes").assertExists()
        composeRule.onNodeWithText("Medium 4×2").assertExists()
        composeRule.onNodeWithText("Agenda + quick-add (shown above)").assertExists()
        composeRule.onNodeWithText("Small 2×2").assertExists()
        composeRule.onNodeWithText("Next task + progress ring").assertExists()
        composeRule.onNodeWithText("Tap behaviour").assertExists()
        composeRule.onNodeWithText("Agenda opens Today; + opens Chat").assertExists()
    }

    @Test
    fun `quick-add submits the typed title and clears the field`() {
        val created = mutableListOf<String>()
        setWidgetContent(onQuickAdd = { created.add(it) })
        composeRule.onNodeWithTag("widget_quick_add_field")
            .performScrollTo()
            .performTextInput("Buy milk")
        composeRule.onNodeWithTag("widget_quick_add_button")
            .performScrollTo()
            .performClick()
        assertEquals(listOf("Buy milk"), created)
        composeRule.onNodeWithText("Buy milk").assertDoesNotExist()
    }

    @Test
    fun `blank quick-add submits nothing`() {
        val created = mutableListOf<String>()
        setWidgetContent(onQuickAdd = { created.add(it) })
        composeRule.onNodeWithTag("widget_quick_add_button")
            .performScrollTo()
            .performClick()
        assertEquals(emptyList<String>(), created)
    }

    @Test
    fun `empty day shows the Glance empty line and no agenda rows`() {
        setWidgetContent(items = emptyList(), doneCount = 0, totalCount = 0)
        composeRule.onNodeWithText("Nothing planned for today").assertExists()
        composeRule.onNodeWithText("0 of 0 done").assertExists()
        composeRule.onNodeWithTag("widget_preview_row_0").assertDoesNotExist()
        // Quick-add stays: an empty day can still add its first task.
        composeRule.onNodeWithTag("widget_quick_add_field").assertExists()
    }

    @Test
    fun `widget route resolves in fromRoute and all`() {
        assertEquals(NudgyRoute.Widget, NudgyRoute.fromRoute("widget"))
        assertTrue(NudgyRoute.all.contains(NudgyRoute.Widget))
    }
}
