package com.attendance.tool.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 团队概览文案测试，单员工结果不得出现团队语义。 */
class TeamOverviewTest {

    @Test
    fun `单员工使用个人统计文案`() {
        assertEquals("个人统计", overviewTitle(1))
        assertEquals("净剩加班", netMetricLabel(1))
    }

    @Test
    fun `多员工使用团队统计文案`() {
        assertEquals("团队统计", overviewTitle(2))
        assertEquals("团队净剩", netMetricLabel(2))
    }
}
