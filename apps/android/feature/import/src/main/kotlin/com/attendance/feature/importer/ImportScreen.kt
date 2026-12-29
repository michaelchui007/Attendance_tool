package com.attendance.feature.importer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.attendance.core.data.file.ImportedWorkbook
import com.attendance.core.designsystem.EmptyState
import com.attendance.core.designsystem.ErrorBanner
import com.attendance.core.designsystem.LoadingOverlay
import com.attendance.core.designsystem.MetricAccent
import com.attendance.core.designsystem.MetricCard
import com.attendance.core.designsystem.PrimaryActionButton
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.StatusChip
import com.attendance.core.designsystem.StatusTone
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val IMPORT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 考勤文件集页面，只负责展示和发出用户操作，不持有业务状态。
 *
 * Args:
 *     files: 已复制到应用私有目录的报表。
 *     isBusy: 是否正在导入或计算。
 *     errorMessage: 当前错误提示。
 *     onDismissError: 关闭错误提示。
 *     onAddFiles: 请求系统文件选择器。
 *     onRemove: 移除一个文件。
 *     onClear: 清空文件集。
 *     onCalculate: 按当前文件集重新统计。
 *     onOpenSettings: 打开系统配置。
 *     onCheckUpdate: 检查应用更新。
 *     modifier: 页面布局修饰符。
 */
@Composable
fun ImportScreen(
    files: List<ImportedWorkbook>,
    isBusy: Boolean,
    errorMessage: String?,
    onDismissError: (() -> Unit)? = null,
    onAddFiles: () -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onCalculate: () -> Unit,
    onOpenSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LoadingOverlay(visible = isBusy, message = "正在处理考勤报表…")
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (errorMessage != null) {
            item(key = "error") {
                ErrorBanner(message = errorMessage, onDismiss = onDismissError)
            }
        }
        item(key = "summary") {
            SectionCard(title = "考勤文件集") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCard(
                        label = "已添加",
                        value = "${files.size}",
                        supportingText = "份报表",
                        accent = MetricAccent.PRIMARY,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = "文件大小",
                        value = formatSize(files.sumOf { it.sizeBytes }),
                        supportingText = "仅保存在本机",
                        accent = MetricAccent.NEUTRAL,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onAddFiles,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("添加报表")
                    }
                    PrimaryActionButton(
                        text = "重新统计",
                        onClick = onCalculate,
                        enabled = files.isNotEmpty() && !isBusy,
                        loading = false,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onOpenSettings, enabled = !isBusy) {
                        Icon(Icons.Outlined.Settings, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("系统配置")
                    }
                    TextButton(onClick = onCheckUpdate, enabled = !isBusy) {
                        Icon(Icons.Outlined.SystemUpdate, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("检查更新")
                    }
                }
            }
        }
        if (files.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = "还没有考勤报表",
                    message = "可以一次选择多份企业微信导出的 .xlsx，也可以在企业微信中点“用其他应用打开”直接导入。",
                    actionLabel = "添加报表",
                    onAction = onAddFiles,
                )
            }
        } else {
            item(key = "files-title") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("已导入文件", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onClear, enabled = !isBusy) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("全部移除")
                    }
                }
            }
            items(files, key = { it.id }) { file ->
                ImportedWorkbookRow(file = file, enabled = !isBusy, onRemove = { onRemove(file.id) })
            }
        }
        item(key = "footer") {
            Text(
                text = "报表只在本机解析和计算，不会上传到服务器。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }
}

/** 单个报表条目，文件名过长时省略中间内容。 */
@Composable
private fun ImportedWorkbookRow(file: ImportedWorkbook, enabled: Boolean, onRemove: () -> Unit) {
    SectionCard(title = null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(text = formatSize(file.sizeBytes), tone = StatusTone.NEUTRAL)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = Instant.ofEpochMilli(file.importedAt)
                            .atZone(ZoneId.systemDefault())
                            .format(IMPORT_TIME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onRemove, enabled = enabled) {
                Icon(Icons.Outlined.Delete, contentDescription = "移除 ${file.displayName}")
            }
        }
    }
}

/** 把字节数转换为易读文本。 */
private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
