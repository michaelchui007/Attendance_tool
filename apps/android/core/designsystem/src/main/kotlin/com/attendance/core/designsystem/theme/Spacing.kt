package com.attendance.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 以 4dp 为基础、8dp 为主要节奏的间距 token。 */
@Immutable
data class AttendanceSpacing(
    val extraSmall: Dp = 4.dp,
    val small: Dp = 8.dp,
    val medium: Dp = 16.dp,
    val large: Dp = 24.dp,
    val extraLarge: Dp = 32.dp,
    val pageHorizontal: Dp = 16.dp,
    val pageVertical: Dp = 16.dp,
)

/** 当前主题的间距 token。 */
val LocalAttendanceSpacing = staticCompositionLocalOf { AttendanceSpacing() }

/** 从 Material 主题读取考勤间距，避免业务模块各自定义魔法数字。 */
val MaterialTheme.attendanceSpacing: AttendanceSpacing
    @Composable
    @ReadOnlyComposable
    get() = LocalAttendanceSpacing.current

/** 从 Material 主题读取考勤业务语义色。 */
val MaterialTheme.attendanceColors: AttendanceColors
    @Composable
    @ReadOnlyComposable
    get() = LocalAttendanceColors.current
