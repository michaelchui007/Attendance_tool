package com.attendance.core.data.settings

import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.DateRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 验证数据层的配置校验规则和文案与计算引擎一致。 */
class SettingsValidatorTest {
    private fun rule(
        id: String = "rule-1",
        name: String = "暑期作息",
        startDate: String = "2026-07-01",
        endDate: String = "2026-07-31",
        workdayStart: String = "08:30",
        workdayEnd: String = "17:30",
        lunchStart: String? = "12:00",
        lunchEnd: String? = "13:00",
    ) = DateRule(id, name, startDate, endDate, workdayStart, workdayEnd, lunchStart, lunchEnd)

    private fun issuesOf(settings: CalculationSettings) = SettingsValidator.validate(settings)

    @Test
    fun `默认配置通过校验`() {
        assertTrue(issuesOf(CalculationSettings()).isEmpty())
    }

    @Test
    fun `无午休的配置通过校验`() {
        assertTrue(issuesOf(CalculationSettings(lunchStart = null, lunchEnd = null)).isEmpty())
    }

    @Test
    fun `标准工时必须在 1 到 1440 分钟之间`() {
        val expected = listOf(SettingsIssue("standardMinutes", "标准工时须为1～1440的整数分钟"))

        assertEquals(expected, issuesOf(CalculationSettings(standardMinutes = 0)))
        assertEquals(expected, issuesOf(CalculationSettings(standardMinutes = 1441)))
        assertTrue(issuesOf(CalculationSettings(standardMinutes = 1440)).isEmpty())
    }

    @Test
    fun `时间必须是两位小时和分钟`() {
        val issues = issuesOf(CalculationSettings(workdayStart = "9:00", workdayEnd = "18:60"))

        assertEquals(
            listOf(
                SettingsIssue("workdayStart", "作息时间须为 HH:mm"),
                SettingsIssue("workdayEnd", "作息时间须为 HH:mm"),
            ),
            issues,
        )
    }

    @Test
    fun `下班必须晚于上班`() {
        val issues = issuesOf(
            CalculationSettings(workdayStart = "18:30", workdayEnd = "09:00", lunchStart = null, lunchEnd = null),
        )

        assertEquals(
            listOf(SettingsIssue("workdayEnd", "正常下班必须晚于上班，当前仅支持同日作息")),
            issues,
        )
    }

    @Test
    fun `午休起止必须同时为空或同时填写`() {
        val issues = issuesOf(CalculationSettings(lunchStart = "12:00", lunchEnd = null))

        assertEquals(listOf(SettingsIssue("lunchStart", "无午休时开始与结束均须为空")), issues)
    }

    @Test
    fun `午休必须位于工作时段内且结束晚于开始`() {
        val expected = listOf(SettingsIssue("lunchStart", "午休须在正常上下班范围内且结束晚于开始"))

        assertEquals(expected, issuesOf(CalculationSettings(lunchStart = "08:00", lunchEnd = "09:00")))
        assertEquals(expected, issuesOf(CalculationSettings(lunchStart = "12:00", lunchEnd = "19:00")))
        assertEquals(expected, issuesOf(CalculationSettings(lunchStart = "13:30", lunchEnd = "12:00")))
    }

    @Test
    fun `净工作时长必须大于零`() {
        val issues = issuesOf(
            CalculationSettings(workdayStart = "09:00", workdayEnd = "10:00", lunchStart = "09:00", lunchEnd = "10:00"),
        )

        assertEquals(listOf(SettingsIssue("workdayEnd", "正常工作时段净时长必须大于零")), issues)
    }

    @Test
    fun `日期规则的起止日期必须真实存在`() {
        val issues = issuesOf(CalculationSettings(dateRules = listOf(rule(startDate = "2026-02-30", endDate = "2026/07/31"))))

        assertEquals(
            listOf(
                SettingsIssue("dateRules[0].startDate", "日期规则须包含有效起止日期"),
                SettingsIssue("dateRules[0].endDate", "日期规则须包含有效起止日期"),
            ),
            issues,
        )
    }

    @Test
    fun `日期规则结束不能早于开始`() {
        val issues = issuesOf(CalculationSettings(dateRules = listOf(rule(startDate = "2026-08-01", endDate = "2026-07-01"))))

        assertEquals(listOf(SettingsIssue("dateRules[0].endDate", "日期规则结束日期不能早于开始")), issues)
    }

    @Test
    fun `日期规则标识不能重复`() {
        val issues = issuesOf(
            CalculationSettings(
                dateRules = listOf(
                    rule(id = "a", startDate = "2026-07-01", endDate = "2026-07-15"),
                    rule(id = "a", startDate = "2026-08-01", endDate = "2026-08-31"),
                ),
            ),
        )

        assertEquals(listOf(SettingsIssue("dateRules[1].id", "日期规则标识不能重复")), issues)
    }

    @Test
    fun `空白标识按位置生成并参与去重`() {
        val issues = issuesOf(
            CalculationSettings(
                dateRules = listOf(
                    rule(id = "", startDate = "2026-07-01", endDate = "2026-07-15"),
                    rule(id = "rule-0", startDate = "2026-08-01", endDate = "2026-08-31"),
                ),
            ),
        )

        assertEquals(listOf(SettingsIssue("dateRules[1].id", "日期规则标识不能重复")), issues)
    }

    @Test
    fun `日期规则不能重叠`() {
        val issues = issuesOf(
            CalculationSettings(
                dateRules = listOf(
                    rule(id = "a", name = "高温假", startDate = "2026-07-01", endDate = "2026-07-31"),
                    rule(id = "b", name = "暑期作息", startDate = "2026-07-15", endDate = "2026-08-15"),
                ),
            ),
        )

        assertEquals(listOf(SettingsIssue("dateRules[1].startDate", "日期规则重叠：高温假 与 暑期作息")), issues)
    }

    @Test
    fun `相邻日期规则不重叠`() {
        val issues = issuesOf(
            CalculationSettings(
                dateRules = listOf(
                    rule(id = "a", startDate = "2026-07-01", endDate = "2026-07-15"),
                    rule(id = "b", startDate = "2026-07-16", endDate = "2026-07-31"),
                ),
            ),
        )

        assertTrue(issues.isEmpty())
    }

    @Test
    fun `重叠按开始日期排序后比较`() {
        val issues = issuesOf(
            CalculationSettings(
                dateRules = listOf(
                    rule(id = "b", name = "乙", startDate = "2026-07-15", endDate = "2026-08-15"),
                    rule(id = "a", name = "甲", startDate = "2026-07-01", endDate = "2026-07-31"),
                ),
            ),
        )

        assertEquals(listOf(SettingsIssue("dateRules[0].startDate", "日期规则重叠：甲 与 乙")), issues)
    }

    @Test
    fun `重叠提示使用日期段作为无名称规则的名称`() {
        val issues = issuesOf(
            CalculationSettings(
                dateRules = listOf(
                    rule(id = "a", name = "", startDate = "2026-07-01", endDate = "2026-07-31"),
                    rule(id = "b", name = "", startDate = "2026-07-15", endDate = "2026-08-15"),
                ),
            ),
        )

        assertEquals(
            listOf(
                SettingsIssue(
                    "dateRules[1].startDate",
                    "日期规则重叠：2026-07-01～2026-07-31 与 2026-07-15～2026-08-15",
                ),
            ),
            issues,
        )
    }

    @Test
    fun `日期规则内的作息问题带规则位置`() {
        val issues = issuesOf(CalculationSettings(dateRules = listOf(rule(workdayEnd = "08:00"))))

        assertEquals(
            listOf(SettingsIssue("dateRules[0].workdayEnd", "正常下班必须晚于上班，当前仅支持同日作息")),
            issues,
        )
    }

    @Test
    fun `一次返回全部问题`() {
        val issues = issuesOf(
            CalculationSettings(
                standardMinutes = 0,
                workdayStart = "9:00",
                dateRules = listOf(
                    rule(id = "a", startDate = "2026-07-01", endDate = "2026-07-31"),
                    rule(id = "a", startDate = "2026-08-01", endDate = "2026-08-31"),
                ),
            ),
        )

        assertEquals(
            listOf(
                SettingsIssue("standardMinutes", "标准工时须为1～1440的整数分钟"),
                SettingsIssue("workdayStart", "作息时间须为 HH:mm"),
                SettingsIssue("dateRules[1].id", "日期规则标识不能重复"),
            ),
            issues,
        )
    }
}
