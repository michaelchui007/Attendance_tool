package com.attendance.core.designsystem

import androidx.compose.runtime.Composable
import com.attendance.core.designsystem.theme.AttendanceTheme as ThemedAttendance

/** 业务语义色的根包别名。 */
typealias AttendanceColors = com.attendance.core.designsystem.theme.AttendanceColors

/** 间距 token 的根包别名。 */
typealias AttendanceSpacing = com.attendance.core.designsystem.theme.AttendanceSpacing

/**
 * 考勤统计工具的 Compose 主题入口。
 *
 * @param darkTheme 是否使用深色方案，默认跟随系统设置。
 * @param content 主题内的界面内容。
 */
@Composable
fun AttendanceTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    ThemedAttendance(
        darkTheme = darkTheme,
        content = content,
    )
}
