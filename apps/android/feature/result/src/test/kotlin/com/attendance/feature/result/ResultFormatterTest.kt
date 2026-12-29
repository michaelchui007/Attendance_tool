package com.attendance.feature.result

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 展示格式测试：未知值不得显示为 0，负值保留符号。 */
class ResultFormatterTest {

    @Test
    fun `未知分钟数显示未计算`() {
        assertEquals("未计算", ResultFormatter.formatMinutes(null))
        assertEquals("待核对", ResultFormatter.compactMinutes(null, "待核对"))
    }

    @Test
    fun `完整时长保留两位分钟`() {
        assertEquals("0小时00分钟", ResultFormatter.formatMinutes(0))
        assertEquals("8小时00分钟", ResultFormatter.formatMinutes(480))
        assertEquals("1小时30分钟", ResultFormatter.formatMinutes(90))
        assertEquals("-1小时30分钟", ResultFormatter.formatMinutes(-90))
    }

    @Test
    fun `紧凑时长省略零分钟`() {
        assertEquals("0h", ResultFormatter.compactMinutes(0))
        assertEquals("8h", ResultFormatter.compactMinutes(480))
        assertEquals("1h 30m", ResultFormatter.compactMinutes(90))
        assertEquals("-0h 30m", ResultFormatter.compactMinutes(-30))
    }

    @Test
    fun `打卡时间只显示时分`() {
        assertEquals("09:05", ResultFormatter.formatClock("2026-12-08T09:05"))
        assertEquals("缺卡", ResultFormatter.formatClock(null))
        assertEquals("缺卡", ResultFormatter.formatClock(""))
    }

    @Test
    fun `跨日下班标记次日`() {
        assertTrue(ResultFormatter.isNextDay("2026-12-09T01:00", "2026-12-08"))
        assertFalse(ResultFormatter.isNextDay("2026-12-08T18:30", "2026-12-08"))
        assertFalse(ResultFormatter.isNextDay(null, "2026-12-08"))
    }

    @Test
    fun `金额带人民币符号`() {
        assertEquals("¥40", ResultFormatter.formatMoney(40))
    }
}
