package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.shenyan.designsystem.components.SyNumericStepper
import com.shenyan.designsystem.components.SyDateCalendar
import com.shenyan.designsystem.components.SyDatePickerField
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shenyan.designsystem.components.SyTimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.SySwitchControl
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.validAutomationCommandSchedule
import java.util.Calendar
import java.util.TimeZone

internal data class TaskEditorStateRefs(
    val editingTaskId: MutableState<String?>,
    val editingGeneration: MutableState<Long?>,
    val prompt: MutableState<String>,
    val cadence: MutableState<AutomationCadence>,
    val firstRunAt: MutableState<Long>,
    val editSchedule: MutableState<TaskEditSchedule?>,
    val customMinutes: MutableState<String>,
    val notify: MutableState<Boolean>,
    val createError: MutableState<String?>,
)

@Composable
internal fun ColumnScope.TaskEditorPane(
    state: TaskEditorStateRefs,
    viewModel: TasksViewModel,
    createInvalidMessage: String,
    visit: TaskEditorVisit,
    saveInProgress: Boolean,
    onReset: () -> Unit,
) {
    val saving = saveInProgress && visit.saving
    val editingTaskId by state.editingTaskId
    var prompt by state.prompt
    var cadence by state.cadence
    var firstRunAt by state.firstRunAt
    var customMinutes by state.customMinutes
    var notify by state.notify
    var createError by state.createError
    val colors = LocalTrailColors.current

    Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
            .padding(bottom = TrailSpace.gap24),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap16),
    ) {
        TaskFormHeading(R.string.trail_tasks_form_goal)
        SyTextField(
            value = prompt,
            enabled = !saving,
            onValueChange = { text -> visit.edit { prompt = text; createError = null } },
            label = { Text(stringResource(R.string.tasks_prompt_label)) },
            placeholder = { Text(stringResource(R.string.tasks_prompt_hint)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 5,
        )
        TrailRule()
        TaskFormHeading(R.string.tasks_schedule_label)
        TaskCadenceOptions(cadence, enabled = !saving) { value ->
            visit.edit { cadence = value; createError = null }
        }
        SyDatePickerField(
            label = stringResource(
                if (editingTaskId == null) R.string.tasks_first_run_label else R.string.tasks_next_run_label,
            ),
            displayValue = taskDateTime(firstRunAt),
            onDateSelected = { time -> visit.edit { firstRunAt = time; createError = null } },
            pickerContent = { onSelect, onDismiss -> TaskSchedulePicker(firstRunAt, onSelect, onDismiss) },
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        )
        if (cadence == AutomationCadence.CUSTOM) {
            SyNumericStepper(
                value = customMinutes.toIntOrNull() ?: 14,
                onValueChange = { minutes ->
                    visit.edit { customMinutes = minutes.toString(); createError = null }
                },
                minimum = 15,
                enabled = !saving && (customMinutes.isEmpty() || customMinutes.toIntOrNull() != null),
                modifier = Modifier.fillMaxWidth(),
                valueContent = {
                    SyTextField(
                        value = customMinutes,
                        onValueChange = { text ->
                            visit.edit {
                                customMinutes = text.filter(Char::isDigit).take(19)
                                createError = null
                            }
                        },
                        label = { Text(stringResource(R.string.tasks_custom_minutes)) },
                        supportingText = { Text(stringResource(R.string.tasks_custom_minutes_hint)) },
                        modifier = Modifier.weight(1f),
                        enabled = !saving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                    )
                },
            )
        }
        TrailRule()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                TaskFormHeading(R.string.tasks_notify_title)
                Text(stringResource(R.string.tasks_notify_hint),
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
            }
            SySwitchControl(checked = notify, enabled = !saving,
                onCheckedChange = { checked -> visit.edit { notify = checked } })
        }
        createError?.let {
            Text(
                it, style = TrailType.support.withTrailReadingWeight(), color = colors.danger,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (saveInProgress) Text(
            stringResource(if (saving) R.string.tasks_editor_saving_hint else R.string.tasks_editor_previous_saving),
            style = TrailType.support.withTrailReadingWeight(), color = colors.supporting,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        TrailButton(
            label = stringResource(
                when {
                    saving -> R.string.trail_tasks_form_saving
                    editingTaskId != null -> R.string.tasks_save
                    else -> R.string.tasks_create
                },
            ),
            onClick = {
                visit.edit {
                    val recurringMinutes = recurringMinutesForEditor(cadence, customMinutes)
                    val seed = state.editSchedule.value
                    val notificationOnly = seed?.isNotificationEdit(prompt, cadence, firstRunAt, recurringMinutes) == true
                    val scheduleType = when (cadence) {
                        AutomationCadence.ONCE -> AutomationScheduleType.ONCE
                        AutomationCadence.DAILY -> AutomationScheduleType.DAILY
                        AutomationCadence.WEEKLY -> AutomationScheduleType.WEEKLY
                        AutomationCadence.MONTHLY -> AutomationScheduleType.MONTHLY
                        AutomationCadence.CUSTOM -> AutomationScheduleType.INTERVAL
                    }
                    if (prompt.isBlank() || (editingTaskId == null) != (seed == null) ||
                        !notificationOnly && !validAutomationCommandSchedule(
                            AutomationMode.WORK, scheduleType, firstRunAt, recurringMinutes,
                            System.currentTimeMillis())) {
                        createError = createInvalidMessage
                    } else {
                        createError = null
                        visit.submit(onReset) { receipt ->
                            viewModel.saveManualWorkTask(
                                editingId = editingTaskId,
                                expectedGeneration = state.editingGeneration.value,
                                prompt = prompt,
                                firstRunAt = firstRunAt, recurringMinutes = recurringMinutes,
                                scheduleType = scheduleType, notify = notify,
                                expectedNotify = seed?.notify, notificationOnly = notificationOnly,
                                onComplete = receipt,
                            )
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !saveInProgress,
        )
        TrailButton(
            label = stringResource(if (saving) R.string.common_close else R.string.common_cancel),
            onClick = onReset, kind = TrailButtonKind.QUIET, modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TaskFormHeading(label: Int) {
    Text(
        stringResource(label),
        color = LocalTrailColors.current.text, style = TrailType.title.withTrailReadingWeight(),
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun TaskCadenceOptions(
    selectedCadence: AutomationCadence,
    enabled: Boolean,
    onSelect: (AutomationCadence) -> Unit,
) {
    val options = listOf(
        AutomationCadence.ONCE to R.string.tasks_schedule_once,
        AutomationCadence.DAILY to R.string.tasks_schedule_daily,
        AutomationCadence.WEEKLY to R.string.tasks_schedule_weekly,
        AutomationCadence.MONTHLY to R.string.tasks_schedule_monthly,
        AutomationCadence.CUSTOM to R.string.tasks_schedule_custom,
    )
    Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        for (group in options.chunked(2)) Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            for ((option, label) in group) {
                val checked = option == selectedCadence
                TrailButton(
                    label = stringResource(label), enabled = enabled, onClick = { onSelect(option) },
                    modifier = Modifier.weight(1f).semantics { selected = checked },
                    kind = if (checked) TrailButtonKind.SECONDARY else TrailButtonKind.QUIET,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskSchedulePicker(
    initialMillis: Long,
    onPicked: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = remember(initialMillis) {
        Calendar.getInstance().apply {
            timeInMillis = maxOf(initialMillis, System.currentTimeMillis() + 60_000L)
        }
    }
    // Material DatePicker uses UTC midnight; convert the user's local calendar date explicitly.
    val initialUtcDay = remember(initialMillis) {
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                initial.get(Calendar.YEAR),
                initial.get(Calendar.MONTH),
                initial.get(Calendar.DAY_OF_MONTH),
            )
        }.timeInMillis
    }
    val dateState = rememberDatePickerState(initialSelectedDateMillis = initialUtcDay)
    val timeState = rememberTimePickerState(
        initialHour = initial.get(Calendar.HOUR_OF_DAY),
        initialMinute = initial.get(Calendar.MINUTE),
        is24Hour = true,
    )
    var choosingTime by rememberSaveable { mutableStateOf(false) }
    val selectedMillis = dateState.selectedDateMillis?.let { utcDay ->
        val utcCalendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcDay
        }
        Calendar.getInstance().apply {
            set(
                utcCalendar.get(Calendar.YEAR),
                utcCalendar.get(Calendar.MONTH),
                utcCalendar.get(Calendar.DAY_OF_MONTH),
                timeState.hour,
                timeState.minute,
            )
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val validTime = selectedMillis != null && selectedMillis >= System.currentTimeMillis() + 60_000L

    SyResponsiveSheet(
        title = stringResource(
            if (choosingTime) R.string.app_schedule_choose_time else R.string.app_schedule_choose_date,
        ),
        // A native swipe/back may already have hidden the sheet. Only the visible date action
        // changes steps; dismissing returns to the still-intact parent draft.
        onDismiss = onDismiss,
        scrollable = true,
        seamlessBackground = false,
    ) {
        if (!choosingTime) {
            SyDateCalendar(dateState)
            TrailButton(
                label = stringResource(R.string.app_schedule_next),
                onClick = { choosingTime = true },
                enabled = dateState.selectedDateMillis != null,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            ) {
                SyTimeInput(state = timeState)
            }
            if (!validTime) {
                Text(
                    stringResource(R.string.app_schedule_future_hint),
                    style = TrailType.metadata.withTrailReadingWeight(),
                    color = LocalTrailColors.current.danger,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
            ) {
                TrailButton(
                    label = stringResource(R.string.trail_tasks_form_back_date),
                    onClick = { choosingTime = false },
                    kind = TrailButtonKind.QUIET,
                    modifier = Modifier.weight(1f),
                )
                TrailButton(
                    label = stringResource(R.string.common_ok),
                    onClick = { selectedMillis?.let(onPicked) },
                    enabled = validTime,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}


internal fun formatMinuteOfDay(minuteOfDay: Int): String =
    "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutomationTimePickerSheet(
    initialMinuteOfDay: Int,
    onPicked: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val time = rememberTimePickerState(
        initialHour = initialMinuteOfDay / 60,
        initialMinute = initialMinuteOfDay % 60,
        is24Hour = true,
    )
    SyResponsiveSheet(
        title = stringResource(R.string.tasks_schedule_label),
        onDismiss = onDismiss,
        scrollable = true,
        footer = {
            TrailButton(
                label = stringResource(R.string.common_ok),
                onClick = { onPicked(time.hour * 60 + time.minute) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) { SyTimeInput(state = time) }
}
