package com.attendance.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val DeepBlue = Color(0xFF0B4A7A)
private val DeepBlueDark = Color(0xFF082F49)
private val DeepBlueContainer = Color(0xFFD3E8F6)
private val DeepBlueLight = Color(0xFF8FCBF2)
private val Teal = Color(0xFF0F6B63)
private val TealContainer = Color(0xFFC9EDE6)
private val TealLight = Color(0xFF7FD8CC)
private val Slate = Color(0xFF4A6078)
private val SlateContainer = Color(0xFFD6E3F0)
private val Error = Color(0xFFB3261E)
private val ErrorContainer = Color(0xFFF9DEDC)
private val ErrorLight = Color(0xFFFFB4AB)

/** Material 3 浅色方案，保持考勤工具克制、清晰的工作台视觉。 */
internal val AttendanceLightColorScheme: ColorScheme = lightColorScheme(
    primary = DeepBlue,
    onPrimary = Color.White,
    primaryContainer = DeepBlueContainer,
    onPrimaryContainer = DeepBlueDark,
    inversePrimary = DeepBlueLight,
    secondary = Teal,
    onSecondary = Color.White,
    secondaryContainer = TealContainer,
    onSecondaryContainer = Color(0xFF063B36),
    tertiary = Slate,
    onTertiary = Color.White,
    tertiaryContainer = SlateContainer,
    onTertiaryContainer = Color(0xFF17293A),
    error = Error,
    onError = Color.White,
    errorContainer = ErrorContainer,
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF2F5F8),
    onBackground = Color(0xFF18212A),
    surface = Color.White,
    onSurface = Color(0xFF18212A),
    surfaceVariant = Color(0xFFE3E9EE),
    onSurfaceVariant = Color(0xFF414B54),
    surfaceTint = DeepBlue,
    inverseSurface = Color(0xFF2D363E),
    inverseOnSurface = Color(0xFFEFF3F6),
    outline = Color(0xFF6F7B86),
    outlineVariant = Color(0xFFC2CAD1),
    scrim = Color.Black,
)

/** Material 3 深色方案，保留相同的状态语义并降低大面积亮色。 */
internal val AttendanceDarkColorScheme: ColorScheme = darkColorScheme(
    primary = DeepBlueLight,
    onPrimary = Color(0xFF00344F),
    primaryContainer = DeepBlue,
    onPrimaryContainer = DeepBlueContainer,
    inversePrimary = DeepBlue,
    secondary = TealLight,
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF0B514A),
    onSecondaryContainer = TealContainer,
    tertiary = Color(0xFFB5C9DD),
    onTertiary = Color(0xFF203243),
    tertiaryContainer = Color(0xFF37495B),
    onTertiaryContainer = SlateContainer,
    error = ErrorLight,
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF10161B),
    onBackground = Color(0xFFE1E7EC),
    surface = Color(0xFF171E24),
    onSurface = Color(0xFFE1E7EC),
    surfaceVariant = Color(0xFF3F4850),
    onSurfaceVariant = Color(0xFFC2CAD1),
    surfaceTint = DeepBlueLight,
    inverseSurface = Color(0xFFE1E7EC),
    inverseOnSurface = Color(0xFF2D363E),
    outline = Color(0xFF8C98A3),
    outlineVariant = Color(0xFF3F4850),
    scrim = Color.Black,
)

/**
 * Material 配色之外的业务语义色。
 *
 * 每个状态同时提供实色与容器色，调用方应搭配文字使用，不能只依赖颜色表达含义。
 */
@Immutable
data class AttendanceColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val info: Color,
    val onInfo: Color,
    val infoContainer: Color,
    val onInfoContainer: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
    val selectedContainer: Color,
    val onSelectedContainer: Color,
    val divider: Color,
)

/** 浅色模式下的业务语义色。 */
internal val AttendanceLightColors = AttendanceColors(
    success = Color(0xFF1B6B3A),
    onSuccess = Color.White,
    successContainer = Color(0xFFD7F0DF),
    onSuccessContainer = Color(0xFF0B3D20),
    warning = Color(0xFF8A4B00),
    onWarning = Color.White,
    warningContainer = Color(0xFFFFE6B8),
    onWarningContainer = Color(0xFF3D2200),
    info = Color(0xFF0B5C8F),
    onInfo = Color.White,
    infoContainer = Color(0xFFD4E9F7),
    onInfoContainer = Color(0xFF06344F),
    neutralContainer = Color(0xFFE3E9EE),
    onNeutralContainer = Color(0xFF303A43),
    selectedContainer = DeepBlueContainer,
    onSelectedContainer = DeepBlueDark,
    divider = Color(0xFFD5DCE2),
)

/** 深色模式下的业务语义色。 */
internal val AttendanceDarkColors = AttendanceColors(
    success = Color(0xFF86D9A0),
    onSuccess = Color(0xFF00391A),
    successContainer = Color(0xFF14532B),
    onSuccessContainer = Color(0xFFB9F0C8),
    warning = Color(0xFFFFB95C),
    onWarning = Color(0xFF452B00),
    warningContainer = Color(0xFF653D00),
    onWarningContainer = Color(0xFFFFE6B8),
    info = DeepBlueLight,
    onInfo = Color(0xFF00344F),
    infoContainer = DeepBlue,
    onInfoContainer = Color(0xFFD4E9F7),
    neutralContainer = Color(0xFF26303A),
    onNeutralContainer = Color(0xFFD5DCE2),
    selectedContainer = DeepBlue,
    onSelectedContainer = DeepBlueContainer,
    divider = Color(0xFF3F4850),
)

/** 当前主题的业务语义色。 */
val LocalAttendanceColors = staticCompositionLocalOf { AttendanceLightColors }
