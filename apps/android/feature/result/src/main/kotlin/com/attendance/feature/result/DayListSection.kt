package com.attendance.feature.result

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.small),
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
        if (state.editing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.small),
            ) {
                OutlinedButton(
                    onClick = { onIntent(ResultIntent.EditCancelled) },
                    enabled = !state.recalculating,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text("取消修改", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PrimaryActionButton(
                    text = "保存并重算",
                    onClick = { onIntent(ResultIntent.SaveRequested) },
                    enabled = state.hasDrafts && !state.recalculating,
                    loading = state.recalculating,
                    loadingText = "重新计算中…",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("save_recalculate"),
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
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
    days: List<DayResult> = state.visibleDays,
    title: String = "每日明细 · ${days.size} 天",
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
        )
        if (days.isEmpty()) {
            Text(
                text = "没有符合筛选条件的日期。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        days.forEach { day ->
            DayRow(
                day = day,
                selected = day.workDate == state.selectedDate,
                expanded = day.workDate == state.selectedDate && state.detailsExpanded,
                edited = day.workDate in state.editedDates ||
                    day.resolutionStatus == ResultUiState.RESOLVED,
                onClick = { onIntent(ResultIntent.DayToggled(day.workDate)) },
            )
            if (day.workDate == state.selectedDate && state.detailsExpanded) {
                DayDetailSection(state = state, day = day, onIntent = onIntent)
            }
        }
    }
}

/** 单日摘要行：状态、上下班与关键分钟数。 */
@Composable
internal fun DayRow(
    day: DayResult,
    selected: Boolean,
    expanded: Boolean,
    edited: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.attendanceColors
    val spacing = MaterialTheme.attendanceSpacing
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("day_row_${day.workDate}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.selectedContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) colors.onSelectedContainer else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.medium, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${day.workDate.substring(5)} 周${day.weekday}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (edited) {
                        Spacer(Modifier.width(spacing.small))
                        Text(
                            text = "已修订",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(spacing.small))
                StatusChip(
                    text = ResultUiState.statusLabel(day),
                    tone = statusTone(day),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${punchText(day.firstCheckIn, day.workDate)} — " +
                        punchText(day.lastCheckOut, day.workDate),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(spacing.small))
                Text(
                    text = "净剩 ${ResultFormatter.compactMinutes(
                        day.netExtraMinutes,
                        ResultFormatter.PENDING_REVIEW,
                    )}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
            Text(
                text = "实际 ${ResultFormatter.compactMinutes(day.actualEffectiveMinutes)} · " +
                    "加班 ${ResultFormatter.compactMinutes(day.extraMinutes)} · " +
                    "调休 ${ResultFormatter.compactMinutes(
                        day.compensatoryLeaveMinutes,
                        ResultFormatter.PENDING_REVIEW,
                    )}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
