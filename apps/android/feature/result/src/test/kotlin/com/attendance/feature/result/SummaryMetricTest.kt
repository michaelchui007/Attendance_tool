package com.attendance.feature.result

import com.attendance.core.model.DayResult
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 汇总指标详情筛选测试，确保每张卡片只进入对应日期。 */
class SummaryMetricTest {

    private fun day(
        netExtraMinutes: Int? = 0,
        extraMinutes: Int? = 0,
        compensatoryLeaveMinutes: Int? = 0,
        mealAllowance: Int = 0,
        needsAttention: Boolean = false,
        actualEffectiveMinutes: Int? = 480,
        covered: Boolean = true,
    ): DayResult = DayResult(
        workDate = "2026-12-01",
        weekday = "二",
        dayType = "普通工作日",
        status = "正常",
        requiredStandardMinutes = 480,
        actualEffectiveMinutes = actualEffectiveMinutes,
        extraMinutes = extraMinutes,
        compensatoryLeaveMinutes = compensatoryLeaveMinutes,
        netExtraMinutes = netExtraMinutes,
        shortfallMinutes = 0,
        sickLeaveMinutes = 0,
        personalLeaveMinutes = 0,
        annualLeaveMinutes = 0,
        annualNonOffsetMinutes = 0,
        annualCoveredMinutes = 0,
        mealAllowance = mealAllowance,
        leaveRequestedMinutes = 0,
        firstCheckIn = "2026-12-01T09:00",
        lastCheckOut = "2026-12-01T18:30",
        messages = emptyList(),
        needsAttention = needsAttention,
        covered = covered,
        resolutionStatus = "normal",
    )

    @Test
    fun `净剩详情保留非零与待核对日期`() {
        assertTrue(SummaryMetric.NET_EXTRA.matches(day(netExtraMinutes = 30)))
        assertTrue(SummaryMetric.NET_EXTRA.matches(day(netExtraMinutes = null)))
        assertFalse(SummaryMetric.NET_EXTRA.matches(day(netExtraMinutes = 0)))
    }

    @Test
    fun `加班详情只保留非零日期`() {
        assertTrue(SummaryMetric.OVERTIME.matches(day(extraMinutes = 30)))
        assertFalse(SummaryMetric.OVERTIME.matches(day(extraMinutes = 0)))
        assertFalse(SummaryMetric.OVERTIME.matches(day(extraMinutes = null)))
    }

    @Test
    fun `调休详情保留实际扣减与待核对日期`() {
        assertTrue(SummaryMetric.COMPENSATORY_LEAVE.matches(day(compensatoryLeaveMinutes = 60)))
        assertTrue(SummaryMetric.COMPENSATORY_LEAVE.matches(day(compensatoryLeaveMinutes = null)))
        assertFalse(SummaryMetric.COMPENSATORY_LEAVE.matches(day(compensatoryLeaveMinutes = 0)))
        assertFalse(
            SummaryMetric.COMPENSATORY_LEAVE.matches(
                day(compensatoryLeaveMinutes = null, covered = false),
            ),
        )
    }

    @Test
    fun `餐补与待处理详情按对应事实筛选`() {
        assertTrue(SummaryMetric.MEAL.matches(day(mealAllowance = 25)))
        assertFalse(SummaryMetric.MEAL.matches(day(mealAllowance = 0)))
        assertTrue(SummaryMetric.ATTENTION.matches(day(needsAttention = true)))
        assertFalse(SummaryMetric.ATTENTION.matches(day()))
    }

    @Test
    fun `实际工时详情只保留已导入且可计算日期`() {
        assertTrue(SummaryMetric.ACTUAL_EFFECTIVE.matches(day()))
        assertFalse(SummaryMetric.ACTUAL_EFFECTIVE.matches(day(actualEffectiveMinutes = null)))
        assertFalse(
            SummaryMetric.ACTUAL_EFFECTIVE.matches(
                day(actualEffectiveMinutes = null, covered = false),
            ),
        )
    }
}
