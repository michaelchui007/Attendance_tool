package com.attendance.core.engine

import com.attendance.core.engine.model.DayType
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HolidayCalendarTest {
    private val builtin = BuiltinHolidays.load()
    private val calendar = HolidayCalendar.forPeriod(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), builtin)

    @Test
    fun `法定节假日与调休上班日判定正确`() {
        assertEquals(DayType.STATUTORY_HOLIDAY, calendar.classifyDay(LocalDate.of(2026, 1, 1)))
        assertEquals(DayType.MAKEUP_WORKDAY, calendar.classifyDay(LocalDate.of(2026, 1, 4)))
        assertEquals(DayType.NORMAL_WORKDAY, calendar.classifyDay(LocalDate.of(2026, 12, 25)))
        assertEquals(DayType.ORDINARY_WEEKEND, calendar.classifyDay(LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun `离线日历标记使用内置数据`() {
        assertTrue(calendar.yearSources.any { it.year == 2026 && it.source == "builtin" })
        assertTrue(calendar.warnings.any { it.contains("已使用内置数据") })
    }

    @Test
    fun `内置数据不支持的年份直接报错`() {
        assertFailsWith<HolidayDataUnavailableException> {
            HolidayCalendar.forPeriod(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), builtin)
        }
    }
}
