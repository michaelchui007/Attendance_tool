package com.attendance.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class ColorContrastTest {
    @Test
    fun lightThemeTextColorsMeetContrast() {
        assertMaterialContrast(AttendanceLightColorScheme)
        assertAttendanceContrast(AttendanceLightColors)
    }

    @Test
    fun darkThemeTextColorsMeetContrast() {
        assertMaterialContrast(AttendanceDarkColorScheme)
        assertAttendanceContrast(AttendanceDarkColors)
    }

    private fun assertMaterialContrast(colorScheme: ColorScheme) {
        assertReadable(colorScheme.onPrimary, colorScheme.primary, "primary")
        assertReadable(colorScheme.onPrimaryContainer, colorScheme.primaryContainer, "primaryContainer")
        assertReadable(colorScheme.onSecondary, colorScheme.secondary, "secondary")
        assertReadable(
            colorScheme.onSecondaryContainer,
            colorScheme.secondaryContainer,
            "secondaryContainer",
        )
        assertReadable(colorScheme.onError, colorScheme.error, "error")
        assertReadable(colorScheme.onErrorContainer, colorScheme.errorContainer, "errorContainer")
        assertReadable(colorScheme.onBackground, colorScheme.background, "background")
        assertReadable(colorScheme.onSurface, colorScheme.surface, "surface")
        assertReadable(colorScheme.onSurfaceVariant, colorScheme.surfaceVariant, "surfaceVariant")
    }

    private fun assertAttendanceContrast(colors: AttendanceColors) {
        assertReadable(colors.onSuccess, colors.success, "success")
        assertReadable(colors.onSuccessContainer, colors.successContainer, "successContainer")
        assertReadable(colors.onWarning, colors.warning, "warning")
        assertReadable(colors.onWarningContainer, colors.warningContainer, "warningContainer")
        assertReadable(colors.onInfo, colors.info, "info")
        assertReadable(colors.onInfoContainer, colors.infoContainer, "infoContainer")
        assertReadable(colors.onNeutralContainer, colors.neutralContainer, "neutralContainer")
        assertReadable(colors.onSelectedContainer, colors.selectedContainer, "selectedContainer")
    }

    private fun assertReadable(foreground: Color, background: Color, name: String) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            actual = ratio >= MINIMUM_TEXT_CONTRAST,
            message = "$name 对比度为 $ratio，低于 $MINIMUM_TEXT_CONTRAST",
        )
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val lighter = max(foreground.luminance(), background.luminance())
        val darker = min(foreground.luminance(), background.luminance())
        return (lighter + 0.05) / (darker + 0.05)
    }

    private companion object {
        const val MINIMUM_TEXT_CONTRAST = 4.5
    }
}
