package com.attendance.feature.result

import com.attendance.core.engine.HolidayCalendar
import com.attendance.core.engine.Schedules
import com.attendance.core.engine.calculateAttendance
import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import com.attendance.core.engine.resolveWorkDate
import com.attendance.core.model.CalculationSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 界面草稿与引擎的契约测试。
 *
 * 界面校验通过产出的修订必须能被引擎接受，界面拒绝的修订引擎同样拒绝，
 * 避免两端口径漂移。
 */
class OverrideContractTest {

    private val workday: LocalDate = LocalDate.of(2026, 12, 8)

    private fun punch(clock: String, type: PunchType): PunchRecord {
        val stamp = LocalDateTime.parse("${workday}T$clock")
        return PunchRecord("测试员工", "tester", stamp, resolveWorkDate(stamp), type, "")
    }

    private fun source(): AttendanceSource = AttendanceSource(
        inputPath = "source.xlsx",
        employeeName = "测试员工",
        employeeAccount = "tester",
        startDate = workday,
        endDate = workday,
        records = listOf(
            punch("09:00", PunchType.CHECK_IN),
            punch("18:00", PunchType.CHECK_OUT),
        ),
    )

    private fun calculate(overrides: List<DayOverride>) = calculateAttendance(
        source(),
        HolidayCalendar.forPeriod(workday, workday),
        Schedules.normalize(CalculationSettings()),
        overrides,
    )

    @Test
    fun `时间修订被引擎接受并生效`() {
        val day = calculate(emptyList()).toEngineResult().days.single()
        val draft = DayOverrideDraft.of(day).copy(
            firstCheckInText = "2026/12/08 10:00",
            lastCheckOutText = "2026/12/08 18:00",
            timesEdited = true,
        )
        assertNull(draft.validate())
        val result = calculate(listOf(requireNotNull(draft.toOverride()))).days.single()
        assertEquals(LocalDateTime.parse("2026-12-08T10:00"), result.firstCheckIn)
        assertEquals(LocalDateTime.parse("2026-12-08T18:00"), result.lastCheckOut)
        assertTrue(result.isEdited)
    }

    @Test
    fun `次日四点前的时间被引擎接受`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "2026-12-08 09:00",
            lastCheckOutText = "2026-12-09 03:00",
            timesEdited = true,
        )
        assertNull(draft.validate())
        val result = calculate(listOf(requireNotNull(draft.toOverride()))).days.single()
        assertEquals(LocalDateTime.parse("2026-12-09T03:00"), result.lastCheckOut)
    }

    @Test
    fun `人工最终净剩被引擎接受`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            manualNetExtra = true,
            netExtraHoursText = "0",
        )
        assertNull(draft.validate())
        val result = calculate(listOf(requireNotNull(draft.toOverride()))).days.single()
        assertEquals(0, result.netExtraMinutes)
        assertTrue(result.isBalanceEdited)
    }

    @Test
    fun `手动调休扣减被引擎接受`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            manualCompensatoryLeave = true,
            compensatoryLeaveMinutesText = "480",
        )
        assertNull(draft.validate())
        val result = calculate(listOf(requireNotNull(draft.toOverride()))).days.single()
        assertEquals(480, result.compensatoryLeaveMinutes)
        assertEquals(-480, result.netExtraMinutes)
        assertTrue(result.isLeaveEdited)
        assertEquals("手动调整", result.leaveReason)
    }

    @Test
    fun `单日作息修订被引擎接受`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            customSchedule = true,
            workdayStart = "10:00",
            workdayEnd = "19:00",
        )
        assertNull(draft.validate())
        val result = calculate(listOf(requireNotNull(draft.toOverride()))).days.single()
        assertEquals("单日覆盖", result.scheduleSource)
        assertEquals("10:00", result.schedule.workdayStart)
    }

    @Test
    fun `界面拒绝的修订引擎同样拒绝`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "2026-12-08 03:00",
            timesEdited = true,
        )
        assertNotNull(draft.validate())
        val override = requireNotNull(draft.toOverride())
        assertThrows(IllegalArgumentException::class.java) { calculate(listOf(override)) }
    }
}
