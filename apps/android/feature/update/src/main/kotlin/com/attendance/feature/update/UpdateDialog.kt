package com.attendance.feature.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.PrimaryActionButton

/** 更新检查结果展示模型。 */
data class UpdateReleaseUi(
    val versionName: String,
    val notes: String,
    val mandatory: Boolean,
    val sizeBytes: Long?,
)

/** 更新弹窗状态，下载进度使用 0～1 的小数。 */
data class UpdateUiState(
    val currentVersionName: String,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val release: UpdateReleaseUi? = null,
    val upToDate: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * 应用更新弹窗，支持检查、下载安装、打开下载页和手动选择 APK。
 *
 * Args:
 *     state: 当前更新状态。
 *     onCheck: 重新检查更新。
 *     onDownloadAndInstall: 下载并拉起系统安装器。
 *     onOpenReleasePage: 打开浏览器下载页。
 *     onManualInstall: 从文件选择器安装 APK。
 *     onDismiss: 关闭弹窗。
 */
@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onCheck: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onOpenReleasePage: () -> Unit,
    onManualInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isDownloading && !(state.release?.mandatory == true)) onDismiss() },
        title = { Text("软件更新") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "当前版本 ${state.currentVersionName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    state.isChecking -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.height(24.dp))
                            Spacer(Modifier.padding(horizontal = 6.dp))
                            Text("正在检查更新…")
                        }
                    }
                    state.isDownloading -> {
                        Text("正在下载并校验安装包…")
                        val progress = state.downloadProgress
                        if (progress == null) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    state.errorMessage != null -> {
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text(state.errorMessage, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    state.release != null -> {
                        val release = state.release
                        Text(
                            text = "发现新版本 ${release.versionName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        release.sizeBytes?.let { Text(formatSize(it), style = MaterialTheme.typography.bodySmall) }
                        if (release.notes.isNotBlank()) {
                            Text(release.notes, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (release.mandatory) {
                            Text("此版本需要更新后继续使用。", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    state.upToDate -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("当前已是最新版本")
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.isChecking || state.isDownloading -> Unit
                state.release != null -> PrimaryActionButton(
                    text = "下载并更新",
                    onClick = onDownloadAndInstall,
                    enabled = true,
                    loading = false,
                )
                else -> TextButton(onClick = onCheck) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 3.dp))
                    Text("重新检查")
                }
            }
        },
        dismissButton = {
            if (!state.isDownloading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onManualInstall) { Text("手动安装") }
                    TextButton(onClick = onOpenReleasePage) { Text("下载页") }
                    if (state.release?.mandatory != true) {
                        TextButton(onClick = onDismiss) { Text("关闭") }
                    }
                }
            }
        },
    )
}

/** 把字节数转换为易读文本。 */
private fun formatSize(bytes: Long): String = when {
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
