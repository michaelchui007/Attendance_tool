package com.attendance.core.designsystem

import java.time.LocalDateTime
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class FormattersTest {
    @Test
    fun `工时保留正负号并省略零分钟`() {
        assertEquals("10h 24m", formatDuration(624))
        assertEquals("-5h 25m", formatDuration(-325))
        assertEquals("0h", formatDuration(0))
        assertEquals("未计算", formatDuration(null))
    }

    @Test
    fun `金额和时钟使用稳定格式`() {
        assertEquals("¥50", formatMoney(50))
        assertEquals("-¥25", formatMoney(-25))
        assertEquals("09:05", formatClock(LocalDateTime.of(2026, 12, 1, 9, 5)))
        assertEquals("--", formatClock(null))
    }
}
