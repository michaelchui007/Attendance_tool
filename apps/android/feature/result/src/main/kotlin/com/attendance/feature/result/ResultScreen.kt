package com.attendance.feature.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.AttendanceTheme
import com.attendance.core.designsystem.EmptyState
import com.attendance.core.designsystem.ErrorBanner
import com.attendance.core.designsystem.theme.attendanceColors
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.model.DayResult
import com.attendance.core.model.Employee
import com.attendance.core.model.EngineResult
import com.attendance.core.model.LeaveTypeSummary
import com.attendance.core.model.Period
import com.attendance.core.model.Summary

/**
 * 结果页入口。
 *
 * 界面只读取状态并转发意图，不直接修改数据；重算由调用方通过 [OverrideSubmitter] 完成。
 */
@Composable
fun ResultScreen(
    state: ResultUiState,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    detailMetric: SummaryMetric? = null,
    onMetricSelected: (SummaryMetric) -> Unit = {},
) {
    val result = state.result
    if (result == null) {
        EmptyResultState(modifier)
        return
    }
    if (detailMetric != null) {
        MetricDetailScreen(
            state = state,
            metric = detailMetric,
            onIntent = onIntent,
            modifier = modifier.testTag("summary_detail_page"),
            scrollable = scrollable,
        )
        return
    }
    val spacing = MaterialTheme.attendanceSpacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = spacing.pageHorizontal, vertical = spacing.pageVertical),
        verticalArrangement = Arrangement.spacedBy(spacing.medium),
    ) {
        ResultHeader(result)
        StateBanners(state, onIntent)
        SummarySection(
            state = state,
            onMetricSelected = { metric ->
                onIntent(ResultIntent.DetailsCollapsed)
                onMetricSelected(metric)
            },
        )
        LeaveSummarySection(state)
        EditToolbar(state, onIntent)
        DayFilterBar(state, onIntent)
        DayListSection(state, onIntent)
    }
}

/** 状态持有者接入点，调用方负责持有 [ResultStateHolder] 的生命周期。 */
@Composable
fun ResultRoute(
    holder: ResultStateHolder,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    detailMetric: SummaryMetric? = null,
    onMetricSelected: (SummaryMetric) -> Unit = {},
) {
    ResultScreen(
        state = holder.state,
        onIntent = holder::onIntent,
        modifier = modifier,
        scrollable = scrollable,
        detailMetric = detailMetric,
        onMetricSelected = onMetricSelected,
    )
}

/** 汇总指标详情页，只展示该指标对应的日期，并保留原有展开与修订能力。 */
@Composable
private fun MetricDetailScreen(
    state: ResultUiState,
    metric: SummaryMetric,
    onIntent: (ResultIntent) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
) {
    val result = state.result ?: return
    val spacing = MaterialTheme.attendanceSpacing
    val days = state.days.filter(metric::matches)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = spacing.pageHorizontal, vertical = spacing.pageVertical),
        verticalArrangement = Arrangement.spacedBy(spacing.medium),
    ) {
        ResultHeader(result)
        StateBanners(state, onIntent)
        Text(
            text = metric.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        EditToolbar(state, onIntent)
        DayListSection(
            state = state,
            onIntent = onIntent,
            days = days,
            title = "${metric.title} · ${days.size} 天",
        )
    }
}

@Composable
private fun ResultHeader(result: EngineResult) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "${result.period.startDate} 至 ${result.period.endDate}",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "${result.employee.name} · ${result.employee.account}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val output = result.outputPath
        Text(
            text = if (output.isNullOrBlank()) {
                "本次结果尚未导出"
            } else {
                "已导出：${output.substringAfterLast('/').substringAfterLast('\\')}"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 重算进度、错误与提示。 */
@Composable
private fun StateBanners(state: ResultUiState, onIntent: (ResultIntent) -> Unit) {
    if (state.recalculating) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("正在重新计算…", style = MaterialTheme.typography.bodyMedium)
        }
    }
    state.error?.let { message ->
        ErrorBanner(
            message = message,
            onDismiss = { onIntent(ResultIntent.ErrorDismissed) },
        )
    }
    state.notice?.let { message ->
        NoticeBanner(message = message, onDismiss = { onIntent(ResultIntent.NoticeDismissed) })
    }
}

/** 普通提示条，设计系统只提供错误样式，提示信息使用业务语义色。 */
@Composable
private fun NoticeBanner(message: String, onDismiss: () -> Unit) {
    val colors = MaterialTheme.attendanceColors
    val spacing = MaterialTheme.attendanceSpacing
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.infoContainer,
        contentColor = colors.onInfoContainer,
    ) {
        Row(
            modifier = Modifier.padding(
                start = spacing.medium,
                end = spacing.extraSmall,
                top = spacing.extraSmall,
                bottom = spacing.extraSmall,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@Composable
private fun EmptyResultState(modifier: Modifier = Modifier) {
    EmptyState(
        title = "还没有统计结果",
        message = "导入考勤报表并开始统计后，这里会显示汇总、每日明细和修订入口。",
        modifier = modifier,
    )
}

/** 预览用样例结果，覆盖待处理、已处理与未导入三种状态。 */
private fun previewResult(): EngineResult = EngineResult(
    employee = Employee("张三", "zhangsan"),
    period = Period("2026-12-01", "2026-12-03"),
    summary = Summary(
        requiredStandardMinutes = 1440,
        actualEffectiveMinutes = 1500,
        extraMinutes = 120,
        compensatoryLeaveMinutes = 60,
        netExtraMinutes = 30,
        shortfallMinutes = 30,
        sickLeaveMinutes = 0,
        personalLeaveMinutes = 60,
        annualLeaveMinutes = 0,
        mealAllowance = 40,
        mealDayCount = 2,
        attentionDayCount = 1,
        leaveTypeSummaries = listOf(
            LeaveTypeSummary("调休假", 120, 60, 60, 0),
            LeaveTypeSummary("事假", 60, 60, 0, 60),
        ),
    ),
    days = listOf(
        previewDay("2026-12-01", "一", "正常", "正常", false, "normal", 480, 510, 30, 0, 30),
        previewDay("2026-12-02", "二", "缺少下班卡", "缺少下班卡", true, "pending", 480, null, null, null, null),
        previewDay("2026-12-03", "三", "未导入", "未导入", false, "notImported", 480, null, null, null, null, covered = false),
    ),
    outputPath = null,
)

private fun previewDay(
    workDate: String,
    weekday: String,
    status: String,
    dayType: String,
    needsAttention: Boolean,
    resolutionStatus: String,
    requiredStandardMinutes: Int,
    actualEffectiveMinutes: Int?,
    extraMinutes: Int?,
    compensatoryLeaveMinutes: Int?,
    netExtraMinutes: Int?,
    covered: Boolean = true,
): DayResult = DayResult(
    workDate = workDate,
    weekday = weekday,
    dayType = dayType,
    status = status,
    requiredStandardMinutes = requiredStandardMinutes,
    actualEffectiveMinutes = actualEffectiveMinutes,
    extraMinutes = extraMinutes,
    compensatoryLeaveMinutes = compensatoryLeaveMinutes,
    netExtraMinutes = netExtraMinutes,
    shortfallMinutes = 0,
    sickLeaveMinutes = 0,
    personalLeaveMinutes = 0,
    annualLeaveMinutes = 0,
    annualNonOffsetMinutes = 0,
    annualCoveredMinutes = 0,
    mealAllowance = 0,
    leaveRequestedMinutes = 0,
    firstCheckIn = if (covered) "${workDate}T09:00" else null,
    lastCheckOut = if (covered && !needsAttention) "${workDate}T18:30" else null,
    messages = emptyList(),
    needsAttention = needsAttention,
    covered = covered,
    resolutionStatus = resolutionStatus,
)

@Preview(showBackground = true)
@Composable
private fun ResultScreenPreview() {
    AttendanceTheme {
        ResultScreen(
            state = ResultUiState(result = previewResult()),
            onIntent = {},
        )
    }
}
