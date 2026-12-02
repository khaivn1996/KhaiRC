package com.khaiit.kremote.feature.tuya

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.khaiit.kremote.core.ui.R as CoreUiR
import com.khaiit.kremote.core.ui.text.asString
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val dayLabels = listOf(
    R.string.tuya_timer_day_mon, R.string.tuya_timer_day_tue, R.string.tuya_timer_day_wed,
    R.string.tuya_timer_day_thu, R.string.tuya_timer_day_fri, R.string.tuya_timer_day_sat,
    R.string.tuya_timer_day_sun
)

@Composable
internal fun TuyaTimerDialog(
    state: TuyaTimerState,
    labels: Map<String, String>,
    now: () -> ZonedDateTime,
    onRefresh: () -> Unit,
    onAdd: (TuyaTimerDraft) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TuyaTimer?>(null) }
    val canChange = !state.busy && !state.needsRefresh
    when {
        adding -> TuyaTimerForm(labels, now, onDismiss = { adding = false }) { draft ->
            adding = false
            onAdd(draft)
        }
        deleting != null -> {
            val timer = checkNotNull(deleting)
            AlertDialog(
                onDismissRequest = { deleting = null },
                title = { Text(stringResource(R.string.tuya_timer_delete)) },
                text = { Text(stringResource(R.string.tuya_timer_delete_prompt)) },
                confirmButton = {
                    TextButton(enabled = canChange, onClick = {
                        deleting = null
                        onDelete(timer.id)
                    }) { Text(stringResource(R.string.tuya_timer_delete)) }
                },
                dismissButton = {
                    TextButton(onClick = { deleting = null }) { Text(stringResource(CoreUiR.string.common_cancel)) }
                }
            )
        }
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.tuya_timer_title)) },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    if (state.busy) Text(stringResource(R.string.tuya_timer_busy))
                    state.message?.let { Text(it.asString()) }
                    if (state.timers?.isEmpty() == true) Text(stringResource(R.string.tuya_timer_empty))
                    state.timers.orEmpty().forEach { timer ->
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            val draft = timer.draft
                            Text(if (draft == null) stringResource(R.string.tuya_timer_other) else timerSummary(draft, labels))
                            if (draft != null && timer.zone != TUYA_TIMER_ZONE) {
                                Text(
                                    timer.zone?.let { stringResource(R.string.tuya_timer_timezone, it.id) }
                                        ?: stringResource(R.string.tuya_timer_timezone_unknown)
                                )
                            }
                            if (!timer.ownedByApp) Text(stringResource(R.string.tuya_timer_external))
                            if (!timer.enabled) Text(stringResource(R.string.tuya_timer_disabled))
                            TextButton(enabled = canChange, onClick = { deleting = timer }) {
                                Text(stringResource(R.string.tuya_timer_delete))
                            }
                        }
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = canChange, onClick = { adding = true }) {
                    Text(stringResource(R.string.tuya_timer_add))
                }
            },
            dismissButton = {
                Row {
                    TextButton(enabled = !state.busy, onClick = onRefresh) {
                        Text(stringResource(R.string.tuya_timer_refresh))
                    }
                    TextButton(onClick = onDismiss) { Text(stringResource(CoreUiR.string.common_cancel)) }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TuyaTimerForm(
    labels: Map<String, String>,
    now: () -> ZonedDateTime,
    onDismiss: () -> Unit,
    onAdd: (TuyaTimerDraft) -> Unit
) {
    val initial = remember { now().plusMinutes(5) }
    val time = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    var channel by remember { mutableStateOf<TuyaChannel?>(null) }
    var menu by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(emptySet<DayOfWeek>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tuya_timer_add)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box {
                    TextButton(onClick = { menu = true }) {
                        Text(channel?.let { labels[it.code] ?: it.label } ?: stringResource(R.string.tuya_timer_all))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.tuya_timer_all)) }, onClick = {
                            channel = null
                            menu = false
                        })
                        TuyaChannel.ALL.forEach { option ->
                            DropdownMenuItem(text = { Text(labels[option.code] ?: option.label) }, onClick = {
                                channel = option
                                menu = false
                            })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = on, onClick = { on = true }, label = { Text(stringResource(R.string.tuya_timer_on)) })
                    FilterChip(selected = !on, onClick = { on = false }, label = { Text(stringResource(R.string.tuya_timer_off)) })
                }
                TimePicker(state = time)
                Text(stringResource(R.string.tuya_timer_once))
                DayOfWeek.entries.chunked(4).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        group.forEach { day ->
                            FilterChip(
                                selected = day in days,
                                onClick = { days = if (day in days) days - day else days + day },
                                label = { Text(stringResource(dayLabels[day.ordinal])) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val codes = channel?.let { listOf(it.code) } ?: TuyaChannel.ALL.map { it.code }
                val date = if (days.isEmpty()) nextTimerDate(now(), time.hour, time.minute) else null
                onAdd(TuyaTimerDraft(time.hour, time.minute, days, date, TuyaTimerAction(codes, on)))
            }) { Text(stringResource(CoreUiR.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreUiR.string.common_cancel)) }
        }
    )
}

@Composable
private fun actionSummary(action: TuyaTimerAction, labels: Map<String, String>): String {
    val verb = stringResource(if (action.on) R.string.tuya_timer_on else R.string.tuya_timer_off)
    val target = if (action.codes.toSet() == TuyaChannel.CODES) {
        stringResource(R.string.tuya_timer_all)
    } else {
        TuyaChannel.ALL.filter { it.code in action.codes }.joinToString(", ") { labels[it.code] ?: it.label }
    }
    return stringResource(R.string.tuya_timer_action, verb, target)
}

@Composable
private fun timerSummary(draft: TuyaTimerDraft, labels: Map<String, String>): String {
    val date = draft.oneShotDate
    val days = when {
        date != null -> date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        draft.days.size == 7 -> stringResource(R.string.tuya_timer_daily)
        else -> DayOfWeek.entries.filter { it in draft.days }.map { stringResource(dayLabels[it.ordinal]) }.joinToString(", ")
    }
    return stringResource(R.string.tuya_timer_summary, actionSummary(draft.action, labels), draft.timeString(), days)
}
