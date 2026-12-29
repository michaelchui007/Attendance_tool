package com.attendance.feature.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.model.DayResult

/**
 * 单日修订表单。
 *
 * 文本按字段即时写入草稿，校验通过后才由状态持有者提交重算。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayEditorSection(
    state: ResultUiState,
    day: DayResult,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = state.draft ?: DayOverrideDraft.of(day)
    val problem = remember(draft) { draft.validate() }
    val enabled = !state.recalculating
    val spacing = MaterialTheme.attendanceSpacing
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.small),
    ) {
        Text("修订当天考勤", style = MaterialTheme.typography.titleSmall)
        if (!day.covered) {
            Text(
                text = "该日期尚未导入报表，不能应用修订。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            return@Column
        }
        Text("打卡时间", style = MaterialTheme.typography.labelLarge)
        DateTimeDraftField(
            label = "上班日期与时间",
            value = draft.firstCheckInText,
            problem = draft.firstCheckInProblem,
            enabled = enabled,
            onValueChange = { text ->
                onIntent(
                    ResultIntent.DraftUpdated(
                        draft.copy(
                            firstCheckInText = text,
                            timesEdited = true,
                            resetTimes = false,
                        ),
                    ),
                )
            },
            onNormalized = { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(firstCheckInText = text)))
            },
        )
        DateTimeDraftField(
            label = "下班日期与时间",
            value = draft.lastCheckOutText,
            problem = draft.lastCheckOutProblem,
            enabled = enabled,
            onValueChange = { text ->
                onIntent(
                    ResultIntent.DraftUpdated(
                        draft.copy(
                            lastCheckOutText = text,
                            timesEdited = true,
                            resetTimes = false,
                        ),
                    ),
                )
            },
            onNormalized = { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(lastCheckOutText = text)))
            },
        )
        HintText("支持 2026/12/08 9:00、2026-12-08 09:00；留空表示缺卡。04:00 前归前一天。")
        TextButton(
            onClick = {
                onIntent(
                    ResultIntent.DraftUpdated(
                        draft.copy(
                            firstCheckInText = DayOverrideDraft.displayDateTime(day.firstCheckIn),
                            lastCheckOutText = DayOverrideDraft.displayDateTime(day.lastCheckOut),
                            timesEdited = false,
                            resetTimes = true,
                        ),
                    ),
                )
            },
            enabled = enabled,
        ) {
            Text("恢复原始打卡时间")
        }
        if (draft.resetTimes) {
            HintText("已选择恢复源表时间；保存后重新计算。")
        }

        HorizontalDivider()
        Text("人工调整", style = MaterialTheme.typography.labelLarge)
        Text("调休扣减", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.small)) {
            FilterChip(
                selected = !draft.manualCompensatoryLeave,
                onClick = {
                    onIntent(ResultIntent.DraftUpdated(draft.withManualCompensatoryLeave(false)))
                },
                enabled = enabled,
                label = { Text("自动扣减") },
            )
            FilterChip(
                selected = draft.manualCompensatoryLeave,
                onClick = {
                    onIntent(ResultIntent.DraftUpdated(draft.withManualCompensatoryLeave(true)))
                },
                enabled = enabled,
                label = { Text("手动指定扣减") },
            )
        }
        if (draft.manualCompensatoryLeave) {
            DraftField("调休扣减（分钟）", draft.compensatoryLeaveMinutesText, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(compensatoryLeaveMinutesText = text)))
            }
            HintText("填写 0～1440 的整数分钟；保存后替代自动扣减，缺卡和原始申请仍保留用于追溯。")
        }
        Text("最终净剩", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.small)) {
            FilterChip(
                selected = !draft.manualNetExtra,
                onClick = { onIntent(ResultIntent.DraftUpdated(draft.withManualNetExtra(false))) },
                enabled = enabled,
                label = { Text("自动计算净剩") },
            )
            FilterChip(
                selected = draft.manualNetExtra,
                onClick = { onIntent(ResultIntent.DraftUpdated(draft.withManualNetExtra(true))) },
                enabled = enabled,
                label = { Text("人工指定最终净剩") },
            )
        }
        if (draft.manualNetExtra) {
            DraftField("最终净剩（小时）", draft.netExtraHoursText, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(netExtraHoursText = text)))
            }
            HintText("正数增加净剩，负数减少净剩，0 表示将当天净剩调整为 0；保存后不再叠加其他自动扣减。")
        }
        if (draft.manualCompensatoryLeave || draft.manualNetExtra) {
            DraftField("手动调整原因（选填）", draft.reason, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(reason = text)))
            }
        }

        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("单独设置这一天的作息", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = draft.customSchedule,
                onCheckedChange = { checked ->
                    onIntent(
                        ResultIntent.DraftUpdated(
                            draft.withCustomSchedule(checked, state.defaultSchedule),
                        ),
                    )
                },
                enabled = enabled,
            )
        }
        if (draft.customSchedule) {
            DraftField("上班时间（HH:mm）", draft.workdayStart, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(workdayStart = text)))
            }
            DraftField("下班时间（HH:mm）", draft.workdayEnd, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(workdayEnd = text)))
            }
            DraftField("午休开始（HH:mm）", draft.lunchStart, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(lunchStart = text)))
            }
            DraftField("午休结束（HH:mm）", draft.lunchEnd, enabled) { text ->
                onIntent(ResultIntent.DraftUpdated(draft.copy(lunchEnd = text)))
            }
            HintText("午休留空表示无午休。")
        }

        val fieldProblems = listOfNotNull(draft.firstCheckInProblem, draft.lastCheckOutProblem)
        if (problem != null && problem !in fieldProblems) {
            Text(
                text = problem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (!draft.isEffective) {
            HintText("当前没有待保存的修改。")
        }
    }
}

/** 日期时间输入，失焦或完成输入后把合法文本规范为统一格式。 */
@Composable
private fun DateTimeDraftField(
    label: String,
    value: String,
    problem: String?,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onNormalized: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val normalize = {
        val normalized = DayOverrideDraft.normalizeDateTimeText(value)
        if (normalized != null && normalized != value) onNormalized(normalized)
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        isError = problem != null,
        supportingText = problem?.let { message -> { Text(message) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(
            onDone = {
                normalize()
                focusManager.clearFocus()
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focusState ->
                if (!focusState.isFocused) normalize()
            },
    )
}

/** 单行文本输入，标签随字段语义变化。 */
@Composable
private fun DraftField(
    label: String,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 字段下方的口径说明。 */
@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
