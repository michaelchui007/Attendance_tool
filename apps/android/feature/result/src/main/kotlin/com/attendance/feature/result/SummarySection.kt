package com.attendance.feature.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.MetricAccent
import com.attendance.core.designsystem.MetricCard
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.designsystem.theme.withTabularNumbers
import com.attendance.core.model.Summary

private val SummaryCardHeight = 140.dp

/** 期间汇总：核心指标卡片加次要指标明细。 */
@Composable
internal fun SummarySection(
    state: ResultUiState,
    onMetricSelected: (SummaryMetric) -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = state.result?.summary ?: return
    val spacing = MaterialTheme.attendanceSpacing
    SectionCard(modifier = modifier.fillMaxWidth(), title = "统计汇总") {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
            SummaryMetricRow(
                first = {
                    SummaryMetricCard(
                        metric = SummaryMetric.NET_EXTRA,
                        value = ResultFormatter.compactMinutes(
                            summary.netExtraMinutes,
                            ResultFormatter.PENDING_REVIEW,
                        ),
                        supportingText = "总工时口径",
                        accent = MetricAccent.PRIMARY,
                        onClick = { onMetricSelected(SummaryMetric.NET_EXTRA) },
                    )
                },
                second = {
                    SummaryMetricCard(
                        metric = SummaryMetric.OVERTIME,
                        value = ResultFormatter.compactMinutes(summary.extraMinutes),
                        supportingText = "超时与休息日工时",
                        onClick = { onMetricSelected(SummaryMetric.OVERTIME) },
                    )
                },
            )
            SummaryMetricRow(
                first = {
                    SummaryMetricCard(
                        metric = SummaryMetric.COMPENSATORY_LEAVE,
                        value = ResultFormatter.compactMinutes(
                            summary.compensatoryLeaveMinutes,
                            ResultFormatter.PENDING_REVIEW,
                        ),
                        supportingText = "按工作时段核算",
                        onClick = { onMetricSelected(SummaryMetric.COMPENSATORY_LEAVE) },
                    )
                },
                second = {
                    SummaryMetricCard(
                        metric = SummaryMetric.MEAL,
                        value = ResultFormatter.formatMoney(summary.mealAllowance),
                        supportingText = "${summary.mealDayCount} 次",
                        onClick = { onMetricSelected(SummaryMetric.MEAL) },
                    )
                },
            )
            SummaryMetricRow(
                first = {
                    SummaryMetricCard(
                        metric = SummaryMetric.ATTENTION,
                        value = "${state.attentionCount} 天",
                        supportingText = if (state.attentionCount > 0) "缺卡与待核对" else "无需处理",
                        accent = if (state.attentionCount > 0) {
                            MetricAccent.WARNING
                        } else {
                            MetricAccent.SUCCESS
                        },
                        onClick = { onMetricSelected(SummaryMetric.ATTENTION) },
                    )
                },
                second = {
                    SummaryMetricCard(
                        metric = SummaryMetric.ACTUAL_EFFECTIVE,
                        value = ResultFormatter.compactMinutes(summary.actualEffectiveMinutes),
                        supportingText = "已导入日期",
                        onClick = { onMetricSelected(SummaryMetric.ACTUAL_EFFECTIVE) },
                    )
                },
            )
            SecondaryMetrics(summary)
        }
    }
}

/** 固定两列布局，保证同一行卡片等宽等高。 */
@Composable
private fun SummaryMetricRow(
    first: @Composable RowScope.() -> Unit,
    second: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
    ) {
        first()
        second()
    }
}

/** 可点击的汇总指标卡片，尺寸和数值字号保持一致。 */
@Composable
private fun RowScope.SummaryMetricCard(
    metric: SummaryMetric,
    value: String,
    supportingText: String,
    onClick: () -> Unit,
    accent: MetricAccent = MetricAccent.NEUTRAL,
) {
    MetricCard(
        label = metric.title,
        value = value,
        modifier = Modifier
            .weight(1f)
            .height(SummaryCardHeight)
            .testTag("summary_metric_${metric.name.lowercase()}"),
        supportingText = supportingText,
        accent = accent,
        valueStyle = MaterialTheme.typography.titleLarge.withTabularNumbers(),
        onClick = onClick,
        actionLabel = "明细",
    )
}

/** 次要指标，未知值保持“未计算”文案。 */
@Composable
private fun SecondaryMetrics(summary: Summary) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.extraSmall)) {
        MetricLine("应计标准", ResultFormatter.compactMinutes(summary.requiredStandardMinutes))
        MetricLine("工时不足扣减", ResultFormatter.compactMinutes(summary.shortfallMinutes))
        MetricLine("病假实扣", ResultFormatter.compactMinutes(summary.sickLeaveMinutes))
        MetricLine("事假实扣", ResultFormatter.compactMinutes(summary.personalLeaveMinutes))
        MetricLine("年假实扣", ResultFormatter.compactMinutes(summary.annualLeaveMinutes))
    }
}
