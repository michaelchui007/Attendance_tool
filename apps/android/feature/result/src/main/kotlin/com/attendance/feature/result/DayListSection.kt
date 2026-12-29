package com.attendance.feature.result

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.PrimaryActionButton
import com.attendance.core.designsystem.StatusChip
import com.attendance.core.designsystem.StatusTone
import com.attendance.core.designsystem.theme.attendanceColors
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.model.DayResult

/** 编辑工具条：进入编辑、放弃草稿或保存并重算。 */
@Composable
internal fun EditToolbar(
    state: ResultUiState,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = MaterialTheme.attendanceSpacing
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (state.hasDrafts) {
                "${state.dirtyCount} 天待保存"
            } else {
                "选择日期后可在明细中修订"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.small)) {
            if (state.editing) {
                TextButton(
                    onClick = { onIntent(ResultIntent.EditCancelled) },
                    enabled = !state.recalculating,
                ) {
                    Text("取消修改")
                }
                PrimaryActionButton(
                    text = "保存并重算",
                    onClick = { onIntent(ResultIntent.SaveRequested) },
                    enabled = state.hasDrafts && !state.recalculating,
                    loading = state.recalculating,
                    loadingText = "重新计算中…",
                )
            } else {
                OutlinedButton(
                    onClick = { onIntent(ResultIntent.EditStarted) },
                    enabled = !state.recalculating,
                ) {
                    Text("编辑考勤")
                }
            }
        }
    }
}

/** 每日明细筛选条，待处理数量直接显示在筛选项上。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayFilterBar(
    state: ResultUiState,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
    ) {
        DayFilter.entries.forEach { filter ->
            val label = if (filter == DayFilter.ATTENTION && state.attentionCount > 0) {
                "${filter.label} ${state.attentionCount}"
            } else {
                filter.label
            }
            FilterChip(
                selected = state.filter == filter,
                onClick = { onIntent(ResultIntent.FilterSelected(filter)) },
                label = { Text(label) },
            )
        }
    }
}

/** 每日明细列表，选中日期下方直接展开详情与修订表单。 */
@Composable
internal fun DayListSection(
    state: ResultUiState,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
    ) {
        Text(
            text = "每日明细 · ${state.visibleDays.size} 天",
            style = MaterialTheme.typography.titleMedium,
        )
        if (state.visibleDays.isEmpty()) {
            Text(
                text = "没有符合筛选条件的日期。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.visibleDays.forEach { day ->
            DayRow(
                day = day,
                selected = day.workDate == state.selectedDate,
                edited = day.workDate in state.editedDates ||
                    day.resolutionStatus == ResultUiState.RESOLVED,
                onClick = { onIntent(ResultIntent.DaySelected(day.workDate)) },
            )
            if (day.workDate == state.selectedDate) {
                DayDetailSection(state = state, day = day, onIntent = onIntent)
            }
        }
    }
}

/** 单日摘要行：状态、上下班与关键分钟数。 */
@Composable
private fun DayRow(
    day: DayResult,
    selected: Boolean,
    edited: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.attendanceColors
    val spacing = MaterialTheme.attendanceSpacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.selectedContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) colors.onSelectedContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(spacing.medium),
            verticalArrangement = Arrangement.spacedBy(spacing.extraSmall),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${day.workDate.substring(5)} 周${day.weekday}",
                    style = MaterialTheme.typography.titleSmall,
                )
                StatusChip(
                    text = ResultUiState.statusLabel(day),
                    tone = statusTone(day),
                )
            }
            Text(
                text = "${punchText(day.firstCheckIn, day.workDate)} — " +
                    punchText(day.lastCheckOut, day.workDate),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "实际 ${ResultFormatter.compactMinutes(day.actualEffectiveMinutes)} · " +
                    "加班 ${ResultFormatter.compactMinutes(day.extraMinutes)} · " +
                    "调休 ${ResultFormatter.compactMinutes(day.compensatoryLeaveMinutes, ResultFormatter.PENDING_REVIEW)} · " +
                    "净剩 ${ResultFormatter.compactMinutes(day.netExtraMinutes, ResultFormatter.PENDING_REVIEW)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (edited) {
                Text(
                    text = "已修订",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 状态标签的语义色调，与状态文案配套使用，不只依赖颜色表达含义。 */
internal fun statusTone(day: DayResult): StatusTone = when {
    !day.covered -> StatusTone.NEUTRAL
    day.resolutionStatus == ResultUiState.RESOLVED -> StatusTone.INFO
    day.needsAttention -> StatusTone.WARNING
    day.requiredStandardMinutes == 0 -> StatusTone.NEUTRAL
    else -> StatusTone.SUCCESS
}

/** 打卡时间文案，跨日下班额外标注次日。 */
internal fun punchText(stamp: String?, workDate: String): String {
    if (stamp.isNullOrBlank()) return "缺卡"
    val clock = ResultFormatter.formatClock(stamp)
    return if (ResultFormatter.isNextDay(stamp, workDate)) "$clock（次日）" else clock
}
