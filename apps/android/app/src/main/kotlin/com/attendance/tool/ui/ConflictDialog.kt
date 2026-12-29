package com.attendance.tool.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/**
 * 来源冲突选择弹窗。
 *
 * Args:
 *     conflicts: 尚未解决的冲突。
 *     onSelect: 选择某个日期采用的来源。
 *     onDismiss: 暂不处理并关闭。
 */
@Composable
fun ConflictDialog(
    conflicts: List<ConflictUi>,
    onSelect: (String, LocalDate, String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (conflicts.isEmpty()) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择报表来源") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "同一天存在不同版本，选择后只采用该来源的整天记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                conflicts.forEach { conflict ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${conflict.employeeName} · ${conflict.workDate}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = conflict.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        conflict.sources.forEach { source ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = source.sourceId == conflict.selectedSourceId,
                                    onClick = { onSelect(conflict.employeeKey, conflict.workDate, source.sourceId) },
                                )
                                Text(source.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("稍后处理") } },
    )
}
