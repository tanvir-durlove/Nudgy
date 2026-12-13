package com.nextgentool.nudgy.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.domain.dayLabel
import com.nextgentool.nudgy.domain.model.BuiltInTemplates
import com.nextgentool.nudgy.domain.model.TaskTemplate
import com.nextgentool.nudgy.domain.model.TemplateDraft
import com.nextgentool.nudgy.ui.components.DeleteErrorToastEffect
import com.nextgentool.nudgy.ui.components.NudgyDatePickerDialog
import com.nextgentool.nudgy.ui.components.NudgyDialog
import com.nextgentool.nudgy.ui.components.NudgyPillButton
import com.nextgentool.nudgy.ui.components.NudgyPillButtonVariant
import com.nextgentool.nudgy.ui.components.NudgySheet
import com.nextgentool.nudgy.ui.components.NudgySheetHeader
import com.nextgentool.nudgy.ui.components.NudgyToast
import com.nextgentool.nudgy.ui.components.priorityDotColor
import com.nextgentool.nudgy.ui.components.formatMinutesCompactLocalized
import com.nextgentool.nudgy.ui.theme.NudgyAccent
import com.nextgentool.nudgy.ui.theme.NudgyCanvas
import com.nextgentool.nudgy.ui.theme.NudgyCardBorder
import com.nextgentool.nudgy.ui.theme.NudgyCharcoal
import com.nextgentool.nudgy.ui.theme.NudgyDim
import com.nextgentool.nudgy.ui.theme.NudgyMuted
import com.nextgentool.nudgy.ui.theme.NudgyTokens
import com.nextgentool.nudgy.ui.theme.NudgyTrack
import com.nextgentool.nudgy.ui.viewmodel.TemplatesViewModel
import com.nextgentool.nudgy.ui.components.NudgyBackBar
import com.nextgentool.nudgy.ui.components.NudgyIcons
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Sprint 1-4 — templates screen (Feature 13, spec §6).
 *
 * Lists the 3 approved built-in templates plus the user's own.
 * "Use template" asks for ONE due date (today / tomorrow / a date)
 * and creates all its tasks together at 9:00 local on that day.
 * Own templates can be created / edited / deleted; built-ins are
 * read-only (the ViewModel refuses built-in edits as a backstop).
 * Deleting a template never deletes the tasks it created.
 *
 * Sprint 7 — rebuilt to the prototype (scr-templates): the TopAppBar
 * and the FAB are gone; the top is a back Row ("Templates") + the
 * prototype intro line, then the template list, then a ghost
 * "Create custom template" button that reveals an INLINE create card
 * (label + field + teal Save) in the list flow. Creating uses the
 * same editor form, validation and ViewModel call as the dialog did;
 * the dialog stays for EDITING only. Design-only: the ViewModel, the
 * 3 built-ins, create/update/delete, the due-date flow and the
 * messages are untouched (Batch 8b T8 routes them through
 * the ink NudgyToast instead of the white Snackbar).
 *
 * Design fix 15 (M-1…M-4) — the card is prototype-exact (19sp Bold
 * name + English sub + "Total X" chip, priority dots, subtask lines,
 * bold estimates, dividers); the inline create card has NO Cancel —
 * the ghost button toggles it, which discards what was typed, so no
 * dismiss is lost; "Use template" opens a bottom sheet (prototype
 * sheet-template) instead of a dialog; the empty-state line is gone —
 * the list is never empty in practice (the built-ins seed eagerly in
 * init and cannot be deleted), and the prototype has no such copy.
 * Disclosed deviations: Edit/Delete + the "Built-in" label stay (the
 * static mock has no custom templates — editing/deleting your own
 * and the read-only marker are established Sprint 1-4 behaviour),
 * so the Total chip is not the last element in the header row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(
    onBack: () -> Unit,
    viewModel: TemplatesViewModel = hiltViewModel()
) {
    val templates by viewModel.templates.collectAsState()
    DeleteErrorToastEffect(viewModel.deleteError)
    var pendingTemplate by remember { mutableStateOf<TaskTemplate?>(null) }
    var editorTemplate by remember { mutableStateOf<TaskTemplate?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    // Sprint 7 — the inline create card (prototype): its state is
    // hoisted to the screen (not inside the LazyColumn item) so
    // scrolling the card out of view does not discard what was typed.
    var showCreateCard by remember { mutableStateOf(false) }
    var createState by remember { mutableStateOf(TemplateEditorState(null)) }

    // Batch 8b (T8/D13): the white Snackbar + Scaffold are gone;
    // "added" messages route through the app-level ink
    // NudgyToast (same message semantics). Insets: the host
    // Scaffold in NavHost owns them; verify on device.
    // Batch 8b (T1/G2): sides 18, top 6 (was 16h/12v).
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NudgyCanvas)
            .padding(top = 6.dp)
            .testTag("templates_screen")
    ) {
        // Sprint 7 — backbar (prototype). Batch 8a: shared
        // NudgyBackBar in wrapper form (this host pads only
        // vertically, so the wrapper supplies the 18dp inset);
        // tag/callback unchanged. Screen geometry is 8b.
        Box(modifier = Modifier.padding(horizontal = 18.dp)) {
            NudgyBackBar(
                title = stringResource(R.string.templates_title),
                onBack = onBack,
                testTag = "templates_backbar"
            )
        }
        // Batch 8b (T1): intro margin 0 2px 4px inside the 18
        // inset; list sides 18, card margin-bottom 14.
        Text(
            text = stringResource(R.string.templates_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = NudgyMuted,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp)
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .testTag("templates_list")
        ) {
            // Design fix 15 (M-4) — no empty-state line: the
            // prototype has none, and the list is never empty in
            // practice (the built-ins seed eagerly in init and
            // cannot be deleted). While the seed is still loading
            // the list is simply empty for a frame.
            items(templates, key = { it.id }) { template ->
                TemplateCard(
                    template = template,
                    onUse = { pendingTemplate = template },
                    onEdit = {
                        editorTemplate = template
                        showEditor = true
                    },
                    onDelete = { viewModel.deleteTemplate(template) }
                )
            }
            // Sprint 7 — the ghost "Create custom template"
            // button replaces the FAB (prototype .btn-ghost,
            // block). It toggles the inline card below; hiding
            // the card discards what was typed.
            item(key = "create_button") {
                // Batch 8b (T6/T1): prototype .btn-ghost — white
                // bg, 1px line border, icon 18, min-height 44,
                // 15/500. Its margin-top 4 collapses into the
                // last card's margin-bottom 14 (= list gap 14).
                OutlinedButton(
                    onClick = {
                        if (showCreateCard) {
                            createState = TemplateEditorState(null)
                        }
                        showCreateCard = !showCreateCard
                    },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, NudgyCardBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = NudgyCharcoal
                    ),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("new_template_button")
                ) {
                    Icon(
                        modifier = Modifier.size(18.dp),
                        imageVector = NudgyIcons.Add,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.templates_create_button),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            // Sprint 7 — the inline create card (prototype): the
            // dialog's CREATE-mode content, in the list flow —
            // name field + task rows + teal Save. Same validation
            // and the same ViewModel call as the dialog had.
            if (showCreateCard) {
                item(key = "create_card") {
                    Surface(
                        shape = NudgyTokens.cardRadius,
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = NudgyTokens.cardElevation,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_template_card")
                    ) {
                        // Batch 8b (T5): prototype .card pad 18.
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = stringResource(R.string.templates_create_title),
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = NudgyCharcoal
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            TemplateEditorForm(
                                state = createState,
                                usePlaceholders = true,
                                tagPrefix = "create"
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                enabled = createState.isValid,
                                onClick = {
                                    viewModel.createTemplate(
                                        createState.name.trim(),
                                        createState.toDrafts()
                                    )
                                    createState = TemplateEditorState(null)
                                    showCreateCard = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorResource(R.color.nudgy_teal),
                                    contentColor = Color.White,
                                    disabledContainerColor = NudgyTrack,
                                    disabledContentColor = NudgyDim
                                ),
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = PaddingValues(
                                    horizontal = 20.dp, vertical = 10.dp
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                                    .testTag("create_template_save")
                            ) {
                                Text(
                                    text = stringResource(R.string.templates_create_save),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White
                                )
                            }
                            // Design fix 15 (M-2) — no Cancel: the
                            // ghost button above toggles this card
                            // closed and discards what was typed,
                            // so the prototype's dismiss-less card
                            // loses no behaviour.
                        }
                    }
                }
            }
        }
    }

    // Design fix 15 (M-3) — "Use template" opens the prototype's
    // bottom sheet (sheet-template), not a dialog. The sheet owns
    // the day choice; creating + the toast still happen here.
    pendingTemplate?.let { template ->
        // i18n PR-1 — read the toast messages here (composable
        // scope); the launch below cannot call stringResource.
        val addedTodayMessage =
            stringResource(R.string.templates_added_today, template.drafts.size)
        val addedTomorrowMessage =
            stringResource(R.string.templates_added_tomorrow, template.drafts.size)
        val addedMessage = stringResource(R.string.templates_added, template.drafts.size)
        TemplateUseSheet(
            template = template,
            onDismiss = { pendingTemplate = null },
            onAdd = { date ->
                viewModel.createTasksFromTemplate(
                    template,
                    viewModel.dueEpochMillisFor(date)
                )
                pendingTemplate = null
                // Batch 8b (T8/D13): same message, ink toast.
                val today = LocalDate.now()
                val message = when (date) {
                    today -> addedTodayMessage
                    today.plusDays(1) -> addedTomorrowMessage
                    else -> addedMessage
                }
                NudgyToast.show(message)
            }
        )
    }

    // Sprint 7 — the dialog is EDIT-only now (creating moved to the
    // inline card); editorTemplate is never null while it is open.
    val editingTemplate = editorTemplate
    if (showEditor && editingTemplate != null) {
        TemplateEditorDialog(
            template = editingTemplate,
            onDismiss = { showEditor = false },
            onSave = { name, drafts ->
                viewModel.updateTemplate(
                    editingTemplate.copy(name = name, drafts = drafts)
                )
                showEditor = false
            }
        )
    }
}

/**
 * Design fix 15 (M-3) — the "Use template" bottom sheet (prototype
 * sheet-template): title + sub + Today / Tomorrow / Pick a date seg
 * + teal "Add tasks". The sheet owns the day choice (and the date
 * picker for Pick); [onAdd] creates the tasks on the chosen day.
 * Picking a date but dismissing the picker without choosing falls
 * back to Today, so "Add tasks" always has a date.
 */
private enum class UseDay { TODAY, TOMORROW, PICK }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplateUseSheet(
    template: TaskTemplate,
    onDismiss: () -> Unit,
    onAdd: (LocalDate) -> Unit
) {
    var selectedDay by remember { mutableStateOf(UseDay.TODAY) }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    val displayName = builtInDisplayName(template) ?: template.name

    // Design Fix Batch 4: shared sheet chrome + padding only —
    // the content below is unchanged (Templates content = later
    // batch). The wrapper owns 20 horizontal / 22+nav bottom.
    NudgySheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("template_use_sheet")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Batch 8b (T7): shared sheet header (chrome closed
            // B4); close CD unchanged.
            NudgySheetHeader(
                title = stringResource(R.string.templates_use_title, displayName),
                onClose = onDismiss,
                closeContentDescription = stringResource(R.string.common_close)
            )
            Text(
                text = stringResource(
                    R.string.templates_use_sub,
                    template.drafts.size,
                    formatMinutesCompactLocalized(template.totalEstimatedMinutes)
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = NudgyMuted
            )
            // Batch 8b (T7): sub margin-bottom 12.
            Spacer(modifier = Modifier.height(12.dp))
            // Prototype .seg: pill container, selected = white + ink
            // + shadow, unselected = transparent + muted.
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .background(NudgyTrack)
                    .padding(4.dp)
            ) {
                UseDay.entries.forEach { day ->
                    val selected = selectedDay == day
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .then(
                                if (selected) {
                                    Modifier
                                        .shadow(1.dp, RoundedCornerShape(999.dp))
                                        .background(
                                            MaterialTheme.colorScheme.surface,
                                            RoundedCornerShape(999.dp)
                                        )
                                } else {
                                    Modifier
                                }
                            )
                            .clickable {
                                if (day == UseDay.PICK) {
                                    selectedDay = UseDay.PICK
                                    showDatePicker = true
                                } else {
                                    selectedDay = day
                                    pickedDate = null
                                }
                            }
                    ) {
                        Text(
                            text = stringResource(
                                when (day) {
                                    UseDay.TODAY -> R.string.templates_use_today
                                    UseDay.TOMORROW -> R.string.templates_use_tomorrow
                                    UseDay.PICK -> R.string.templates_use_pick_date
                                }
                            ),
                            // Batch 8b (T7): prototype .seg 14/500.
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (selected) NudgyCharcoal else NudgyMuted
                        )
                    }
                }
            }
            val chosenDate = pickedDate
            if (selectedDay == UseDay.PICK && chosenDate != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(
                        R.string.templates_use_due,
                        dayLabel(
                            chosenDate.atStartOfDay(ZoneId.systemDefault())
                                .toInstant().toEpochMilli()
                        )
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NudgyMuted
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            // Batch 8b (T7/G5): explicit pill geometry.
            Button(
                onClick = {
                    val date = when (selectedDay) {
                        UseDay.TODAY -> LocalDate.now()
                        UseDay.TOMORROW -> LocalDate.now().plusDays(1)
                        UseDay.PICK -> pickedDate ?: LocalDate.now()
                    }
                    onAdd(date)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .testTag("template_use_add")
            ) {
                Text(
                    text = stringResource(R.string.templates_use_add),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
        }
    }

    if (showDatePicker) {
        NudgyDatePickerDialog(
            initialDateMillis = System.currentTimeMillis(),
            onDateSelected = { millis ->
                pickedDate = Instant.ofEpochMilli(millis)
                    .atZone(ZoneId.systemDefault()).toLocalDate()
                selectedDay = UseDay.PICK
                showDatePicker = false
            },
            onDismiss = {
                showDatePicker = false
                // No date chosen: fall back to Today so "Add tasks"
                // always has a date.
                if (pickedDate == null) selectedDay = UseDay.TODAY
            }
        )
    }
}

/**
 * Design fix 15 (M-1) — the prototype's name for the 3 built-ins
 * (prototype `en`, verbatim in the EN locale). i18n follow-up PR-1
 * (D-1): locale-aware — the Bengali names (দৈনিক রুটিন / পড়াশোনা /
 * কাজ) in the bn locale. Custom templates have no built-in name, so
 * they get none — never invented.
 */
@Composable
private fun builtInDisplayName(template: TaskTemplate): String? = when (template.id) {
    BuiltInTemplates.DAILY_ROUTINE_ID -> stringResource(R.string.templates_builtin_daily_routine)
    BuiltInTemplates.STUDY_ID -> stringResource(R.string.templates_builtin_study)
    BuiltInTemplates.WORK_ID -> stringResource(R.string.templates_builtin_work)
    else -> null
}

/**
 * Design fix 15 (M-1) — the prototype's .pdot: high coral, medium
 * teal, low muted — the same mapping as Plan fix 13 (high coral is
 * allowed by the design law: priority dots only).
 */

@Composable
// Internal so the Batch 8b specimen renders the real card.
internal fun TemplateCard(
    template: TaskTemplate,
    onUse: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = NudgyTokens.cardRadius,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = NudgyTokens.cardElevation,
        border = BorderStroke(1.dp, NudgyCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("template_card_${template.id}")
    ) {
        // Batch 8b (T2): prototype .card padding 18.
        Column(modifier = Modifier.padding(18.dp)) {
            // Design fix 15 (M-1) — prototype header: 19sp Bold name
            // + built-in name sub + "Total X" chip. The "N tasks ·" meta is
            // gone (the prototype has no count — the rows show it).
            // Edit/Delete + "Built-in" stay after the chip (established
            // Sprint 1-4 behaviour), so the chip is not last — disclosed.
            // Batch 8b (T2): prototype header — baseline row,
            // name + English inline, gap 10.
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = template.name,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = NudgyCharcoal,
                    modifier = Modifier.weight(1f, fill = false)
                )
                // The sub is the name in the other language: in
                // the EN locale the title is the seeded Bengali
                // name and the sub is its English name. In the
                // bn locale both are the same string, so the sub
                // would duplicate the title — hide it then.
                builtInDisplayName(template)?.let { builtinName ->
                    if (builtinName != template.name) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = builtinName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NudgyMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(NudgyCanvas)
                        .border(1.dp, NudgyCardBorder, RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .testTag("template_total_chip")
                ) {
                    Text(
                        text = stringResource(
                            R.string.templates_total_chip,
                            formatMinutesCompactLocalized(template.totalEstimatedMinutes)
                        ),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = NudgyMuted
                    )
                }
                if (template.isBuiltIn) {
                    Spacer(modifier = Modifier.width(8.dp))
                    // Batch 8b (T2): Built-in = tiny muted (was
                    // teal accent).
                    Text(
                        text = stringResource(R.string.templates_builtin),
                        fontSize = 12.sp,
                        color = NudgyMuted
                    )
                } else {
                    // Batch 8b (T2): 40dp icon targets.
                    IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) {
                        Icon(NudgyIcons.Pencil, contentDescription = stringResource(R.string.templates_edit), modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) {
                        Icon(NudgyIcons.Trash, contentDescription = stringResource(R.string.templates_delete), modifier = Modifier.size(22.dp))
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            // Design fix 15 (M-1) — prototype task rows: priority dot
            // + title + "Subtasks: a · b" line + bold est on the right,
            // 1px divider between rows (never before the first).
            // The "•" prefix is gone — the dot is the bullet.
            template.drafts.forEachIndexed { index, draft ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(NudgyCardBorder)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(priorityDotColor(draft.priority))
                            .testTag("template_priority_dot")
                    )
                    // Batch 8b (T3): subtaskrow gap 10.
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = draft.title,
                            fontSize = 14.5.sp,
                            color = NudgyCharcoal
                        )
                        if (draft.subtaskTitles.isNotEmpty()) {
                            Text(
                                text = stringResource(
                                    R.string.templates_subtasks,
                                    draft.subtaskTitles.joinToString(" · ")
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = NudgyMuted
                            )
                        }
                    }
                    Text(
                        text = draft.estimatedMinutes?.let { formatMinutesCompactLocalized(it) }
                            ?: stringResource(R.string.templates_no_estimate),
                        // Batch 8b (T3): prototype tiny + 600.
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NudgyMuted
                    )
                }
            }
            // Batch 8b (T4): margin-top 14, explicit pill.
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onUse,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorResource(R.color.nudgy_teal),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .testTag("use_template_${template.id}")
            ) {
                Text(
                    text = stringResource(R.string.templates_use),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
            }
        }
    }
}


/** One editable draft row inside the template editor dialog. */
private class DraftEditorRow(
    title: String,
    estimate: String,
    priority: Priority
) {
    var title by mutableStateOf(title)
    var estimate by mutableStateOf(estimate)
    var priority by mutableStateOf(priority)
}

/**
 * Sprint 7 — the editor state shared by the edit dialog and the
 * inline create card: the name + one editable row per draft. The
 * validation is exactly the dialog's old rule (a non-blank name and
 * at least one non-blank draft); [toDrafts] drops blank rows and
 * trims titles, as the dialog's Save did.
 */
private class TemplateEditorState(template: TaskTemplate?) {
    var name by mutableStateOf(template?.name ?: "")
    val drafts = mutableStateListOf<DraftEditorRow>().apply {
        (template?.drafts ?: listOf(TemplateDraft(title = ""))).forEach { draft ->
            add(
                DraftEditorRow(
                    title = draft.title,
                    estimate = draft.estimatedMinutes?.toString() ?: "",
                    priority = draft.priority
                )
            )
        }
    }

    val isValid: Boolean get() =
        name.isNotBlank() && drafts.any { it.title.isNotBlank() }

    fun toDrafts(): List<TemplateDraft> =
        drafts.filter { it.title.isNotBlank() }.map {
            TemplateDraft(
                title = it.title.trim(),
                estimatedMinutes = it.estimate.toIntOrNull(),
                priority = it.priority
            )
        }
}

@Composable
private fun rememberTemplateEditorState(template: TaskTemplate?) =
    remember { TemplateEditorState(template) }

/**
 * Sprint 7 — the name + draft rows shared by the edit dialog and the
 * inline create card (the dialog's old content, moved out verbatim
 * apart from the label/placeholder switch). Dialog mode uses floating
 * labels ("Template name", "Task 1"); the inline card uses the
 * prototype's placeholders. [tagPrefix] scopes the testTags
 * ("create" / "edit") so the two forms never collide when both are
 * composed at once (the dialog can open over an open create card).
 */
/** Batch 8b (T9/G6): B7 TasksSearchField colours, shared by the editor fields. */
@Composable
private fun templateFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = colorResource(R.color.nudgy_teal),
    unfocusedBorderColor = NudgyCardBorder,
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    focusedTextColor = NudgyCharcoal,
    unfocusedTextColor = NudgyCharcoal,
    cursorColor = colorResource(R.color.nudgy_teal)
)

@Composable
private fun TemplateEditorForm(
    state: TemplateEditorState,
    usePlaceholders: Boolean,
    tagPrefix: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Batch 8b (T9/G6/D11): field colours/text copy the B7
        // TasksSearchField spec; M3 height residual stays.
        OutlinedTextField(
            shape = NudgyTokens.fieldRadius,
            textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
            colors = templateFieldColors(),
            value = state.name,
            onValueChange = { state.name = it },
            label = if (!usePlaceholders) {
                { Text(stringResource(R.string.templates_name_label)) }
            } else {
                null
            },
            placeholder = if (usePlaceholders) {
                {
                    Text(
                        stringResource(R.string.templates_create_name_hint),
                        fontSize = 15.5.sp,
                        color = NudgyDim
                    )
                }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}_template_name")
        )
        state.drafts.forEachIndexed { index, row ->
            Column {
                OutlinedTextField(
                    shape = NudgyTokens.fieldRadius,
                    textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                    colors = templateFieldColors(),
                    value = row.title,
                    onValueChange = { row.title = it },
                    label = if (!usePlaceholders) {
                        { Text(stringResource(R.string.templates_task_number, index + 1)) }
                    } else {
                        null
                    },
                    placeholder = if (usePlaceholders) {
                        {
                            Text(
                                text = if (index == 0) {
                                    stringResource(R.string.templates_create_task_hint)
                                } else {
                                    stringResource(R.string.templates_task_number, index + 1)
                                },
                                fontSize = 15.5.sp,
                                color = NudgyDim
                            )
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${tagPrefix}_template_task_$index")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        shape = NudgyTokens.fieldRadius,
                        textStyle = TextStyle(fontSize = 15.5.sp, color = NudgyCharcoal),
                        colors = templateFieldColors(),
                        value = row.estimate,
                        onValueChange = { row.estimate = it.filter { c -> c.isDigit() } },
                        label = { Text(stringResource(R.string.templates_minutes)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        ),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Priority.entries.forEach { priority ->
                        TextButton(
                            onClick = { row.priority = priority },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = stringResource(
                                    when (priority) {
                                        Priority.HIGH -> R.string.templates_priority_high
                                        Priority.MEDIUM -> R.string.templates_priority_medium
                                        Priority.LOW -> R.string.templates_priority_low
                                    }
                                ),
                                color = if (row.priority == priority) {
                                    NudgyAccent
                                } else {
                                    NudgyMuted
                                }
                            )
                        }
                    }
                }
                if (state.drafts.size > 1) {
                    TextButton(onClick = { state.drafts.removeAt(index) }) {
                        Text(stringResource(R.string.templates_remove_task))
                    }
                }
            }
        }
        TextButton(
            onClick = { state.drafts.add(DraftEditorRow("", "", Priority.MEDIUM)) }
        ) { Text(stringResource(R.string.common_add_task)) }
    }
}

@Composable
private fun TemplateEditorDialog(
    template: TaskTemplate,
    onDismiss: () -> Unit,
    onSave: (String, List<TemplateDraft>) -> Unit
) {
    // Sprint 7 — edit-only: creating moved to the inline card, so the
    // template is never null here and the title is always "Edit
    // template". The form and the validation are shared with the card.
    val state = rememberTemplateEditorState(template)
    // Design Fix Batch 4: shared dialog shell only — the form is
    // unchanged. The shell caps at 88% without scrolling (the old
    // AlertDialog text area scrolled), so the form scrolls in the
    // leftover height and Save/Cancel stay reachable.
    NudgyDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.templates_edit),
        dismissButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                variant = NudgyPillButtonVariant.Ghost
            )
        },
        confirmButton = {
            NudgyPillButton(
                text = stringResource(R.string.common_save),
                onClick = { onSave(state.name.trim(), state.toDrafts()) },
                modifier = Modifier.fillMaxWidth(),
                enabled = state.isValid
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
            TemplateEditorForm(
                state = state,
                usePlaceholders = false,
                tagPrefix = "edit"
            )
        }
    }
}
