package com.attendance.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * 考勤统计工具的 Compose 主题。
 *
 * 主题固定使用产品语义色，不跟随系统动态取色，避免状态颜色在不同设备上失去一致含义。
 *
 * @param darkTheme 是否使用深色方案，默认跟随系统设置。
 * @param content 主题内的界面内容。
 */
@Composable
internal fun AttendanceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) {
        AttendanceDarkColorScheme
    } else {
        AttendanceLightColorScheme
    }
    val attendanceColors = if (darkTheme) {
        AttendanceDarkColors
    } else {
        AttendanceLightColors
    }

    CompositionLocalProvider(
        LocalAttendanceColors provides attendanceColors,
        LocalAttendanceSpacing provides AttendanceSpacing(),
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AttendanceTypography,
            shapes = AttendanceShapes,
            content = content,
        )
    }
}
