package com.attendance.feature.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.theme.attendanceSpacing
import com.attendance.core.model.LeaveTypeSummary

/** 假勤汇总：申请时长与实际扣减分行统计，避免混淆口径。 */
@Composable
internal fun LeaveSummarySection(state: ResultUiState, modifier: Modifier = Modifier) {
    val rows = state.result?.summary?.leaveTypeSummaries.orEmpty()
    val spacing = MaterialTheme.attendanceSpacing
    SectionCard(modifier = modifier.fillMaxWidth(), title = "假勤汇总") {
        Text(
            text = "申请与实际扣减分开统计",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (rows.isEmpty()) {
            Text(
                text = "当前期间没有识别到假勤申请。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.extraSmall)) {
                LeaveSummaryHeader()
                HorizontalDivider()
                rows.forEach { row -> LeaveSummaryRow(row) }
            }
        }
    }
}

@Composable
private fun LeaveSummaryHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
    ) {
        HeaderCell("假种", Modifier.weight(1.2f), TextAlign.Start)
        HeaderCell("申请时长", Modifier.weight(1f), TextAlign.End)
        HeaderCell("调休承担", Modifier.weight(1f), TextAlign.End)
        HeaderCell("普通或独立扣减", Modifier.weight(1.2f), TextAlign.End)
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
    )
}

@Composable
private fun LeaveSummaryRow(row: LeaveTypeSummary) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
    ) {
        Text(
            text = row.leaveType,
            modifier = Modifier.weight(1.2f),
            style = MaterialTheme.typography.bodyMedium,
        )
        ValueCell(
            text = ResultFormatter.compactMinutes(
                row.requestedMinutes,
                ResultFormatter.PENDING_REVIEW,
            ),
            modifier = Modifier.weight(1f),
        )
        ValueCell(
            text = ResultFormatter.compactMinutes(
                row.compensatoryMinutes,
                ResultFormatter.PENDING_REVIEW,
            ),
            modifier = Modifier.weight(1f),
        )
        ValueCell(
            text = ResultFormatter.compactMinutes(row.plainMinutes, ResultFormatter.PENDING_REVIEW),
            modifier = Modifier.weight(1.2f),
        )
    }
}

@Composable
private fun ValueCell(text: String, modifier: Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.End,
    )
}
