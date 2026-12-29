package com.attendance.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class CalculationSettingsTest {
    @Test
    fun `默认配置与引擎默认作息一致`() {
        val settings = CalculationSettings()
        assertEquals(480, settings.standardMinutes)
        assertEquals("09:00", settings.workdayStart)
        assertEquals("18:30", settings.workdayEnd)
        assertEquals("12:00", settings.lunchStart)
        assertEquals("13:30", settings.lunchEnd)
        assertEquals(emptyList(), settings.dateRules)
    }
}
