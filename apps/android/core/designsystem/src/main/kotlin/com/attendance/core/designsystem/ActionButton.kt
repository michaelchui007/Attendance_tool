package com.attendance.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.theme.attendanceSpacing

/**
 * 页面主操作按钮。
 *
 * 加载期间按钮自动禁用并显示进度，避免重复提交；加载文字由调用方提供，便于本地化。
 *
 * @param text 空闲状态的按钮文字。
 * @param onClick 点击回调。
 * @param modifier 按钮外部布局修饰符。
 * @param enabled 业务状态是否允许点击。
 * @param loading 是否正在执行操作。
 * @param loadingText 加载状态的按钮文字。
 * @param leadingContent 可选的前置图标。
 */
@Composable
fun PrimaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    loadingText: String = text,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled && !loading,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = LocalContentColor.current,
                    strokeWidth = 2.dp,
                )
            } else {
                leadingContent?.invoke()
            }
            Text(
                text = if (loading) loadingText else text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
