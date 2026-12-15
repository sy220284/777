package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.shenyan.designsystem.components.SyNumericStepper
import com.shenyan.designsystem.components.SyDateCalendar
import com.shenyan.designsystem.components.SyDatePickerField
import com.shenyan.designsystem.foundation.SyMetric


import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.SySwitchControl
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.validAutomationCommandSchedule
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.shenyan.designsystem.components.SyGroupCard
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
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
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current

    Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        SyGroupCard {
            Text(
                stringResource(
                    if (editingTaskId != null) R.string.tasks_edit else R.string.tasks_new,
                ),
                style = SyType.base16Strong.withReadingWeight(),
                color = colors.text,
            )
            SyTextField(
                value = prompt,
                enabled = !saving,
                onValueChange = { text ->
                    visit.edit { prompt = text; createError = null }
                },
                label = { Text(stringResource(R.string.tasks_prompt_label)) },
                placeholder = { Text(stringResource(R.string.tasks_prompt_hint)) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 5,
            )
        }
        // Screen 13: goal, schedule and execution notifications are separate
        // panels. Keep the actual task's prompt and schedule as the only data owners.
        SyGroupCard {
            Text(
                stringResource(R.string.tasks_schedule_label),
                style = SyType.small13Strong.withReadingWeight(),
                color = colors.textSecondary,
            )
            CadenceRow(
                first = AutomationCadence.ONCE,
                firstLabel = stringResource(R.string.tasks_schedule_once),
                second = AutomationCadence.DAILY,
                secondLabel = stringResource(R.string.tasks_schedule_daily),
                selected = cadence,
                enabled = !saving,
                onSelect = { value ->
                    visit.edit { cadence = value; createError = null }
                },
            )
            CadenceRow(
                first = AutomationCadence.WEEKLY,
                firstLabel = stringResource(R.string.tasks_schedule_weekly),
                second = AutomationCadence.MONTHLY,
                secondLabel = stringResource(R.string.tasks_schedule_monthly),
                selected = cadence,
                enabled = !saving,
                onSelect = { value ->
                    visit.edit { cadence = value; createError = null }
                },
            )
            SyDatePickerField(
                label = stringResource(
                    if (editingTaskId == null) R.string.tasks_first_run_label else R.string.tasks_next_run_label,
                ),
                displayValue = taskDateTime(firstRunAt),
                onDateSelected = { time ->
                    visit.edit { firstRunAt = time; createError = null }
                },
                pickerContent = { onSelect, onDismiss ->
                    TaskSchedulePicker(firstRunAt, onSelect, onDismiss)
                },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
            )
            SyButton(
                text = stringResource(R.string.tasks_schedule_custom),
                enabled = !saving,
                onClick = { visit.edit { cadence = AutomationCadence.CUSTOM; createError = null } },
                variant = if (cadence == AutomationCadence.CUSTOM) SyButtonVariant.Outline else SyButtonVariant.Ghost,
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
        }
        SyGroupCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.tasks_notify_title),
                        style = SyType.small13Strong.withReadingWeight(),
                        color = colors.text,
                    )
                    Text(
                        stringResource(R.string.tasks_notify_hint),
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textTertiary,
                    )
                }
                SySwitchControl(
                    checked = notify,
                    enabled = !saving,
                    onCheckedChange = { checked -> visit.edit { notify = checked } },
                )
            }
            createError?.let {
                Text(
                    it,
                    style = SyType.small13.withReadingWeight(),
                    color = colors.dangerInk,
                )
            }
        }
    }
    if (saveInProgress) {
        Text(
            stringResource(if (saving) R.string.tasks_editor_saving_hint else R.string.tasks_editor_previous_saving),
            style = SyType.small13.withReadingWeight(), color = colors.textSecondary,
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        SyButton(
            text = stringResource(if (saving) R.string.common_close else R.string.common_cancel),
            onClick = onReset,
            variant = SyButtonVariant.Outline,
            modifier = Modifier.weight(1f),
            size = SyButtonSize.Large,
        )
        SyButton(
            text = stringResource(
                if (editingTaskId != null) R.string.tasks_save else R.string.tasks_create,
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
            modifier = Modifier.weight(1f),
            size = SyButtonSize.Large,
            enabled = !saveInProgress,
            loading = saving,
        )
    }
}

@Composable
private fun CadenceRow(
    first: AutomationCadence,
    firstLabel: String,
    second: AutomationCadence,
    secondLabel: String,
    selected: AutomationCadence,
    enabled: Boolean,
    onSelect: (AutomationCadence) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        SyButton(
            text = firstLabel,
            enabled = enabled,
            onClick = { onSelect(first) },
            modifier = Modifier.weight(1f),
            variant = if (selected == first) SyButtonVariant.Info else SyButtonVariant.Ghost,
            size = SyButtonSize.Small,
        )
        SyButton(
            text = secondLabel,
            enabled = enabled,
            onClick = { onSelect(second) },
            modifier = Modifier.weight(1f),
            variant = if (selected == second) SyButtonVariant.Info else SyButtonVariant.Ghost,
            size = SyButtonSize.Small,
        )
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
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        if (!choosingTime) {
            SyDateCalendar(dateState)
            SyButton(
                text = stringResource(R.string.app_schedule_next),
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
                    style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.warningInk,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            ) {
                SyButton(
                    text = stringResource(R.string.common_back),
                    onClick = { choosingTime = false },
                    variant = SyButtonVariant.Ghost,
                    modifier = Modifier.weight(1f),
                )
                SyButton(
                    text = stringResource(R.string.common_ok),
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
            SyButton(
                text = stringResource(R.string.common_ok),
                onClick = { onPicked(time.hour * 60 + time.minute) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) { SyTimeInput(state = time) }
}
