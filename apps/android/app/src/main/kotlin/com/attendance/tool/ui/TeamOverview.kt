package com.attendance.tool.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.MetricAccent
import com.attendance.core.designsystem.MetricCard
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.StatusChip
import com.attendance.core.designsystem.StatusTone
import com.attendance.core.designsystem.formatDuration
import com.attendance.core.designsystem.formatMoney
import com.attendance.core.model.EngineResult

/**
 * 团队汇总和员工对比。
 *
 * 员工行整行可点击，点击后切换下方单员工明细。
 *
 * Args:
 *     results: 每位员工的统计结果。
 *     selectedEmployeeKey: 当前选中员工键。
 *     onEmployeeSelected: 切换员工回调。
 *     modifier: 组件布局修饰符。
 */
@Composable
fun TeamOverview(
    results: List<EngineResult>,
    selectedEmployeeKey: String?,
    onEmployeeSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(title = "团队统计", modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCard(
                label = "员工",
                value = "${results.size}",
                supportingText = "位",
                accent = MetricAccent.PRIMARY,
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                label = "团队净剩",
                value = formatDuration(results.sumOf { it.summary.netExtraMinutes ?: 0 }),
                supportingText = "可确定日期",
                accent = MetricAccent.POSITIVE,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricCard(
                label = "实际工时",
                value = formatDuration(results.sumOf { it.summary.actualEffectiveMinutes }),
                accent = MetricAccent.NEUTRAL,
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                label = "餐补",
                value = formatMoney(results.sumOf { it.summary.mealAllowance }),
                supportingText = "${results.sumOf { it.summary.mealDayCount }} 次",
                accent = MetricAccent.NEUTRAL,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("员工对比", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        results.forEach { result ->
            val key = result.employee.account.ifBlank { result.employee.name }
            EmployeeRow(
                result = result,
                selected = key == selectedEmployeeKey,
                onClick = { onEmployeeSelected(key) },
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** 单个员工对比行，整行点击切换员工。 */
@Composable
private fun EmployeeRow(result: EngineResult, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.employee.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = result.employee.account,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text("净剩 ${formatDuration(result.summary.netExtraMinutes)}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "加班 ${formatDuration(result.summary.extraMinutes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            StatusChip(
                text = if (result.summary.attentionDayCount > 0) "待处理 ${result.summary.attentionDayCount}" else "正常",
                tone = if (result.summary.attentionDayCount > 0) StatusTone.WARNING else StatusTone.SUCCESS,
            )
        }
    }
}
