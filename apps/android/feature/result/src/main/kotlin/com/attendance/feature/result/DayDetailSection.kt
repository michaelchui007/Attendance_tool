package com.attendance.feature.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.StatusChip
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.model.DayResult

/** 所选日期详情：原始状态、计算过程与修订入口。 */
@Composable
internal fun DayDetailSection(
    state: ResultUiState,
    day: DayResult,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = MaterialTheme.attendanceSpacing
    SectionCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("day_detail_${day.workDate}"),
        title = "${day.workDate} 周${day.weekday} · ${day.dayType}",
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(spacing.extraSmall),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { onIntent(ResultIntent.DayToggled(day.workDate)) }) {
                    Text("收起详情")
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.small),
            ) {
                StatusChip(text = ResultUiState.statusLabel(day), tone = statusTone(day))
                Text(
                    text = "原始状态：${day.status}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            MetricLine("上班", punchText(day.firstCheckIn, day.workDate))
            MetricLine("下班", punchText(day.lastCheckOut, day.workDate))
            HorizontalDivider()
            MetricLine("当日标准", ResultFormatter.formatMinutes(day.requiredStandardMinutes))
            MetricLine("实际有效工时", ResultFormatter.formatMinutes(day.actualEffectiveMinutes))
            MetricLine("加班", ResultFormatter.formatMinutes(day.extraMinutes))
            MetricLine(
                label = "当日调休申请",
                value = day.leaveRequestedMinutes?.let { ResultFormatter.formatMinutes(it) }
                    ?: ResultFormatter.PENDING_REVIEW,
            )
            MetricLine(
                label = "实际调休扣减",
                value = day.compensatoryLeaveMinutes?.let { ResultFormatter.formatMinutes(it) }
                    ?: ResultFormatter.PENDING_REVIEW,
            )
            MetricLine("工时不足扣减", ResultFormatter.formatMinutes(day.shortfallMinutes))
            MetricLine("病假实扣", ResultFormatter.formatMinutes(day.sickLeaveMinutes))
            MetricLine("事假实扣", ResultFormatter.formatMinutes(day.personalLeaveMinutes))
            MetricLine("年假独立扣减", ResultFormatter.formatMinutes(day.annualLeaveMinutes))
            if (day.annualNonOffsetMinutes != 0) {
                MetricLine("年假日出勤不计抵", ResultFormatter.formatMinutes(day.annualNonOffsetMinutes))
            }
            if (day.annualCoveredMinutes != 0) {
                MetricLine("全天年假覆盖标准", ResultFormatter.formatMinutes(day.annualCoveredMinutes))
            }
            MetricLine(
                label = "餐补",
                value = if (day.mealAllowance > 0) {
                    ResultFormatter.formatMoney(day.mealAllowance)
                } else {
                    "不计"
                },
            )
            MetricLine(
                label = "净剩加班",
                value = day.netExtraMinutes?.let { ResultFormatter.formatMinutes(it) }
                    ?: ResultFormatter.PENDING_REVIEW,
            )
            if (day.messages.isNotEmpty()) {
                HorizontalDivider()
                Text("计算说明", style = MaterialTheme.typography.labelLarge)
                day.messages.forEach { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.editing) {
                HorizontalDivider()
                DayEditorSection(state = state, day = day, onIntent = onIntent)
            }
        }
    }
}
