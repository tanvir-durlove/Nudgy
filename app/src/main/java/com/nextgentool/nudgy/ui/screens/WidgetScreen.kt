package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.domain.timeLabel
import com.nextgentool.nudgy.ui.components.NudgyLogoMark
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCard
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.viewmodel.TasksViewModel
import com.nextgentool.nudgy.ui.viewmodel.TodayViewModel
import com.nextgentool.nudgy.widget.TODAY_WIDGET_MAX_ITEMS
import com.nextgentool.nudgy.widget.TodayWidgetItem
import com.nextgentool.nudgy.widget.widgetAgendaRowLine
import com.nextgentool.nudgy.widget.widgetHeaderDateLabel
import com.nextgentool.nudgy.widget.widgetHeaderTitle
import com.nextgentool.nudgy.widget.widgetPriorityDotColor
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons

/**
 * Design fix 7 — Widget in-app screen (prototype scr-widget).
 *
 * The Glance home-screen widget exists (TodayWidget.kt) but the
 * prototype's preview screen did not: no Widget route, no Settings
 * row. This screen is the preview — the same agenda the Glance
 * widget shows, plus its quick-add, plus the sizes card.
 *
 * Data — no new data layer. The preview reads TodayViewModel's
 * My Day list: top-level tasks planned for today, planned-start
 * order (TodayViewModel.kt:212) — the same rule
 * [todayAgendaItems] applies, so the mapping below is the widget
 * agenda, not a second rule. The quick-add is Today's existing
 * path ([TasksViewModel.createTaskForToday]): due today, same
 * guards (blank, double-tap) as the Today quick-add card.
 *
 * The wrapper owns the ViewModels; [WidgetScreenContent] is pure
 * state so the screen test renders it without Hilt or Room (Stats
 * pattern). Rows are NOT tappable — a preview, like the
 * prototype's mock rows (the real widget's taps stay on the Glance
 * widget itself: header opens Today, a row opens that task, "+"
 * opens quick-add).
 */
@Composable
fun WidgetScreen(
    onBackClick: () -> Unit = {},
    todayViewModel: TodayViewModel = hiltViewModel(),
    tasksViewModel: TasksViewModel = hiltViewModel()
) {
    val uiState by todayViewModel.uiState.collectAsState()
    val items = uiState.myDayItems.map { listItem ->
        val task = listItem.task
        TodayWidgetItem(
            id = task.id,
            title = task.title,
            isCompleted = task.isCompleted,
            timeLabel = task.plannedStartEpochMillis?.let { timeLabel(it) },
            priority = task.priority
        )
    }
    WidgetScreenContent(
        items = items,
        doneCount = uiState.myDayItems.count { it.task.isCompleted },
        totalCount = uiState.myDayItems.size,
        headerTitle = widgetHeaderTitle(
            title = stringResource(R.string.widget_today_title),
            dateLabel = widgetHeaderDateLabel(System.currentTimeMillis()),
            showDate = true
        ),
        onQuickAdd = { tasksViewModel.createTaskForToday(it) },
        onBackClick = onBackClick
    )
}

@Composable
fun WidgetScreenContent(
    items: List<TodayWidgetItem>,
    doneCount: Int,
    totalCount: Int,
    headerTitle: String,
    onQuickAdd: (String) -> Unit,
    onBackClick: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }

    // Blank submits nothing — the field takes focus instead (the
    // prototype's JS behaviour: an empty Add focuses the input).
    fun submit() {
        if (text.isBlank()) {
            focusRequester.requestFocus()
            return
        }
        onQuickAdd(text)
        text = ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .verticalScroll(rememberScrollState())
            // Batch 9: prototype .screen top 6, sides 18; bottom unchanged.
            .padding(
                start = NudgyTokens.screenPadding,
                end = NudgyTokens.screenPadding,
                top = 6.dp,
                bottom = NudgyTokens.screenPadding
            )
    ) {
        // Backbar (prototype). Batch 8a: shared NudgyBackBar;
        // tag/callback unchanged. Back pops to Settings.
        NudgyBackBar(
            title = stringResource(R.string.settings_section_widget),
            onBack = onBackClick,
            testTag = "widget_backbar"
        )
        // Batch 8a WG2: intro small 13, margin 0/2/14.
        Text(
            text = stringResource(R.string.widget_screen_intro),
            fontSize = 13.sp,
            lineHeight = 19.5.sp,
            color = NudgyMuted,
            modifier = Modifier.padding(start = 2.dp, end = 2.dp, bottom = 14.dp)
        )
        // Preview mock — the Glance widget as it looks on the home
        // screen: logo + date header + done count, the agenda rows
        // (max 3, pdot + "10:30 AM · Buy groceries"), quick-add.
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("widget_preview_mock"),
            shape = NudgyTokens.cardRadius,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = NudgyTokens.cardElevation,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            // Batch 8a WG1: mock pad 18 (gradient/shadow stay
            // partial-approved — flat-card family).
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NudgyLogoMark(width = 18.dp, height = 8.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = headerTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyCharcoal,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = stringResource(
                            R.string.widget_today_done_count,
                            doneCount,
                            totalCount
                        ),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = NudgyMuted
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                if (items.isEmpty()) {
                    // The Glance widget's own empty line — never a
                    // demo row (the brief's rule).
                    Text(
                        text = stringResource(R.string.widget_today_empty),
                        fontSize = 14.sp,
                        color = NudgyMuted,
                        modifier = Modifier.testTag("widget_preview_empty")
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        items.take(TODAY_WIDGET_MAX_ITEMS).forEachIndexed { index, item ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("widget_preview_row_$index")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .background(
                                            widgetPriorityDotColor(item.priority),
                                            CircleShape
                                        )
                                )
                                Spacer(modifier = Modifier.width(9.dp))
                                Text(
                                    text = widgetAgendaRowLine(item),
                                    fontSize = 14.sp,
                                    color = NudgyCharcoal,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Batch 8a WG4 (G6/D11): field colours/text per
                    // the TasksSearchField spec (15.5, dim
                    // placeholder, line -> teal border, white
                    // container); M3 height stays (residual).
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                        placeholder = {
                            Text(
                                stringResource(R.string.widget_today_quick_add_hint),
                                fontSize = 15.5.sp,
                                color = NudgyDim
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        shape = RoundedCornerShape(999.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colorResource(R.color.nudgy_teal),
                            unfocusedBorderColor = NudgyCardBorder,
                            focusedContainerColor = NudgyCard,
                            unfocusedContainerColor = NudgyCard,
                            focusedTextColor = NudgyCharcoal,
                            unfocusedTextColor = NudgyCharcoal,
                            cursorColor = colorResource(R.color.nudgy_teal)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                            .testTag("widget_quick_add_field")
                    )
                    NudgyPillButton(
                        text = stringResource(R.string.widget_add),
                        onClick = { submit() },
                        variant = NudgyPillButtonVariant.Teal,
                        testTag = "widget_quick_add_button"
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        // Sizes card — the prototype's three lines verbatim: the
        // real Glance widget's sizes, informational text only.
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("widget_sizes_card"),
            shape = NudgyTokens.cardRadius,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = NudgyTokens.cardElevation,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            // Batch 8a WG5: card pad 18, kv rows 9/0 + dividers.
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = stringResource(R.string.widget_sizes_title),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal
                )
                Spacer(modifier = Modifier.height(6.dp))
                WidgetSizeRow(
                    label = stringResource(R.string.widget_size_medium),
                    value = stringResource(R.string.widget_size_medium_desc),
                    testTag = "widget_size_medium"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(NudgyCardBorder)
                )
                WidgetSizeRow(
                    label = stringResource(R.string.widget_size_small),
                    value = stringResource(R.string.widget_size_small_desc),
                    testTag = "widget_size_small"
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(NudgyCardBorder)
                )
                WidgetSizeRow(
                    label = stringResource(R.string.widget_tap_behaviour),
                    value = stringResource(R.string.widget_tap_behaviour_desc),
                    testTag = "widget_tap_behaviour"
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

/** One prototype .kv row: label left, bold value right. */
@Composable
private fun WidgetSizeRow(label: String, value: String, testTag: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = NudgyMuted,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = NudgyCharcoal
        )
    }
}
