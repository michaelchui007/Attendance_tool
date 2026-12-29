package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CalculationStatus
import com.attendance.core.engine.model.CompensatoryLeaveRecord
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.GeneralLeaveRecord
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import com.attendance.core.model.CalculationSettings
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private fun punch(day: LocalDate, clock: String, type: PunchType): PunchRecord {
    val stamp = LocalDateTime.parse("${day}T$clock")
    return PunchRecord("测试员工", "tester", stamp, resolveWorkDate(stamp), type, "")
}

private fun source(
    start: LocalDate, end: LocalDate, records: List<PunchRecord>,
    compensatory: List<CompensatoryLeaveRecord> = emptyList(),
    general: List<GeneralLeaveRecord> = emptyList(),
) = AttendanceSource("source.xlsx", "测试员工", "tester", start, end, records,
    compensatoryLeaveRecords = compensatory, leaveRecords = general)

private fun settings(standard: Int = 480, lunchStart: String? = null, lunchEnd: String? = null) =
    CalculationSettings(standardMinutes = standard, workdayStart = "09:00", workdayEnd = "18:30",
        lunchStart = lunchStart, lunchEnd = lunchEnd)

private fun calculate(
    source: AttendanceSource,
    settings: CalculationSettings = settings(),
    overrides: List<DayOverride> = emptyList(),
): AttendanceReport = calculateAttendance(
    source, HolidayCalendar.forPeriod(source.startDate, source.endDate), Schedules.normalize(settings), overrides)

class CalculatorTest {
    private val workday = LocalDate.of(2026, 11, 3)

    @Test
    fun `打卡四小时加调休五小时为负四小时`() {
        val report = calculate(source(workday, workday,
            listOf(punch(workday, "08:00", PunchType.CHECK_IN), punch(workday, "12:00", PunchType.CHECK_OUT)),
            compensatory = listOf(CompensatoryLeaveRecord(workday, 300, "调休申请", "测试"))))
        val day = report.days.single()
        assertEquals(240, day.actualEffectiveMinutes)
        assertEquals(240, day.compensatoryLeaveMinutes)
        assertEquals(0, day.shortfallMinutes)
        assertEquals(-240, day.netExtraMinutes)
    }

    @Test
    fun `打卡一小时加调休五小时为负七小时`() {
        val report = calculate(source(workday, workday,
            listOf(punch(workday, "09:00", PunchType.CHECK_IN), punch(workday, "10:00", PunchType.CHECK_OUT)),
            compensatory = listOf(CompensatoryLeaveRecord(workday, 300, "调休申请", "测试"))))
        val day = report.days.single()
        assertEquals(300, day.compensatoryLeaveMinutes)
        assertEquals(120, day.shortfallMinutes)
        assertEquals(-420, day.netExtraMinutes)
    }

    @Test
    fun `迟到加调休按完整缺口扣减`() {
        val day = LocalDate.of(2026, 12, 25)
        val report = calculate(
            source(day, day, listOf(punch(day, "09:47", PunchType.CHECK_IN), punch(day, "12:00", PunchType.CHECK_OUT)),
                compensatory = listOf(CompensatoryLeaveRecord(day, 300, "调休申请", "测试"))),
            settings(lunchStart = "12:00", lunchEnd = "13:00"))
        val result = report.days.single()
        assertEquals(133, result.actualEffectiveMinutes)
        assertEquals(300, result.compensatoryLeaveMinutes)
        assertEquals(47, result.shortfallMinutes)
        assertEquals(-347, result.netExtraMinutes)
    }

    @Test
    fun `半天年假独立扣减不进入调休`() {
        val day = LocalDate.of(2026, 12, 11)
        val report = calculate(
            source(day, day, listOf(punch(day, "08:12", PunchType.CHECK_IN), punch(day, "12:00", PunchType.CHECK_OUT)),
                general = listOf(GeneralLeaveRecord(day, "年假", 0.5, "天", "年假0.5天（下午）", "打卡详情", daySegment = "下午"))),
            settings(lunchStart = "12:00", lunchEnd = "13:00"))
        val result = report.days.single()
        assertEquals(228, result.actualEffectiveMinutes)
        assertEquals(240, result.annualLeaveMinutes)
        assertEquals(252, result.shortfallMinutes)
        assertEquals(228, result.annualNonOffsetMinutes)
        assertEquals(0, result.compensatoryLeaveMinutes)
        assertEquals(-720, result.netExtraMinutes)
    }

    @Test
    fun `跨天病假按缺口实扣`() {
        val first = LocalDate.of(2026, 12, 8)
        val second = LocalDate.of(2026, 12, 9)
        val report = calculate(
            source(first, second,
                listOf(punch(second, "14:25", PunchType.CHECK_IN), punch(second, "19:37", PunchType.CHECK_OUT)),
                general = listOf(GeneralLeaveRecord(first, "病假", 16.0, "小时", "病假16小时", "打卡详情",
                    startAt = LocalDateTime.of(2026, 12, 8, 9, 0), endAt = LocalDateTime.of(2026, 12, 9, 18, 0)))),
            settings(lunchStart = "12:00", lunchEnd = "13:00"))
        assertEquals(listOf(480 to -480, 168 to -168), report.days.map { it.sickLeaveMinutes to it.netExtraMinutes })
        assertTrue(report.days.none { it.needsAttention })
    }

    @Test
    fun `病假先占月度余额事假使用剩余`() {
        val overtime = LocalDate.of(2026, 11, 2)
        val sickDay = LocalDate.of(2026, 11, 3)
        val personalDay = LocalDate.of(2026, 11, 4)
        val report = calculate(source(overtime, personalDay,
            listOf(punch(overtime, "09:00", PunchType.CHECK_IN), punch(overtime, "18:00", PunchType.CHECK_OUT)),
            general = listOf(
                GeneralLeaveRecord(sickDay, "病假", 8.0, "小时", "病假8小时", "打卡详情",
                    startAt = LocalDateTime.of(2026, 11, 3, 9, 0), endAt = LocalDateTime.of(2026, 11, 3, 18, 0)),
                GeneralLeaveRecord(personalDay, "事假", 8.0, "小时", "事假8小时", "打卡详情",
                    startAt = LocalDateTime.of(2026, 11, 4, 9, 0), endAt = LocalDateTime.of(2026, 11, 4, 18, 0)))))
        val days = report.days.associateBy { it.workDate }
        assertEquals(60, days[sickDay]!!.sickCompensatoryMinutes)
        assertEquals(420, days[sickDay]!!.sickRegularMinutes)
        assertEquals(0, days[personalDay]!!.personalCompensatoryMinutes)
        assertEquals(480, days[personalDay]!!.personalRegularMinutes)
    }

    @Test
    fun `餐补严格超过阈值`() {
        val first = LocalDate.of(2026, 11, 2)
        val second = LocalDate.of(2026, 11, 3)
        val saturday = LocalDate.of(2026, 11, 7)
        val report = calculate(source(first, saturday, listOf(
            punch(first, "08:00", PunchType.CHECK_IN), punch(first, "18:00", PunchType.CHECK_OUT),
            punch(second, "08:00", PunchType.CHECK_IN), punch(second, "18:01", PunchType.CHECK_OUT),
            punch(saturday, "08:00", PunchType.CHECK_IN), punch(saturday, "18:01", PunchType.CHECK_OUT))))
        val days = report.days.associateBy { it.workDate }
        assertEquals(0, days[first]!!.mealAllowance)
        assertEquals(25, days[second]!!.mealAllowance)
        assertEquals(25, days[saturday]!!.mealAllowance)
        assertEquals(50, report.mealAllowance)
        assertEquals(2, report.mealDayCount)
    }

    @Test
    fun `全天缺卡加调休保持待处理`() {
        val report = calculate(source(workday, workday, emptyList(),
            compensatory = listOf(CompensatoryLeaveRecord(workday, 480, "调休申请", "测试"))))
        val day = report.days.single()
        assertEquals(CalculationStatus.MISSING_BOTH, day.status)
        assertEquals(-480, day.netExtraMinutes)
        assertTrue(day.needsAttention)
        assertTrue(day.attentionReasons.any { it.code == "missingBoth" })
        assertTrue(day.attentionReasons.any { it.code == "reviewLeave" })
    }

    @Test
    fun `人工最终净剩覆盖自动值`() {
        val report = calculate(
            source(workday, workday, listOf(punch(workday, "09:00", PunchType.CHECK_IN), punch(workday, "18:00", PunchType.CHECK_OUT))),
            overrides = listOf(DayOverride(workday, balanceAdjustmentMinutes = -120)))
        val day = report.days.single()
        assertEquals(-120, day.netExtraMinutes)
        assertEquals(60, day.autoNetExtraMinutes)
        assertTrue(day.isBalanceEdited)
        assertEquals("resolved", day.resolutionStatus)
    }

    @Test
    fun `手动调休扣减优先于自动值`() {
        val report = calculate(
            source(workday, workday, listOf(punch(workday, "09:00", PunchType.CHECK_IN), punch(workday, "15:00", PunchType.CHECK_OUT))),
            overrides = listOf(DayOverride(workday, compensatoryLeaveMinutes = 480)))
        val day = report.days.single()
        assertEquals(480, day.compensatoryLeaveMinutes)
        assertEquals(0, day.shortfallMinutes)
        assertEquals(-480, day.netExtraMinutes)
        assertTrue(day.isLeaveEdited)
        assertEquals("手动调整", day.leaveReason)
    }

    @Test
    fun `作息与标准工时校验文案一致`() {
        assertFailsWith<IllegalArgumentException> {
            Schedules.normalize(settings(lunchStart = "08:00", lunchEnd = "09:00"))
        }.let { assertTrue(it.message!!.contains("午休须在正常上下班范围内且结束晚于开始")) }
        assertFailsWith<IllegalArgumentException> { Schedules.normalize(settings(standard = 0)) }
            .let { assertTrue(it.message!!.contains("标准工时须为1～1440的整数分钟")) }
    }
}
