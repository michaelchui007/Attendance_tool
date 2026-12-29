package com.attendance.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import com.attendance.core.designsystem.theme.withTabularNumbers

/**
 * 轻边框、无阴影的内容面板。
 *
 * @param modifier 面板外部布局修饰符。
 * @param title 可选的面板标题。
 * @param contentPadding 面板内容与边框的间距。
 * @param content 面板内的纵向内容。
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    contentPadding: PaddingValues = PaddingValues(MaterialTheme.attendanceSpacing.medium),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = {
                title?.let { text ->
                    Text(
                        text = text,
                        modifier = Modifier.padding(bottom = MaterialTheme.attendanceSpacing.medium),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                content()
            },
        )
    }
}

/** 指标卡片的语义强调。 */
enum class MetricAccent {
    PRIMARY,
    NEUTRAL,
    POSITIVE,
    SUCCESS,
    WARNING,
    DANGER,
    ERROR,
    INFO,
}

/**
 * 汇总指标卡片。
 *
 * 数值始终保留正负号并使用等宽数字，重点通过字号和容器表达，不以数值颜色代替含义。
 *
 * @param label 指标名称。
 * @param value 已格式化的指标值。
 * @param modifier 卡片外部布局修饰符。
 * @param supportingText 可选的补充说明。
 * @param accent 指标语义强调。
 */
@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    supportingText: String? = null,
    accent: MetricAccent = MetricAccent.NEUTRAL,
) {
    val attendanceColors = MaterialTheme.attendanceColors
    val containerColor: Color
    val contentColor: Color
    val labelColor: Color
    when (accent) {
        MetricAccent.PRIMARY -> {
            containerColor = MaterialTheme.colorScheme.primaryContainer
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            labelColor = contentColor
        }
        MetricAccent.NEUTRAL -> {
            containerColor = MaterialTheme.colorScheme.surface
            contentColor = MaterialTheme.colorScheme.onSurface
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
        MetricAccent.POSITIVE,
        MetricAccent.SUCCESS -> {
            containerColor = attendanceColors.successContainer
            contentColor = attendanceColors.onSuccessContainer
            labelColor = contentColor
        }
        MetricAccent.WARNING -> {
            containerColor = attendanceColors.warningContainer
            contentColor = attendanceColors.onWarningContainer
            labelColor = contentColor
        }
        MetricAccent.DANGER,
        MetricAccent.ERROR -> {
            containerColor = MaterialTheme.colorScheme.errorContainer
            contentColor = MaterialTheme.colorScheme.onErrorContainer
            labelColor = contentColor
        }
        MetricAccent.INFO -> {
            containerColor = attendanceColors.infoContainer
            contentColor = attendanceColors.onInfoContainer
            labelColor = contentColor
        }
    }
    val valueStyle = when (accent) {
        MetricAccent.PRIMARY -> MaterialTheme.typography.headlineMedium
        else -> MaterialTheme.typography.titleLarge
    }.withTabularNumbers()

    Surface(
        modifier = modifier.defaultMinSize(minHeight = 112.dp),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
        border = if (accent == MetricAccent.NEUTRAL) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        },
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(MaterialTheme.attendanceSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.attendanceSpacing.small),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = labelColor,
            )
            Text(
                text = value,
                style = valueStyle,
            )
            supportingText?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = labelColor,
                )
            }
        }
    }
}
