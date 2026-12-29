package com.attendance.feature.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.attendance.core.designsystem.MetricAccent
import com.attendance.core.designsystem.MetricCard
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.model.Summary

/** 期间汇总：核心指标卡片加次要指标明细。 */
@Composable
internal fun SummarySection(state: ResultUiState, modifier: Modifier = Modifier) {
    val summary = state.result?.summary ?: return
    val spacing = MaterialTheme.attendanceSpacing
    SectionCard(modifier = modifier.fillMaxWidth(), title = "统计汇总") {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.small),
            ) {
                MetricCard(
                    label = "净剩加班",
                    value = ResultFormatter.compactMinutes(
                        summary.netExtraMinutes,
                        ResultFormatter.PENDING_REVIEW,
                    ),
                    modifier = Modifier.weight(1f),
                    supportingText = "加班 − 调休 − 工时不足 − 其他假勤",
                    accent = MetricAccent.PRIMARY,
                )
                MetricCard(
                    label = "加班时长",
                    value = ResultFormatter.compactMinutes(summary.extraMinutes),
                    modifier = Modifier.weight(1f),
                    supportingText = "工作日超时与休息日工时",
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.small),
            ) {
                MetricCard(
                    label = "实际调休扣减",
                    value = ResultFormatter.compactMinutes(
                        summary.compensatoryLeaveMinutes,
                        ResultFormatter.PENDING_REVIEW,
                    ),
                    modifier = Modifier.weight(1f),
                    supportingText = "按工作时段及剩余工时核算",
                )
                MetricCard(
                    label = "餐补统计",
                    value = ResultFormatter.formatMoney(summary.mealAllowance),
                    modifier = Modifier.weight(1f),
                    supportingText = "${summary.mealDayCount} 次",
                )
            }
            MetricCard(
                label = "待处理日期",
                value = "${state.attentionCount} 天",
                modifier = Modifier.fillMaxWidth(),
                supportingText = if (state.attentionCount > 0) {
                    "查看缺卡与待核对记录"
                } else {
                    "没有需要处理的记录"
                },
                accent = if (state.attentionCount > 0) MetricAccent.WARNING else MetricAccent.SUCCESS,
            )
            SecondaryMetrics(summary)
        }
    }
}

/** 次要指标，未知值保持“未计算”文案。 */
@Composable
private fun SecondaryMetrics(summary: Summary) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.extraSmall)) {
        MetricLine("应计标准", ResultFormatter.compactMinutes(summary.requiredStandardMinutes))
        MetricLine("实际有效", ResultFormatter.compactMinutes(summary.actualEffectiveMinutes))
        MetricLine("工时不足扣减", ResultFormatter.compactMinutes(summary.shortfallMinutes))
        MetricLine("病假实扣", ResultFormatter.compactMinutes(summary.sickLeaveMinutes))
        MetricLine("事假实扣", ResultFormatter.compactMinutes(summary.personalLeaveMinutes))
        MetricLine("年假实扣", ResultFormatter.compactMinutes(summary.annualLeaveMinutes))
    }
}
