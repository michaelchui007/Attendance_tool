package com.attendance.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.theme.attendanceColors
import com.attendance.core.designsystem.theme.attendanceSpacing

/** 状态标签可使用的语义色调。 */
enum class StatusTone {
    NEUTRAL,
    SUCCESS,
    WARNING,
    ERROR,
    INFO,
}

/**
 * 带文字的状态标签。
 *
 * 调用方必须传入可理解的状态文字，标签不会仅凭颜色传达状态。
 *
 * @param text 状态文字。
 * @param tone 状态语义色调。
 * @param modifier 标签外部布局修饰符。
 */
@Composable
fun StatusChip(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.attendanceColors
    val containerColor: Color
    val contentColor: Color
    when (tone) {
        StatusTone.NEUTRAL -> {
            containerColor = colors.neutralContainer
            contentColor = colors.onNeutralContainer
        }
        StatusTone.SUCCESS -> {
            containerColor = colors.successContainer
            contentColor = colors.onSuccessContainer
        }
        StatusTone.WARNING -> {
            containerColor = colors.warningContainer
            contentColor = colors.onWarningContainer
        }
        StatusTone.ERROR -> {
            containerColor = MaterialTheme.colorScheme.errorContainer
            contentColor = MaterialTheme.colorScheme.onErrorContainer
        }
        StatusTone.INFO -> {
            containerColor = colors.infoContainer
            contentColor = colors.onInfoContainer
        }
    }

    Surface(
        modifier = modifier.defaultMinSize(minHeight = 24.dp),
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(
            modifier = Modifier.padding(
                horizontal = MaterialTheme.attendanceSpacing.small,
                vertical = MaterialTheme.attendanceSpacing.extraSmall,
            ),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
