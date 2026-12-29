package com.attendance.feature.result

import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.model.DayResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** 单日草稿测试：校验口径必须与引擎一致，非法输入不得生成修订。 */
class DayOverrideDraftTest {

    private fun day(workDate: String = "2026-12-08"): DayResult = DayResult(
        workDate = workDate,
        weekday = "二",
        dayType = "普通工作日",
        status = "正常",
        requiredStandardMinutes = 480,
        actualEffectiveMinutes = 480,
        extraMinutes = 0,
        compensatoryLeaveMinutes = 0,
        netExtraMinutes = 0,
        shortfallMinutes = 0,
        sickLeaveMinutes = 0,
        personalLeaveMinutes = 0,
        annualLeaveMinutes = 0,
        annualNonOffsetMinutes = 0,
        annualCoveredMinutes = 0,
        mealAllowance = 0,
        leaveRequestedMinutes = 0,
        firstCheckIn = "${workDate}T09:00",
        lastCheckOut = "${workDate}T18:30",
        messages = emptyList(),
        needsAttention = false,
        covered = true,
        resolutionStatus = "normal",
    )

    @Test
    fun `初始草稿不产生修订`() {
        val draft = DayOverrideDraft.of(day())
        assertFalse(draft.isEffective)
        assertNull(draft.validate())
        assertNull(draft.toOverride())
    }

    @Test
    fun `编辑时间后生成时间修订`() {
        val draft = DayOverrideDraft.of(day()).copy(
            firstCheckInText = "2026/12/08 9:00",
            lastCheckOutText = "2026-12-08 18:30",
            timesEdited = true,
        )
        assertNull(draft.validate())
        val override = requireNotNull(draft.toOverride())
        assertTrue(override.hasTimes)
        assertEquals(LocalDateTime.of(2026, 12, 8, 9, 0), override.firstCheckIn)
        assertEquals(LocalDateTime.of(2026, 12, 8, 18, 30), override.lastCheckOut)
    }

    @Test
    fun `留空时间表示缺卡`() {
        val draft = DayOverrideDraft(workDate = "2026-12-08", timesEdited = true)
        assertNull(draft.validate())
        val override = requireNotNull(draft.toOverride())
        assertTrue(override.hasTimes)
        assertNull(override.firstCheckIn)
        assertNull(override.lastCheckOut)
    }

    @Test
    fun `非法时间文本被拒绝`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "12月8日",
            timesEdited = true,
        )
        assertEquals("请输入有效的上班日期时间，例如 2026/12/08 9:00。", draft.validate())
    }

    @Test
    fun `时间必须落在考勤日区间`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "2026-12-08 03:00",
            timesEdited = true,
        )
        assertEquals("时间须在当天 04:00 至次日 04:00 前；请到对应日期修订。", draft.validate())
    }

    @Test
    fun `次日四点前的时间归属当天`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "2026-12-08 09:00",
            lastCheckOutText = "2026-12-09 03:59",
            timesEdited = true,
        )
        assertNull(draft.validate())
    }

    @Test
    fun `下班必须晚于上班`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "2026-12-08 18:00",
            lastCheckOutText = "2026-12-08 09:00",
            timesEdited = true,
        )
        assertEquals("下班时间必须晚于上班时间。", draft.validate())
    }

    @Test
    fun `恢复原始时间不携带时间修订`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "2026-12-08 09:00",
            resetTimes = true,
        )
        val override = requireNotNull(draft.toOverride())
        assertTrue(override.resetTimes)
        assertFalse(override.hasTimes)
        assertNull(override.firstCheckIn)
    }

    @Test
    fun `人工净剩按小时换算并保留符号`() {
        assertEquals(90, DayOverrideDraft.signedHoursToMinutes("1.5"))
        assertEquals(-120, DayOverrideDraft.signedHoursToMinutes("-2"))
        assertEquals(-120, DayOverrideDraft.signedHoursToMinutes("−2"))
        assertEquals(0, DayOverrideDraft.signedHoursToMinutes("0"))
        assertNull(DayOverrideDraft.signedHoursToMinutes("1.333"))
        assertNull(DayOverrideDraft.signedHoursToMinutes("25"))
        assertNull(DayOverrideDraft.signedHoursToMinutes(""))
        assertNull(DayOverrideDraft.signedHoursToMinutes("半天"))
        assertNull(DayOverrideDraft.signedHoursToMinutes("--1"))
        assertNull(DayOverrideDraft.signedHoursToMinutes("+-1"))
        assertNull(DayOverrideDraft.signedHoursToMinutes("1e1"))
        assertNull(DayOverrideDraft.signedHoursToMinutes("NaN"))
    }

    @Test
    fun `人工净剩非法时校验失败`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            manualNetExtra = true,
            netExtraHoursText = "25",
        )
        assertEquals("人工最终净剩须为 -24～24 小时，并精确到分钟。", draft.validate())
    }

    @Test
    fun `人工净剩写入修订并保留原因`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            manualNetExtra = true,
            netExtraHoursText = "-1.5",
            reason = " 公司安排调休 ",
        )
        assertNull(draft.validate())
        val override = requireNotNull(draft.toOverride())
        assertEquals(-90, override.balanceAdjustmentMinutes)
        assertEquals("公司安排调休", override.balanceAdjustmentReason)
        assertNull(override.compensatoryLeaveMinutes)
    }

    @Test
    fun `手动调休扣减写入修订并允许空原因`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            manualCompensatoryLeave = true,
            compensatoryLeaveMinutesText = "480",
        )
        assertNull(draft.validate())
        val override = requireNotNull(draft.toOverride())
        assertEquals(480, override.compensatoryLeaveMinutes)
        assertNull(override.leaveReason)
    }

    @Test
    fun `手动调休扣减只接受非负整数分钟`() {
        listOf("-480", "8.0", "1441", "", "半天").forEach { text ->
            val draft = DayOverrideDraft(
                workDate = "2026-12-08",
                manualCompensatoryLeave = true,
                compensatoryLeaveMinutesText = text,
            )
            assertEquals("手动调休扣减须为 0～1440 的整数分钟。", draft.validate())
        }
        assertEquals(0, DayOverrideDraft.parseManualMinutes("0"))
        assertEquals(1440, DayOverrideDraft.parseManualMinutes("1440"))
    }

    @Test
    fun `开启手动扣减时沿用当前自动值`() {
        val draft = DayOverrideDraft.of(day().copy(compensatoryLeaveMinutes = 300))
            .withManualCompensatoryLeave(true)
        assertTrue(draft.manualCompensatoryLeave)
        assertEquals("300", draft.compensatoryLeaveMinutesText)
    }

    @Test
    fun `已保存时间修订保留明确缺卡`() {
        val draft = DayOverrideDraft.fromOverride(
            day(),
            DayOverride(
                workDate = LocalDate.parse("2026-12-08"),
                hasTimes = true,
                firstCheckIn = null,
                lastCheckOut = LocalDateTime.parse("2026-12-08T18:00"),
            ),
        )

        assertEquals("", draft.firstCheckInText)
        assertEquals("2026/12/08 18:00", draft.lastCheckOutText)
        assertNull(requireNotNull(draft.toOverride()).firstCheckIn)
    }

    @Test
    fun `单日作息沿用引擎校验`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            customSchedule = true,
            workdayStart = "09:00",
            workdayEnd = "18:30",
            lunchStart = "13:00",
            lunchEnd = "12:00",
        )
        assertNotNull(draft.validate())
    }

    @Test
    fun `单日作息写入修订`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            customSchedule = true,
            workdayStart = "09:00",
            workdayEnd = "18:00",
        )
        assertNull(draft.validate())
        val schedule = requireNotNull(requireNotNull(draft.toOverride()).schedule)
        assertEquals("09:00", schedule.workdayStart)
        assertNull(schedule.lunchStart)
        assertNull(schedule.lunchEnd)
    }

    @Test
    fun `开启单日作息时用默认作息预填`() {
        val base = ScheduleInput("09:00", "18:30", "12:00", "13:30")
        val draft = DayOverrideDraft(workDate = "2026-12-08").withCustomSchedule(true, base)
        assertTrue(draft.customSchedule)
        assertEquals("09:00", draft.workdayStart)
        assertEquals("18:30", draft.workdayEnd)
        assertEquals("12:00", draft.lunchStart)
        assertEquals("13:30", draft.lunchEnd)
    }

    @Test
    fun `开启人工调整时默认填入零小时`() {
        val draft = DayOverrideDraft(workDate = "2026-12-08").withManualNetExtra(true)
        assertTrue(draft.manualNetExtra)
        assertEquals("0", draft.netExtraHoursText)
        assertNull(draft.validate())
    }

    @Test
    fun `开启人工调整时保留已有输入`() {
        val draft = DayOverrideDraft(workDate = "2026-12-08", netExtraHoursText = "-1.5")
            .withManualNetExtra(true)
        assertEquals("-1.5", draft.netExtraHoursText)
    }

    @Test
    fun `关闭单日作息时保留已填字段`() {
        val draft = DayOverrideDraft(workDate = "2026-12-08", workdayStart = "10:00")
            .withCustomSchedule(false, null)
        assertFalse(draft.customSchedule)
        assertEquals("10:00", draft.workdayStart)
    }

    @Test
    fun `输入框文本与存储文本互相转换`() {
        assertEquals("2026/12/08 09:05", DayOverrideDraft.displayDateTime("2026-12-08T09:05"))
        assertEquals("", DayOverrideDraft.displayDateTime(null))
        assertEquals(
            LocalDateTime.of(2026, 12, 8, 9, 5),
            DayOverrideDraft.parseDateTimeText("2026/12/8 9:05"),
        )
        assertNull(DayOverrideDraft.parseDateTimeText("2026-02-30 09:00"))
        assertNull(DayOverrideDraft.parseDateTimeText("2026-12-08"))
        assertNull(DayOverrideDraft.parseDateTimeText("2026-12/08 09:00"))
    }

    @Test
    fun `合法日期时间规范为统一输入格式`() {
        assertEquals(
            "2026/12/08 09:05",
            DayOverrideDraft.normalizeDateTimeText("2026-12-8 9:05"),
        )
        assertEquals(
            "2026/12/08 09:05",
            DayOverrideDraft.normalizeDateTimeText("2026/12/08 09:05"),
        )
        assertNull(DayOverrideDraft.normalizeDateTimeText("12月8日"))
    }

    @Test
    fun `时间字段错误可独立展示`() {
        val draft = DayOverrideDraft(
            workDate = "2026-12-08",
            firstCheckInText = "12月8日",
            lastCheckOutText = "2026-12-08 18:00",
            timesEdited = true,
        )
        assertEquals(
            "请输入有效的上班日期时间，例如 2026/12/08 9:00。",
            draft.firstCheckInProblem,
        )
        assertNull(draft.lastCheckOutProblem)
        assertNull(draft.copy(resetTimes = true).firstCheckInProblem)
    }
}
